package app.spotless.mobile.cast

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import app.spotless.mobile.data.Downloads
import app.spotless.mobile.data.PlayableTrack
import app.spotless.mobile.data.Repo
import app.spotless.mobile.data.Track
import app.spotless.mobile.net.Ia
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaQueueItem
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.images.WebImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the TV is playing right now, mirrored into the phone UI so the two never disagree. */
data class CastNow(
    val title: String,
    val artist: String,
    val album: String,
    val art: String?,
    val playing: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val index: Int,
    val total: Int,
    val track: Track?,
)

/** One row in the Cast sheet: a route the MediaRouter found on this network. */
data class CastDevice(val id: String, val name: String, val detail: String)

/**
 * Casting on top of the open-source Android Cast SDK (Apache-2.0) and Media3.
 *
 * The TV pulls the same archive.org streams directly, so nothing is rehosted. The receiver is
 * always Google's default media receiver: a custom, unregistered receiver app ID is what used to
 * leave the picker empty and the TV stuck on a loading screen.
 *
 * Two things matter for reliability:
 *  - Resolving a queue means one Archive request per release. A long playlist used to keep the
 *    TV waiting for the whole list, which looked like "stuck on loading". The first few tracks
 *    are now sent immediately and the rest of the queue is appended afterwards.
 *  - [busy] always ends: every operation clears it in a finally block and sync() has a watchdog.
 *
 * The session is polled instead of pushed through SessionManagerListener so a missing Play
 * Services update can never crash the app: every call is defensive.
 */
object Cast {

    /** How many tracks are resolved before the TV is allowed to start. */
    private const val HEAD = 10

    /** Google's default media receiver. Every Chromecast and Cast enabled TV already runs it. */
    private val RECEIVER_APP_ID = CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID

    /** A queue load that takes longer than this is reported instead of spinning forever. */
    private const val BUSY_TIMEOUT_MS = 25_000L

    /** How long a queued hand-over waits for a device to be picked before it is dropped. */
    private const val HANDOFF_TIMEOUT_MS = 120_000L

    var available by mutableStateOf(false)
        private set
    /** Why the Cast SDK refused to start, shown in the picker so failures are explainable. */
    var initError by mutableStateOf<String?>(null)
        private set
    var deviceName by mutableStateOf<String?>(null)
        private set
    var casting by mutableStateOf(false)
        private set
    var playing by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
    var queueTitle by mutableStateOf("")
        private set
    /** The receiver's current item, or null when nothing is loaded. */
    var now by mutableStateOf<CastNow?>(null)
        private set
    /** The queue that was handed to the receiver, in the order the TV plays it. */
    var castQueue by mutableStateOf<List<Track>>(emptyList())
        private set

    /**
     * True when a receiver is attached and already has something loaded, playing or paused. New
     * selections go to the TV then; a session that is merely remembered (dead WiFi, TV asleep)
     * must never swallow a play tap.
     */
    val sessionLive: Boolean get() = casting || now != null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var castContext: CastContext? = null
    private var remote: RemoteMediaClient? = null

    // Receiver item IDs are not positions, so each one is mapped back to its track.
    private val trackById = linkedMapOf<Int, Track>()
    private val idOfTrack = HashMap<String, Int>()
    private var nextItemId = 1

    private var busyAt = 0L
    private var connecting = false

    /** Queue hand-over remembered for the Cast SDK's own chooser. */
    private var pendingHandoff: (() -> Unit)? = null
    private var pendingHandoffAt = 0L

    /**
     * Discovery filter for the same receiver [CastOptionsProvider] hands the SDK, so the list can
     * never search for one app ID while the session starts another.
     */
    val selector: MediaRouteSelector
        get() = MediaRouteSelector.Builder()
            .addControlCategory(CastMediaControlIntent.categoryForCast(RECEIVER_APP_ID))
            .build()

    /**
     * Safe to call repeatedly, and retryable: a failed start is not cached, so turning the
     * switch off and on again (or tapping Try again in the picker) can recover.
     */
    fun init(context: Context) {
        if (castContext != null) {
            available = true
            sync()
            return
        }
        val built = runCatching { CastContext.getSharedInstance(context) }
        castContext = built.getOrNull()
        available = castContext != null
        initError = if (available) null else {
            built.exceptionOrNull()?.let { error ->
                buildString {
                    append(error.message ?: error.javaClass.simpleName)
                    (error.cause?.message)?.let { append(" \u2014 ").append(it) }
                }
            } ?: "The Cast SDK did not start on this device."
        }
        // Sessions start and stop in the background; the listener is what keeps the UI honest
        // when the TV is turned off or the WiFi drops.
        if (available) {
            runCatching {
                castContext?.sessionManager?.addSessionManagerListener(sessionListener, CastSession::class.java)
            }
        }
        sync()
    }

    fun currentSession(): CastSession? = runCatching { castContext?.sessionManager?.currentCastSession }.getOrNull()

    private fun beginBusy() {
        busy = true
        busyAt = System.currentTimeMillis()
    }

    private fun endBusy() {
        busy = false
        connecting = false
    }

    /** Cheap poll of the Cast session; called while the app is open and cast is enabled. */
    fun sync() {
        val session = currentSession()
        val client = runCatching { session?.remoteMediaClient }.getOrNull()
        if (client !== remote) {
            remote?.let { runCatching { it.unregisterCallback(statusCallback) } }
            remote = client
            client?.let { runCatching { it.registerCallback(statusCallback) } }
        }
        deviceName = session?.castDevice?.friendlyName
        runPendingHandoff()
        val status = runCatching { client?.mediaStatus }.getOrNull()
        // A receiver with a queue loaded counts as casting even while it is paused or spinning
        // up, so the phone never treats the session as idle and plays locally instead.
        casting = client != null && status != null &&
            (status.playerState != MediaStatus.PLAYER_STATE_IDLE || status.mediaInfo != null)
        playing = runCatching { client?.isPlaying == true }.getOrDefault(false)
        if (client == null) {
            queueTitle = ""
            forgetIdle()
        } else {
            if (connecting) endBusy()
            if (busy && System.currentTimeMillis() - busyAt > BUSY_TIMEOUT_MS) {
                endBusy()
                if (error == null) error = "The device didn't answer in time. Try again."
            }
            now = readNow(client)
        }
    }

    private fun forgetIdle() {
        trackById.clear()
        idOfTrack.clear()
        nextItemId = 1
        castQueue = emptyList()
        now = null
    }

    private fun readNow(client: RemoteMediaClient): CastNow? {
        val status = runCatching { client.mediaStatus }.getOrNull() ?: return null
        val info = status.mediaInfo ?: return null
        val metadata = info.metadata
        val track = trackById[status.currentItemId]
        val index = castQueue.indexOfFirst { it.id == track?.id }
        return CastNow(
            title = metadata?.getString(MediaMetadata.KEY_TITLE).orEmpty(),
            artist = metadata?.getString(MediaMetadata.KEY_ARTIST).orEmpty(),
            album = metadata?.getString(MediaMetadata.KEY_ALBUM_TITLE).orEmpty(),
            art = metadata?.images?.firstOrNull()?.url?.toString(),
            playing = runCatching { client.isPlaying }.getOrDefault(false),
            positionMs = runCatching { client.approximateStreamPosition }.getOrDefault(0L).coerceAtLeast(0L),
            durationMs = runCatching { client.streamDuration }.getOrDefault(0L).takeIf { it > 0 }
                ?: runCatching { info.streamDuration }.getOrDefault(0L),
            index = index.coerceAtLeast(0),
            total = castQueue.size,
            track = track,
        )
    }

    private val statusCallback = object : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() {
            casting = runCatching {
                val status = remote?.mediaStatus
                status != null &&
                    (status.playerState != MediaStatus.PLAYER_STATE_IDLE || status.mediaInfo != null)
            }.getOrDefault(false)
            playing = runCatching { remote?.isPlaying == true }.getOrDefault(false)
            remote?.let { client -> now = readNow(client) }
        }

        override fun onMetadataUpdated() {
            sync()
        }
    }

    /**
     * The Cast SDK's own route chooser only picks a device; it knows nothing about this app's
     * queue. This remembers the hand-over so [sync] can run it the moment the session comes
     * up, which is what lets the app drop its custom picker entirely.
     */
    fun handoffOnConnect(tracks: List<Track>, startIndex: Int, label: String, onLocalPause: () -> Unit) {
        if (tracks.isEmpty() || casting) return
        pendingHandoff = { cast(tracks, startIndex, label, onLocalPause) }
        pendingHandoffAt = System.currentTimeMillis()
    }

    fun cancelHandoff() {
        pendingHandoff = null
    }

    private fun runPendingHandoff() {
        val handoff = pendingHandoff ?: return
        if (System.currentTimeMillis() - pendingHandoffAt > HANDOFF_TIMEOUT_MS) {
            pendingHandoff = null
            return
        }
        if (deviceName == null || busy || casting) return
        pendingHandoff = null
        handoff()
    }

    // ------------------------------------------------------------------ discovery

    /** Devices the MediaRouter can see right now. */
    var devices by mutableStateOf<List<CastDevice>>(emptyList())
        private set
    var scanning by mutableStateOf(false)
        private set

    private var mediaRouter: MediaRouter? = null
    private var multicast: WifiManager.MulticastLock? = null
    private var scanAttached = false

    private val routeCallback = object : MediaRouter.Callback() {
        override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = publishDevices()

        override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = publishDevices()

        override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = publishDevices()
    }

    private val sessionListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarted(session: CastSession, sessionId: String) = sync()

        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) = sync()

        override fun onSessionEnded(session: CastSession, error: Int) {
            casting = false
            playing = false
            endBusy()
            forgetIdle()
            sync()
        }

        override fun onSessionStarting(session: CastSession) = beginBusy()

        override fun onSessionStartFailed(session: CastSession, error: Int) {
            endBusy()
            this@Cast.error = "The TV didn't start the receiver (code $error)."
        }

        override fun onSessionEnding(session: CastSession) = Unit

        override fun onSessionResuming(session: CastSession, sessionId: String) = Unit

        override fun onSessionResumeFailed(session: CastSession, error: Int) = sync()

        override fun onSessionSuspended(session: CastSession, reason: Int) = sync()
    }

    /**
     * Starts Cast discovery and keeps [devices] current while the picker is open.
     *
     * The Cast SDK also scans on its own schedule, but not on demand: an explicit MediaRouter
     * callback with CALLBACK_FLAG_REQUEST_DISCOVERY makes the first scan start immediately, which
     * is what a plain list needs. The multicast lock is what lets Android deliver the mDNS answers
     * to this process on networks that filter multicast.
     */
    fun startScan(context: Context) {
        init(context)
        val router = runCatching { MediaRouter.getInstance(context.applicationContext) }.getOrNull() ?: return
        mediaRouter = router
        acquireMulticast(context)
        if (!scanAttached) {
            runCatching {
                router.addCallback(selector, routeCallback, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY)
            }
            scanAttached = true
        }
        scanning = true
        publishDevices()
    }

    fun stopScan() {
        scanning = false
        val router = mediaRouter
        if (router != null && scanAttached) runCatching { router.removeCallback(routeCallback) }
        scanAttached = false
        releaseMulticast()
    }

    /**
     * Selects a discovered route. This is the same call Google's own chooser makes, so the SDK
     * starts the session and [handoffOnConnect] sends the queue once it is up. Every failure is
     * reported instead of being swallowed, because a silent tap was indistinguishable from a
     * TV that never answered.
     */
    fun connectTo(context: Context, id: String): Boolean {
        val router = mediaRouter
            ?: runCatching { MediaRouter.getInstance(context.applicationContext) }.getOrNull()
        if (router == null) {
            error = "Cast is not ready yet. Close this sheet and open it again."
            return false
        }
        val route = runCatching { router.routes.firstOrNull { it.id == id } }.getOrNull()
        if (route == null) {
            error = "That device is gone. Wait for it to show up again."
            return false
        }
        val selected = runCatching { router.selectRoute(route) }.isSuccess
        if (!selected) error = "Android refused that device. Try it again."
        return selected
    }

    private fun publishDevices() {
        val router = mediaRouter ?: return
        devices = runCatching {
            router.routes
                .filter { it.matchesSelector(selector) }
                .filter { it.playbackType != MediaRouter.RouteInfo.PLAYBACK_TYPE_LOCAL }
                .map { route ->
                    CastDevice(
                        id = route.id,
                        name = route.name,
                        detail = route.description?.toString()?.takeIf { it.isNotBlank() }
                            ?: "Google Cast",
                    )
                }
                .distinctBy { it.id }
        }.getOrDefault(emptyList())
    }

    private fun acquireMulticast(context: Context) {
        if (multicast?.isHeld == true) return
        val wifi = runCatching {
            context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        }.getOrNull() ?: return
        multicast = runCatching {
            wifi.createMulticastLock("spotless-cast").apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
    }

    private fun releaseMulticast() {
        runCatching { multicast?.takeIf { it.isHeld }?.release() }
        multicast = null
    }

    /** Android 13+ withholds Cast discovery until this runtime permission is granted. */
    fun needsNearbyPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.NEARBY_WIFI_DEVICES,
            ) != PackageManager.PERMISSION_GRANTED

    fun disconnect() {
        error = null
        runCatching { castContext?.sessionManager?.endCurrentSession(true) }
        queueTitle = ""
        forgetIdle()
        casting = false
        playing = false
        endBusy()
    }

    // ------------------------------------------------------------------ transport

    fun togglePlayPause() {
        val client = remote ?: return
        if (playing) runCatching { client.pause() } else runCatching { client.play() }
    }

    fun next() {
        val client = remote ?: return
        runCatching { client.queueNext(null) }
    }

    fun previous() {
        val client = remote ?: return
        val position = runCatching { client.approximateStreamPosition }.getOrDefault(0L)
        if (position > 4_000L) {
            runCatching { client.seek(0L) }
        } else {
            runCatching { client.queuePrev(null) }
        }
    }

    fun jumpTo(index: Int) {
        val client = remote ?: return
        val track = castQueue.getOrNull(index) ?: return
        val itemId = idOfTrack[track.id] ?: return
        runCatching { client.queueJumpToItem(itemId, null) }
    }

    fun seekToMs(positionMs: Long) {
        runCatching { remote?.seek(positionMs.coerceAtLeast(0L)) }
    }

    fun seekToFraction(fraction: Float) {
        val duration = now?.durationMs ?: 0L
        if (duration > 0) seekToMs((duration * fraction.coerceIn(0f, 1f)).toLong())
    }

    // ------------------------------------------------------------------ queue loads

    private suspend fun resolve(tracks: List<Track>): List<PlayableTrack> {
        if (tracks.isEmpty()) return emptyList()
        val quality = Repo.settings().quality
        val resolved = runCatching {
            withContext(Dispatchers.IO) { Ia.resolve(tracks, quality) { Downloads.localUri(it) } }
        }.getOrDefault(emptyList())
        // A TV cannot read this phone's storage, so only real https streams can be cast.
        return resolved.filter { it.uri.startsWith("https://") }
    }

    private fun register(playable: PlayableTrack): MediaQueueItem {
        val id = nextItemId++
        trackById[id] = playable.track
        idOfTrack[playable.track.id] = id
        val track = playable.track
        val metadata = MediaMetadata(MediaMetadata.MEDIA_TYPE_MUSIC_TRACK).apply {
            putString(MediaMetadata.KEY_TITLE, track.title)
            putString(MediaMetadata.KEY_ARTIST, track.artist.ifBlank { track.album })
            putString(MediaMetadata.KEY_ALBUM_TITLE, track.album)
            track.art?.let { addImage(WebImage(Uri.parse(it))) }
        }
        val info = MediaInfo.Builder(playable.uri)
            .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType(playable.mimeType.ifBlank { "audio/mpeg" })
            .setMetadata(metadata)
            .build()
        return MediaQueueItem.Builder(info).setItemId(id).build()
    }

    private fun unregister(items: List<MediaQueueItem>) {
        items.forEach { item ->
            val track = trackById.remove(item.itemId)
            if (track != null && idOfTrack[track.id] == item.itemId) idOfTrack.remove(track.id)
        }
    }

    /**
     * Sends [tracks] to the TV, starting at [startIndex]. The first few tracks go out straight
     * away; the earlier and remaining tracks are resolved and inserted afterwards, so a long
     * playlist starts on the TV in seconds instead of waiting for every release.
     */
    fun cast(tracks: List<Track>, startIndex: Int, label: String, onLocalPause: () -> Unit) {
        if (tracks.isEmpty()) return
        error = null
        beginBusy()
        scope.launch {
            try {
                val client = remote
                if (client == null) {
                    error = "Pick a device first."
                    return@launch
                }
                val start = startIndex.coerceIn(0, tracks.lastIndex)
                val headSource = tracks.subList(start, minOf(start + HEAD, tracks.size))
                val head = resolve(headSource)
                if (head.isEmpty()) {
                    error = "Nothing in this queue streams from the Archive, so there is nothing to cast."
                    return@launch
                }
                trackById.clear()
                idOfTrack.clear()
                nextItemId = 1
                val headItems = head.map { register(it) }
                val loaded = runCatching {
                    client.queueLoad(headItems.toTypedArray(), 0, MediaStatus.REPEAT_MODE_REPEAT_OFF, 0L, null)
                }
                if (loaded.isFailure) {
                    forgetIdle()
                    error = loaded.exceptionOrNull()?.message ?: "The device refused that queue."
                    return@launch
                }
                castQueue = head.map { it.track }
                queueTitle = label
                onLocalPause()
                sync()

                if (start > 0) {
                    val earlier = resolve(tracks.subList(0, start))
                    if (earlier.isNotEmpty()) {
                        val items = earlier.map { register(it) }
                        val firstId = headItems.first().itemId
                        val inserted = runCatching { client.queueInsertItems(items.toTypedArray(), firstId, null) }
                        if (inserted.isSuccess) castQueue = earlier.map { it.track } + castQueue else unregister(items)
                    }
                }
                if (start + HEAD < tracks.size) {
                    val later = resolve(tracks.subList(start + HEAD, tracks.size))
                    if (later.isNotEmpty()) {
                        val items = later.map { register(it) }
                        val appended = runCatching { client.queueInsertItems(items.toTypedArray(), 0, null) }
                        if (appended.isSuccess) castQueue = castQueue + later.map { it.track } else unregister(items)
                    }
                }
                sync()
            } catch (e: Exception) {
                error = e.message ?: "Casting failed"
            } finally {
                endBusy()
            }
        }
    }

    /** Adds [tracks] to the TV queue: right after the current item, or at the end. */
    fun enqueue(tracks: List<Track>, next: Boolean) {
        if (tracks.isEmpty()) return
        error = null
        beginBusy()
        scope.launch {
            try {
                val client = remote
                if (client == null) {
                    error = "Pick a device first."
                    return@launch
                }
                val castable = resolve(tracks)
                if (castable.isEmpty()) {
                    error = "No castable audio in that selection."
                    return@launch
                }
                val items = castable.map { register(it) }
                val at = if (next) (now?.index ?: -1) + 1 else -1
                val before = if (next && at in castQueue.indices) idOfTrack[castQueue[at].id] ?: 0 else 0
                val added = runCatching { client.queueInsertItems(items.toTypedArray(), before, null) }
                if (added.isFailure) {
                    unregister(items)
                    error = added.exceptionOrNull()?.message ?: "The device refused that queue change."
                    return@launch
                }
                castQueue = if (before == 0) {
                    castQueue + castable.map { it.track }
                } else {
                    castQueue.toMutableList().apply { addAll(at, castable.map { it.track }) }
                }
                sync()
            } catch (e: Exception) {
                error = e.message ?: "Couldn't add to the TV queue"
            } finally {
                endBusy()
            }
        }
    }

    fun clearError() {
        error = null
    }
}
