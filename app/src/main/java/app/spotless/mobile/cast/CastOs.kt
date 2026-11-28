package app.spotless.mobile.cast

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.spotless.mobile.data.Downloads
import app.spotless.mobile.data.PlayableTrack
import app.spotless.mobile.data.Repo
import app.spotless.mobile.data.Track
import app.spotless.mobile.net.Ia
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Casting to a CastOS screen.
 *
 * A CastOS screen (github.com/XPDevs/CastOS) is not a Google Cast device: it is a web screen with
 * an 11 digit device code. It talks to phones over an ntfy.sh topic named after that code, so
 * there is no account, server or port to forward.
 *
 * Pairing, exactly like CastOS' own phone app:
 *  1. the phone posts {"type":"pair"} to https://ntfy.sh/<code> and listens on wss://ntfy.sh/<code>/ws
 *  2. the screen invents a 4 digit password and shows it; the listener types it here
 *  3. the screen posts {"type":"paired","token":...}; every later message must carry that token
 *
 * After that the phone sends "music" messages: the current track plus the following ones. The
 * screen runs the Spotless music player (js/music.js in the CastOS patch), draws the artwork and
 * reports playback back, so the phone's player mirrors the TV.
 *
 * Queues are pushed in small chunks because an ntfy message is capped at 4 KB: the first few
 * tracks go immediately, and more are appended as the TV nears the end of what it already has.
 */
object CastOs {

    private const val BASE = "https://ntfy.sh/"
    private const val SOCKET = "wss://ntfy.sh/"
    private const val APP = "castos"
    private const val VERSION = 2

    /** Tracks per message: 8 tracks of metadata stay well under ntfy's 4 KB body limit. */
    private const val CHUNK = 8

    /** ntfy.sh rate-limits bursts, so chunked queues are paced. */
    private const val CHUNK_GAP_MS = 350L

    var code by mutableStateOf("")
        private set
    var paired by mutableStateOf(false)
        private set
    /** A pairing request is out; waiting for the screen to answer. */
    var pairing by mutableStateOf(false)
        private set
    /** The screen answered and is showing its 4 digit password. */
    var awaitingCode by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
    var deviceName by mutableStateOf<String?>(null)
        private set
    var casting by mutableStateOf(false)
        private set
    var playing by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var queueTitle by mutableStateOf("")
        private set
    private var snapshot by mutableStateOf<CastNow?>(null)
    private var snapshotAt = 0L

    /**
     * The screen's playback. The screen reports on every real event, not every second, so the
     * position is advanced locally from the last report; without this the phone's scrubber would
     * sit still between events.
     */
    val now: CastNow?
        get() = snapshot?.let { state ->
            if (!state.playing) return@let state
            val elapsed = (System.currentTimeMillis() - snapshotAt).coerceAtLeast(0L)
            val cap = if (state.durationMs > 0) state.durationMs else Long.MAX_VALUE
            state.copy(positionMs = (state.positionMs + elapsed).coerceAtMost(cap))
        }

    private fun setNow(value: CastNow?) {
        snapshot = value
        snapshotAt = System.currentTimeMillis()
    }
    var castQueue by mutableStateOf<List<Track>>(emptyList())
        private set

    val sessionLive: Boolean get() = paired && (casting || now != null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val http: OkHttpClient by lazy {
        Ia.client.newBuilder().readTimeout(0, TimeUnit.MILLISECONDS).build()
    }

    private var session = ""
    private var token = ""
    private var socket: WebSocket? = null
    private var sendPairOnOpen = false
    private var started = false

    /** The queue as resolved archive.org URLs, in play order. */
    private var all: List<PlayableTrack> = emptyList()

    /** How many entries of [all] the screen already holds. */
    private var pushedThrough = 0
    private var pumping = false

    fun init() {
        if (started) return
        started = true
        val saved = runCatching { Repo.settings() }.getOrNull() ?: return
        code = saved.castOsCode.filter(Char::isDigit)
        session = saved.castOsSession
        token = saved.castOsToken
        paired = code.length == 11 && token.isNotBlank()
        if (paired) {
            deviceName = "CastOS TV"
            connect(sendPair = false)
        }
    }

    // ------------------------------------------------------------------ pairing

    fun pair(rawCode: String) {
        val digits = rawCode.filter(Char::isDigit)
        if (digits.length != 11) {
            error = "Enter the 11 digits shown on the CastOS screen."
            return
        }
        error = null
        code = digits
        session = UUID.randomUUID().toString().replace("-", "").take(16)
        token = ""
        paired = false
        pairing = true
        awaitingCode = false
        deviceName = null
        setNow(null)
        casting = false
        persist()
        connect(sendPair = true)
    }

    fun verify(rawCode: String) {
        val digits = rawCode.filter(Char::isDigit).take(4)
        if (digits.length != 4) {
            error = "Type the 4 digit password the TV is showing."
            return
        }
        error = null
        post(
            body("verify").apply { put("challenge", digits) },
        )
    }

    fun cancelPairing() {
        pairing = false
        awaitingCode = false
        close()
    }

    /** Clears the pairing on both ends; the screen shows its device code again. */
    fun unpair() {
        if (paired) post(body("unpair"))
        token = ""
        session = ""
        paired = false
        pairing = false
        awaitingCode = false
        deviceName = null
        forget()
        persist()
        close()
    }

    /** Stops playback but keeps the pairing, so the next tap casts instantly. */
    fun stopCasting() {
        if (paired && casting) post(body("music-control").apply { put("action", "stop") })
        forget()
    }

    fun clearError() {
        error = null
    }

    private fun forget() {
        all = emptyList()
        pushedThrough = 0
        castQueue = emptyList()
        setNow(null)
        casting = false
        playing = false
        busy = false
        queueTitle = ""
    }

    private fun persist() {
        runCatching {
            Repo.updateSettings { it.copy(castOsCode = code, castOsSession = session, castOsToken = token) }
        }
    }

    // ------------------------------------------------------------------ transport

    private fun connect(sendPair: Boolean) {
        if (code.length != 11) return
        close()
        sendPairOnOpen = sendPair
        val request = Request.Builder().url(SOCKET + code + "/ws").build()
        socket = http.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    if (sendPairOnOpen) {
                        sendPairOnOpen = false
                        post(body("pair"))
                    }
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    scope.launch { receive(text) }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    scope.launch { down(t.message) }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    scope.launch { down(null) }
                }
            },
        )
    }

    private fun close() {
        val current = socket ?: return
        socket = null
        runCatching { current.cancel() }
    }

    private fun down(reason: String?) {
        socket = null
        if (pairing && !awaitingCode) {
            pairing = false
            error = reason ?: "Lost the connection to that screen."
        }
    }

    /**
     * ntfy delivers every message on the topic, including the ones this phone sent, so only
     * "from: tv" payloads are acted on.
     */
    private suspend fun receive(text: String) {
        val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return
        val event = (root["event"] as? JsonPrimitive)?.contentOrNull
        if (event != null && event != "message") return
        val payload = (root["message"] as? JsonPrimitive)?.contentOrNull ?: return
        val message = runCatching { json.parseToJsonElement(payload) as? JsonObject }.getOrNull() ?: return
        if (message.str("app") != APP) return
        if (message.str("from") != "tv") return
        val theirSession = message.str("session").orEmpty()
        if (theirSession.isNotBlank() && session.isNotBlank() && theirSession != session) return

        when (message.str("type")) {
            "challenge" -> {
                pairing = true
                awaitingCode = true
                error = null
            }
            "paired" -> {
                val granted = message.str("token").orEmpty()
                if (granted.isBlank()) {
                    error = "Small screen refused the pairing."
                    return
                }
                token = granted
                paired = true
                pairing = false
                awaitingCode = false
                deviceName = "CastOS TV"
                error = null
                persist()
            }
            "denied" -> {
                error = "That password did not match."
                awaitingCode = true
            }
            "cancel" -> {
                pairing = false
                awaitingCode = false
                error = "The screen timed out. Try pairing again."
            }
            "playback" -> playback(message)
            "unpair" -> {
                token = ""
                paired = false
                deviceName = null
                forget()
                persist()
            }
        }
    }

    private fun playback(message: JsonObject) {
        if (!paired) return
        val state = message.str("state").orEmpty()
        if (state == "closed") {
            forget()
            return
        }
        val index = message.num("index") ?: now?.index ?: 0
        val trackId = message.str("trackId").orEmpty()
        val track = all.getOrNull(index)?.track
            ?: all.firstOrNull { it.track.id == trackId }?.track
            ?: now?.track
        playing = state == "playing" || state == "buffering" || state == "loading"
        casting = true
        val position = ((message.dbl("position") ?: 0.0) * 1000).toLong().coerceAtLeast(0L)
        val duration = ((message.dbl("duration") ?: 0.0) * 1000).toLong().takeIf { it > 0 }
            ?: track?.durationMs ?: 0L
        setNow(
            CastNow(
                title = message.str("title").orEmpty().ifBlank { track?.title.orEmpty() },
            artist = track?.artist.orEmpty(),
            album = track?.album.orEmpty(),
            art = track?.art,
                playing = playing,
                positionMs = position,
                durationMs = duration,
                index = index.coerceAtLeast(0),
                total = all.size,
                track = track,
            ),
        )
        if (index >= pushedThrough - 2) scope.launch { pump() }
    }

    // ------------------------------------------------------------------ queue loads

    private suspend fun resolve(tracks: List<Track>): List<PlayableTrack> {
        if (tracks.isEmpty()) return emptyList()
        val quality = Repo.settings().quality
        val resolved = runCatching {
            withContext(Dispatchers.IO) { Ia.resolve(tracks, quality) { Downloads.localUri(it) } }
        }.getOrDefault(emptyList())
        // The screen is a browser on another machine: only real https streams reach it.
        return resolved.filter { it.uri.startsWith("https://") }
    }

    fun cast(tracks: List<Track>, startIndex: Int, label: String, onLocalPause: () -> Unit) {
        if (tracks.isEmpty()) return
        error = null
        if (!paired) {
            error = "Pair with the CastOS screen first."
            return
        }
        beginBusy()
        scope.launch {
            try {
                val resolved = resolve(tracks)
                if (resolved.isEmpty()) {
                    error = "Nothing in this queue streams from the Archive, so there is nothing to send."
                    return@launch
                }
                all = resolved
                castQueue = resolved.map { it.track }
                queueTitle = label
                val start = startIndex.coerceIn(0, resolved.lastIndex)
                val head = resolved.drop(start + 1).take(CHUNK)
                post(
                    body("music").apply {
                        put("label", label)
                        put("index", start)
                        put("playing", true)
                        put("position", 0.0)
                        put("track", trackJson(resolved[start]))
                        put("queue", queueJson(head))
                    },
                )
                pushedThrough = start + 1 + head.size
                casting = true
                playing = true
                val firstTrack = resolved[start].track
                setNow(
                    CastNow(
                        title = firstTrack.title,
                        artist = firstTrack.artist,
                        album = firstTrack.album,
                        art = firstTrack.art,
                        playing = true,
                        positionMs = 0L,
                        durationMs = firstTrack.durationMs,
                        index = start,
                        total = resolved.size,
                        track = firstTrack,
                    ),
                )
                onLocalPause()
                delay(CHUNK_GAP_MS)
                pump()
            } catch (e: Exception) {
                error = e.message ?: "Couldn't send that queue"
            } finally {
                endBusy()
            }
        }
    }

    fun enqueue(tracks: List<Track>, next: Boolean) {
        if (tracks.isEmpty()) return
        error = null
        if (!paired || !casting) {
            error = "Pair with the CastOS screen first."
            return
        }
        beginBusy()
        scope.launch {
            try {
                val resolved = resolve(tracks)
                if (resolved.isEmpty()) {
                    error = "No castable audio in that selection."
                    return@launch
                }
                val before = all.size
                val at = if (next) (now?.index ?: 0) + 1 else before
                val stillPushing = pushedThrough < before
                // A track added at the very end of a fully pushed queue is an append; one added
                // right after the current track is an insert on both ends. Anything that falls
                // in the part still being pushed is left to the pump, so the screen's order stays
                // identical to the phone's instead of being sent twice.
                val send = (next && at <= pushedThrough) || (!next && !stillPushing)
                if (send) {
                    post(
                        body("music-queue").apply {
                            put("next", next)
                            put("add", queueJson(resolved))
                        },
                    )
                    pushedThrough += resolved.size
                }
                all = all.toMutableList().apply { addAll(at.coerceIn(0, size), resolved) }
                castQueue = all.map { it.track }
                delay(CHUNK_GAP_MS)
                pump()
            } catch (e: Exception) {
                error = e.message ?: "Couldn't add to the TV queue"
            } finally {
                endBusy()
            }
        }
    }

    /** Pushes the next slice of the queue the screen has not been given yet. */
    private suspend fun pump() {
        if (pumping || !paired) return
        if (pushedThrough >= all.size) return
        pumping = true
        try {
            while (pushedThrough < all.size) {
                val slice = all.drop(pushedThrough).take(CHUNK)
                if (slice.isEmpty()) break
                post(body("music-queue").apply { put("next", false); put("add", queueJson(slice)) })
                pushedThrough += slice.size
                delay(CHUNK_GAP_MS)
            }
        } finally {
            pumping = false
        }
    }

    // ------------------------------------------------------------------ transport

    fun togglePlayPause() {
        if (!paired) return
        post(body("music-control").apply { put("action", if (playing) "pause" else "play") })
        playing = !playing
        setNow(now?.copy(playing = playing))
    }

    fun next() {
        if (paired && casting) post(body("music-control").apply { put("action", "next") })
    }

    fun previous() {
        if (!paired || !casting) return
        val position = now?.positionMs ?: 0L
        if (position > 4_000L) seekToMs(0L)
        else post(body("music-control").apply { put("action", "prev") })
    }

    fun jumpTo(index: Int) {
        val track = all.getOrNull(index) ?: return
        if (!paired) return
        post(
            body("music-control").apply {
                put("action", "play-index")
                put("index", index)
                put("trackId", track.track.id)
            },
        )
    }

    fun seekToMs(positionMs: Long) {
        if (!paired) return
        post(
            body("music-control").apply {
                put("action", "seek")
                put("position", positionMs.coerceAtLeast(0L) / 1000.0)
            },
        )
    }

    fun seekToFraction(fraction: Float) {
        val duration = now?.durationMs ?: 0L
        if (duration > 0) seekToMs((duration * fraction.coerceIn(0f, 1f)).toLong())
    }

    // ------------------------------------------------------------------ messages

    private fun beginBusy() {
        busy = true
    }

    private fun endBusy() {
        busy = false
    }

    private fun body(type: String): MutableMap<String, kotlinx.serialization.json.JsonElement> = linkedMapOf(
        "app" to JsonPrimitive(APP),
        "v" to JsonPrimitive(VERSION),
        "from" to JsonPrimitive("phone"),
        "type" to JsonPrimitive(type),
        "session" to JsonPrimitive(session),
        "token" to JsonPrimitive(token),
        "at" to JsonPrimitive(System.currentTimeMillis()),
    )

    private fun post(fields: MutableMap<String, kotlinx.serialization.json.JsonElement>) {
        if (code.length != 11) return
        val payload = buildJsonObject { fields.forEach { (key, value) -> put(key, value) } }.toString()
        val request = Request.Builder()
            .url(BASE + code)
            .post(payload.toRequestBody("text/plain; charset=utf-8".toMediaType()))
            .build()
        runCatching {
            http.newCall(request).enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {}

                    override fun onResponse(call: Call, response: Response) {
                        response.close()
                    }
                },
            )
        }
    }

    private fun trackJson(playable: PlayableTrack): JsonObject {
        val track = playable.track
        val fields = linkedMapOf<String, kotlinx.serialization.json.JsonElement>()
        fields.put("id", track.id)
        fields.put("title", track.title)
        fields.put("artist", track.artist)
        fields.put("album", track.album)
        fields.put("duration", track.durationMs / 1000.0)
        fields.put("url", playable.uri)
        fields.put("mime", playable.mimeType.ifBlank { "audio/mpeg" })
        track.art?.let { fields.put("art", it) }
        return JsonObject(fields)
    }

    // Small helpers so message bodies read like the JSON they produce.
    private fun MutableMap<String, kotlinx.serialization.json.JsonElement>.put(key: String, value: String?) {
        this[key] = JsonPrimitive(value ?: "")
    }

    private fun MutableMap<String, kotlinx.serialization.json.JsonElement>.put(key: String, value: Int?) {
        this[key] = JsonPrimitive(value ?: 0)
    }

    private fun MutableMap<String, kotlinx.serialization.json.JsonElement>.put(key: String, value: Double?) {
        this[key] = JsonPrimitive(value ?: 0.0)
    }

    private fun MutableMap<String, kotlinx.serialization.json.JsonElement>.put(key: String, value: Boolean?) {
        this[key] = JsonPrimitive(value ?: false)
    }

    private fun queueJson(items: List<PlayableTrack>): kotlinx.serialization.json.JsonArray =
        kotlinx.serialization.json.buildJsonArray { items.forEach { add(trackJson(it)) } }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.dbl(key: String): Double? = str(key)?.toDoubleOrNull()

    private fun JsonObject.num(key: String): Int? = str(key)?.toIntOrNull()
}
