package app.spotless.mobile.playback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import app.spotless.mobile.net.Ia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

/**
 * Cover art as bytes, so the lock screen / One UI media panel can show the album image.
 * Remote https URLs are no good to a notification, and Media3 reads artworkData directly.
 * Images are shrunk to 512 px, cached on disk under filesDir/artwork and in a small LRU.
 */
object ArtworkBytes {

    private val memory = LruCache<String, ByteArray>(6)

    /** Drops the byte cache when the system asks for memory back; the files stay on disk. */
    fun trim() {
        runCatching { memory.evictAll() }
    }

    suspend fun load(context: Context, url: String?): ByteArray? {
        if (url.isNullOrBlank()) return null
        memory.get(url)?.let { return it }
        return withContext(Dispatchers.IO) {
            val dir = File(context.applicationContext.filesDir, "artwork").apply { mkdirs() }
            val file = File(dir, digest(url))
            val bytes = if (file.exists()) {
                runCatching { file.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() }
            } else {
                download(url)?.also { saved -> runCatching { file.writeBytes(saved) } }
            }
            bytes?.let { if (it.size <= 320_000) memory.put(url, it) }
            bytes
        }
    }

    private fun download(url: String): ByteArray? = runCatching {
        val request = Request.Builder().url(url).header("User-Agent", Ia.USER_AGENT).build()
        Ia.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val raw = response.body?.bytes() ?: return null
            shrink(raw)
        }
    }.getOrNull()

    private fun shrink(source: ByteArray): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(source, 0, source.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 512 && bounds.outHeight / (sample * 2) >= 512) sample *= 2
        // Lock screen art is never shown at full colour depth; 565 halves the temporary
        // bitmap while it is compressed back to JPEG.
        val bitmap = BitmapFactory.decodeByteArray(
            source,
            0,
            source.size,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            },
        ) ?: return null
        return ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 86, out)
            bitmap.recycle()
            out.toByteArray()
        }
    }

    private fun digest(value: String): String = MessageDigest.getInstance("SHA-1")
        .digest(value.toByteArray())
        .joinToString("") { "%02x".format(it) }
}
