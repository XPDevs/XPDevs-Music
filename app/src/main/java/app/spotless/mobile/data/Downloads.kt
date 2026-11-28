package app.spotless.mobile.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import app.spotless.mobile.net.Ia
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Real offline storage: audio files are downloaded to app storage and played from disk.
 *
 * Three things make this durable rather than best-effort:
 *  - every finished file carries a JSON sidecar, so a damaged or lost index can be rebuilt
 *    from the audio itself instead of silently forgetting that a song is on the phone;
 *  - a `.part` file is resumed with an HTTP Range request instead of restarting at zero;
 *  - the transfer runs inside a foreground service, so Android does not kill it the moment
 *    the app leaves the screen.
 */
object Downloads {

    @Serializable
    data class Entry(
        val track: Track,
        val fileName: String = "",
        val bytes: Long = 0L,
        val total: Long = 0L,
        val status: String = "QUEUED",
        val error: String? = null,
        val at: Long = 0L,
        val attempts: Int = 0,
    ) {
        val running: Boolean get() = status == "RUNNING" || status == "QUEUED"
        val waiting: Boolean get() = status == "WAITING"
        val done: Boolean get() = status == "DONE"
        val progress: Float
            get() = if (total > 0) (bytes.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
    }

    /** What a finished download writes next to the audio file, so the library can be rebuilt. */
    @Serializable
    private data class Sidecar(
        val track: Track,
        val fileName: String,
        val bytes: Long = 0L,
        val at: Long = 0L,
    )

    private val _entries = MutableStateFlow<Map<String, Entry>>(emptyMap())
    val entries: StateFlow<Map<String, Entry>> = _entries

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Semaphore(3)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val calls = ConcurrentHashMap<String, Call>()
    private var dir: File? = null
    private var indexFile: File? = null
    private var appContext: Context? = null
    private var watched = false

    var wifiOnly: Boolean = true

    fun init(context: Context) {
        if (dir != null) return
        val app = context.applicationContext
        appContext = app
        val root = File(app.filesDir, "audio")
        if (!root.exists()) root.mkdirs()
        dir = root
        indexFile = File(root, "index.json")
        load()
        // The index is the only thing needed to start playback, so the slower sidecar scan and
        // file verification run off the main thread instead of delaying the first screen.
        scope.launch {
            recoverFromSidecars()
            verifyFiles()
            pruneMissingSidecars()
        }
        val pending = _entries.value.values.filter { it.running || it.waiting }
        if (pending.isNotEmpty()) {
            val quality = runCatching { Repo.settings().downloadFormat }.getOrDefault("vbr")
            pending.forEach { entry -> start(app, entry.track, quality) }
            DownloadService.start(app)
        }
        watchNetwork(app)
    }

    // ------------------------------------------------------------------ queries

    fun isDownloaded(trackId: String): Boolean = _entries.value[trackId]?.done == true

    /** The file on disk for a track, even if the index lost it but the file is still there. */
    fun localFile(trackId: String): File? {
        val root = dir ?: return null
        val entry = _entries.value[trackId]
        if (entry != null && entry.done && entry.fileName.isNotBlank()) {
            val file = File(root, entry.fileName)
            if (file.exists() && file.length() > 0) return file
        }
        // Self-heal: files are named after a hash of the track id, so an index that was lost
        // (or written by an older build) can still find the audio.
        val prefix = hash(trackId)
        return root.listFiles()?.firstOrNull { file ->
            file.isFile && file.name.startsWith(prefix) &&
                !file.name.endsWith(".part") && !file.name.endsWith(".json") &&
                file.length() > 0
        }
    }

    fun localUri(trackId: String): String? = localFile(trackId)?.let { Uri.fromFile(it).toString() }

    fun downloadedTracks(): List<Track> = _entries.value.values.filter { it.done }.map { it.track }

    fun totalBytes(): Long = _entries.value.values.filter { it.done }.sumOf { it.bytes }

    fun activeCount(): Int = _entries.value.values.count { it.running }

    fun newest(): Track? = _entries.value.values
        .filter { it.done }
        .maxByOrNull { it.at }
        ?.track

    // ------------------------------------------------------------------ queueing

    fun enqueue(tracks: List<Track>, quality: String): Int {
        val context = appContext ?: return 0
        wifiOnly = Repo.settings().downloadWifiOnly
        var started = 0
        tracks.filter { it.playable && it.localUri == null }.forEach { track ->
            if (isDuplicate(track)) return@forEach
            setEntry(Entry(track = track, status = "QUEUED", at = System.currentTimeMillis()))
            started += 1
        }
        if (started > 0) {
            val queued = tracks.filter { _entries.value[it.id]?.status == "QUEUED" }
            queued.forEach { start(context, it, quality) }
            DownloadService.start(context)
        }
        return started
    }

    fun isDuplicate(track: Track): Boolean {
        val entries = _entries.value
        val existing = entries[track.id]
        if (existing != null && (existing.done || existing.running || existing.waiting)) return true
        if (localFile(track.id) != null && track.localUri == null) return true
        return entries.values.any { entry ->
            entry.done && entry.track.releaseId == track.releaseId &&
                entry.track.title.equals(track.title, true)
        }
    }

    fun duplicateCount(tracks: List<Track>): Int =
        tracks.count { it.playable && it.localUri == null && isDuplicate(it) }

    fun retry(trackId: String, quality: String) {
        val context = appContext ?: return
        val entry = _entries.value[trackId] ?: return
        setEntry(entry.copy(status = "QUEUED", error = null, attempts = 0, at = System.currentTimeMillis()))
        start(context, entry.track, quality)
        DownloadService.start(context)
    }

    fun retryFailed(quality: String) {
        _entries.value.values.filter { it.status == "FAILED" || it.waiting }.forEach { retry(it.track.id, quality) }
    }

    /** Stops an in-flight download and throws away the partial file and its entry. */
    fun cancel(trackId: String) {
        calls.remove(trackId)?.cancel()
        jobs.remove(trackId)?.cancel()
        val entry = _entries.value[trackId] ?: return
        if (entry.fileName.isNotBlank()) runCatching { File(dir, entry.fileName).delete() }
        runCatching { File(dir, "${hash(trackId)}.part").delete() }
        _entries.value = _entries.value - trackId
        persist()
    }

    fun cancelAll() {
        _entries.value.values.filter { it.running || it.waiting }.forEach { cancel(it.track.id) }
    }

    fun remove(trackId: String) {
        calls.remove(trackId)?.cancel()
        jobs.remove(trackId)?.cancel()
        val entry = _entries.value[trackId]
        if (entry != null && entry.fileName.isNotBlank()) runCatching { File(dir, entry.fileName).delete() }
        runCatching { File(dir, "${hash(trackId)}.part").delete() }
        runCatching { File(dir, "${hash(trackId)}.json").delete() }
        _entries.value = _entries.value - trackId
        persist()
    }

    fun removeAll() {
        _entries.value.values.forEach { entry ->
            if (entry.fileName.isNotBlank()) runCatching { File(dir, entry.fileName).delete() }
        }
        dir?.listFiles()?.forEach { file ->
            if (file.name.endsWith(".part") || file.name.endsWith(".json")) {
                if (file.name != "index.json") runCatching { file.delete() }
            }
        }
        _entries.value = emptyMap()
        persist()
    }

    // ------------------------------------------------------------------ transfer

    private fun start(context: Context, track: Track, quality: String) {
        if (jobs[track.id]?.isActive == true) return
        val job = scope.launch { run(context, track, quality) }
        jobs[track.id] = job
        job.invokeOnCompletion { jobs.remove(track.id) }
    }

    private suspend fun run(context: Context, track: Track, quality: String) {
        gate.withPermit {
            val current = _entries.value[track.id]
            if (current?.done == true) return@withPermit
            if (wifiOnly && !isUnmetered(context)) {
                setEntry(
                    Entry(track, status = "WAITING", error = "Waiting for WiFi. Turn off WiFi only in settings."),
                )
                return@withPermit
            }
            var attempt = 0
            while (true) {
                setEntry(
                    Entry(track, status = "RUNNING", error = null, at = System.currentTimeMillis(), attempts = attempt),
                )
                try {
                    transfer(track, quality)
                    return@withPermit
                } catch (e: CancellationException) {
                    runCatching { File(dir, "${hash(track.id)}.part").delete() }
                    _entries.value = _entries.value - track.id
                    persist()
                    throw e
                } catch (e: Exception) {
                    attempt += 1
                    if (attempt >= 3) {
                        setEntry(
                            Entry(
                                track,
                                status = "FAILED",
                                error = e.message ?: "Download failed",
                                at = System.currentTimeMillis(),
                                attempts = attempt,
                            ),
                        )
                        return@withPermit
                    }
                    // Keep the partial file: the next attempt resumes from where it stopped.
                    setEntry(
                        Entry(
                            track,
                            status = "RUNNING",
                            error = e.message,
                            at = System.currentTimeMillis(),
                            attempts = attempt,
                        ),
                    )
                    delay(1_500L * attempt)
                }
            }
        }
    }

    private suspend fun transfer(track: Track, quality: String) {
        val target = dir ?: throw IOException("Storage is not ready")
        val resolved = Ia.bestVariant(track, quality) ?: throw IOException("No audio file for this recording")
        val extension = resolved.second.substringAfterLast('.', "mp3")
        val destination = File(target, "${hash(track.id)}.$extension")
        val temp = File(target, destination.name + ".part")
        val resumeFrom = if (temp.exists()) temp.length() else 0L
        val builder = Request.Builder()
            .url(resolved.first.url)
            .header("User-Agent", Ia.USER_AGENT)
        if (resumeFrom > 0) builder.header("Range", "bytes=$resumeFrom-")
        val call = Ia.client.newCall(builder.build())
        calls[track.id] = call
        try {
            call.execute().use { response ->
                if (response.code == 416) {
                    runCatching { temp.delete() }
                    throw IOException("Resuming failed, starting again")
                }
                if (!response.isSuccessful) throw IOException("Download failed: HTTP ${response.code}")
                val body = response.body ?: throw IOException("Empty response")
                val resumed = response.code == 206 && resumeFrom > 0
                if (!resumed) runCatching { temp.delete() }
                val start = if (resumed) resumeFrom else 0L
                val length = body.contentLength()
                val total = when {
                    length > 0 -> start + length
                    resolved.first.sizeBytes > 0 -> resolved.first.sizeBytes
                    else -> 0L
                }
                body.byteStream().use { input ->
                    FileOutputStream(temp, resumed).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var written = start
                        var lastReport = 0L
                        while (true) {
                            if (!currentCoroutineContext().isActive) throw CancellationException("Download cancelled")
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            written += read
                            val now = System.currentTimeMillis()
                            if (now - lastReport > 400) {
                                lastReport = now
                                setEntry(
                                    Entry(
                                        track = track,
                                        fileName = destination.name,
                                        bytes = written,
                                        total = total,
                                        status = "RUNNING",
                                        at = System.currentTimeMillis(),
                                    ),
                                )
                            }
                        }
                    }
                }
            }
            if (temp.length() <= 0) throw IOException("The file came back empty")
            if (destination.exists()) runCatching { destination.delete() }
            if (!temp.renameTo(destination)) throw IOException("Could not finish saving the file")
            val size = destination.length()
            setEntry(
                Entry(
                    track = track,
                    fileName = destination.name,
                    bytes = size,
                    total = size,
                    status = "DONE",
                    at = System.currentTimeMillis(),
                ),
            )
            writeSidecar(Sidecar(track, destination.name, size, System.currentTimeMillis()))
        } finally {
            calls.remove(track.id)
        }
    }

    // ------------------------------------------------------------------ index

    private fun setEntry(entry: Entry) {
        _entries.value = _entries.value + (entry.track.id to entry)
        // Progress ticks are kept in memory only; the index is written when a download settles.
        // The foreground service observes this flow for its notification, so no extra wake-up
        // is needed for each progress step.
        if (entry.status != "RUNNING") persist()
    }

    private fun persist() {
        val target = indexFile ?: return
        val values = _entries.value.values.toList()
        scope.launch {
            runCatching {
                val temp = File(target.parentFile, target.name + ".tmp")
                temp.writeText(json.encodeToString(ListSerializer(Entry.serializer()), values))
                if (!temp.renameTo(target)) {
                    target.writeText(temp.readText())
                    temp.delete()
                }
            }
        }
    }

    private fun load() {
        val target = indexFile ?: return
        val loaded = runCatching {
            target.takeIf { it.exists() }?.readText()?.takeIf { it.isNotBlank() }?.let {
                json.decodeFromString(ListSerializer(Entry.serializer()), it)
            }
        }.getOrNull().orEmpty()
        _entries.value = loaded.associateBy { it.track.id }
            .mapValues { (_, entry) ->
                if (entry.status == "RUNNING") entry.copy(status = "QUEUED") else entry
            }
    }

    /**
     * Rebuilds entries from the sidecars written next to each audio file. This is what brings
     * downloads back when the index was lost, truncated or written by an older build.
     */
    private fun recoverFromSidecars() {
        val root = dir ?: return
        val found = HashMap<String, Entry>(_entries.value)
        root.listFiles()?.filter { it.isFile && it.name.endsWith(".json") && it.name != "index.json" }?.forEach { file ->
            val sidecar = runCatching {
                json.decodeFromString(Sidecar.serializer(), file.readText())
            }.getOrNull() ?: return@forEach
            if (found.containsKey(sidecar.track.id)) return@forEach
            val audio = File(root, sidecar.fileName)
            if (!audio.exists() || audio.length() <= 0) return@forEach
            found[sidecar.track.id] = Entry(
                track = sidecar.track,
                fileName = sidecar.fileName,
                bytes = audio.length(),
                total = audio.length(),
                status = "DONE",
                at = sidecar.at,
            )
        }
        if (found.size != _entries.value.size) {
            _entries.value = found
            persist()
        }
    }

    /** Anything marked DONE without a file is honestly reported instead of silently streaming. */
    private fun verifyFiles() {
        val root = dir ?: return
        var changed = false
        // One directory listing for the whole pass instead of one per entry: with a few hundred
        // downloads the per-entry version took long enough to be felt at launch.
        val files = root.listFiles()?.filter { it.isFile }.orEmpty()
        val checked = _entries.value.mapValues { (id, entry) ->
            if (!entry.done) return@mapValues entry
            val named = entry.fileName.takeIf { it.isNotBlank() }?.let { File(root, it) }
            val prefix = hash(id)
            val file = named?.takeIf { it.exists() && it.length() > 0 }
                ?: files.firstOrNull { file ->
                    file.name.startsWith(prefix) && !file.name.endsWith(".part") &&
                        !file.name.endsWith(".json") && file.length() > 0
                }
            if (file == null) {
                changed = true
                entry.copy(status = "FAILED", error = "The audio file is missing. Download it again", bytes = 0, total = 0)
            } else if (entry.fileName != file.name) {
                changed = true
                entry.copy(fileName = file.name, bytes = file.length(), total = file.length())
            } else entry
        }
        if (changed) {
            _entries.value = checked
            persist()
        }
    }

    private fun pruneMissingSidecars() {
        val root = dir ?: return
        root.listFiles()?.forEach { file ->
            if (file.isFile && file.name.endsWith(".json") && file.name != "index.json") {
                val sidecar = runCatching {
                    json.decodeFromString(Sidecar.serializer(), file.readText())
                }.getOrNull() ?: return@forEach
                val audio = File(root, sidecar.fileName)
                if (!audio.exists() || audio.length() <= 0) runCatching { file.delete() }
            }
        }
    }

    private fun writeSidecar(sidecar: Sidecar) {
        val root = dir ?: return
        val target = File(root, "${hash(sidecar.track.id)}.json")
        scope.launch { runCatching { target.writeText(json.encodeToString(Sidecar.serializer(), sidecar)) } }
    }

    // ------------------------------------------------------------------ network

    private fun watchNetwork(context: Context) {
        if (watched) return
        watched = true
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        runCatching {
            manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    val waiting = _entries.value.values.filter { it.waiting }
                    if (waiting.isEmpty()) return
                    val quality = runCatching { Repo.settings().downloadFormat }.getOrDefault("vbr")
                    waiting.forEach { entry -> start(context, entry.track, quality) }
                    DownloadService.start(context)
                }
            })
        }
    }

    private fun isUnmetered(context: Context): Boolean {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun hash(value: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(value.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }
}
