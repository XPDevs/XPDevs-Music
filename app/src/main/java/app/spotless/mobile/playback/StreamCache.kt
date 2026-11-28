package app.spotless.mobile.playback

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/**
 * On-disk cache for streamed audio.
 *
 * Archive transfers are the slow part of this app: without a cache, scrubbing back, replaying a
 * song or skipping to a track you just heard re-downloads it from archive.org. Media3's
 * [SimpleCache] keeps the bytes it already received, so a replay is instant and seeking inside a
 * downloaded stretch costs nothing.
 */
@UnstableApi
object StreamCache {

    private var cache: SimpleCache? = null
    private var root: File? = null
    private var limitMb: Long = 0L
    private var context: Context? = null

    /** Opens the cache once per process. A size change rebuilds it on the next launch. */
    fun init(context: Context, sizeMb: Long) {
        val app = context.applicationContext
        this.context = app
        val wanted = sizeMb.coerceAtLeast(64L)
        if (cache != null && limitMb == wanted) return
        release()
        limitMb = wanted
        val directory = File(app.cacheDir, "stream")
        if (!directory.exists()) directory.mkdirs()
        root = directory
        cache = runCatching {
            SimpleCache(
                directory,
                LeastRecentlyUsedCacheEvictor(wanted * 1024L * 1024L),
                StandaloneDatabaseProvider(app),
            )
        }.getOrNull()
    }

    /** Puts the cache in front of the network source. Without an open cache it is a no-op. */
    fun wrap(upstream: DataSource.Factory): DataSource.Factory {
        val open = cache ?: return upstream
        return CacheDataSource.Factory()
            .setCache(open)
            .setUpstreamDataSourceFactory(upstream)
            // A half-written cache entry must never stop a song: fall back to the network.
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    fun sizeBytes(): Long {
        val directory = root ?: return 0
        return directory.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    fun clear() {
        val app = context ?: return
        val size = limitMb
        release()
        root?.deleteRecursively()
        if (size > 0) init(app, size)
    }

    private fun release() {
        runCatching { cache?.release() }
        cache = null
    }
}
