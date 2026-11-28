package app.spotless.mobile

import android.app.Application
import android.content.ComponentCallbacks2
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import app.spotless.mobile.data.AutoBackup
import app.spotless.mobile.data.DownloadService
import app.spotless.mobile.data.Downloads
import app.spotless.mobile.data.Repo
import app.spotless.mobile.playback.ArtworkBytes
import app.spotless.mobile.playback.PlaybackNotifications
import app.spotless.mobile.ui.AudioRoute

/**
 * Process-wide setup: one shared Coil loader with a real disk cache, so re-opening an album,
 * artist or playlist shows its artwork instantly instead of re-downloading it.
 */
class SpotlessApplication : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        Repo.init(this)
        // Names the car, the earbuds or the speaker in the player, like a streaming app does.
        AudioRoute.init(this)
        // Media card channel up front, so the notification can appear as soon as audio starts.
        PlaybackNotifications.ensureChannel(this)
        // Downloads are part of the app's storage, not a screen: load them before any queue is
        // built, so a downloaded song is always resolved from disk rather than streamed.
        Downloads.init(this)
        DownloadService.ensureChannel(this)
        // Reschedules itself on every launch, which also covers a phone restart.
        if (Repo.settings().autoBackup) AutoBackup.schedule(this)
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .memoryCache {
                // Artwork is small and the disk cache is warm, so a quarter of the heap was
                // wasted RAM: 12% keeps lists instant without competing with decoders.
                MemoryCache.Builder(this)
                    .maxSizePercent(0.12)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("artwork"))
                    .maxSizeBytes(96L * 1024 * 1024)
                    .build()
            }
            // archive.org thumbnails carry long-lived URLs; let Coil keep them across sessions.
            .respectCacheHeaders(false)
            .crossfade(180)
            .build()

    /**
     * Bitmap caches are the largest RAM consumer in a music app after the audio buffers, so
     * they are handed back the moment Android reports pressure. The disk cache keeps the
     * artwork, so nothing has to be re-downloaded.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            runCatching { Coil.imageLoader(this).memoryCache?.clear() }
            ArtworkBytes.trim()
        }
    }
}
