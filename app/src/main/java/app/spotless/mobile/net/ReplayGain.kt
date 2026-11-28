package app.spotless.mobile.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap

/**
 * Per-track ReplayGain from the ID3 tag.
 *
 * Archive uploads are usually tagged, so a Range request for the first 256 KB is enough to read
 * the TXXX REPLAYGAIN_TRACK_GAIN frame. That lets normalisation follow each recording instead of
 * applying one global offset, which is the difference between "quieter" and "even".
 */
object ReplayGain {

    private val gains = ConcurrentHashMap<String, Float>()
    private val misses = ConcurrentHashMap.newKeySet<String>()

    suspend fun trackGain(trackId: String, url: String): Float? {
        if (!url.startsWith("http")) return null
        gains[trackId]?.let { return it }
        if (trackId in misses) return null
        val gain = withContext(Dispatchers.IO) { runCatching { read(url) }.getOrNull() }
        if (gain == null) misses += trackId else gains[trackId] = gain
        return gain
    }

    private fun read(url: String): Float? {
        val request = Request.Builder()
            .url(url)
            .header("Range", "bytes=0-262143")
            .header("User-Agent", Ia.USER_AGENT)
            .build()
        Ia.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body?.bytes() ?: return null
            return parse(body)
        }
    }

    /** Parses the first ID3v2 tag in [bytes] and returns the track gain in dB. */
    fun parse(bytes: ByteArray): Float? {
        if (bytes.size < 10) return null
        if (bytes[0].toInt() != 0x49 || bytes[1].toInt() != 0x44 || bytes[2].toInt() != 0x33) return null
        val version = bytes[3].toInt() and 0xFF
        if (version !in 3..4) return null
        val tagSize = synchsafe(bytes, 6, 4)
        val end = minOf(bytes.size, 10 + tagSize)
        var position = 10
        while (position + 10 <= end) {
            val frameId = String(bytes, position, 4, Charsets.ISO_8859_1)
            if (frameId.isBlank() || frameId[0].code == 0) break
            val frameSize = if (version == 4) {
                synchsafe(bytes, position + 4, 4)
            } else {
                bigEndian(bytes, position + 4, 4)
            }
            if (frameSize <= 0 || position + 10 + frameSize > end) break
            if (frameId == "TXXX") {
                parseTxxx(bytes, position + 10, frameSize)?.let { return it }
            }
            position += 10 + frameSize
        }
        return null
    }

    private fun parseTxxx(bytes: ByteArray, start: Int, length: Int): Float? {
        if (length < 2) return null
        val encoding = bytes[start].toInt() and 0xFF
        val wide = encoding == 1 || encoding == 2
        val end = start + length
        val description = StringBuilder()
        var index = start + 1
        if (wide) {
            while (index + 1 < end && !(bytes[index].toInt() == 0 && bytes[index + 1].toInt() == 0)) {
                description.append(bytes[index].toInt().toChar())
                index += 2
            }
            index += 2
        } else {
            while (index < end && bytes[index].toInt() != 0) {
                description.append((bytes[index].toInt() and 0xFF).toChar())
                index += 1
            }
            index += 1
        }
        if (!description.toString().uppercase().contains("REPLAYGAIN_TRACK_GAIN")) return null
        val value = StringBuilder()
        if (wide) {
            while (index + 1 < end && bytes[index].toInt() != 0) {
                value.append(bytes[index].toInt().toChar())
                index += 2
            }
        } else {
            while (index < end && bytes[index].toInt() != 0) {
                value.append((bytes[index].toInt() and 0xFF).toChar())
                index += 1
            }
        }
        val number = Regex("[-+]?\\d+(?:[.,]\\d+)?").find(value) ?: return null
        return number.value.replace(',', '.').toFloatOrNull()?.coerceIn(-18f, 12f)
    }

    private fun synchsafe(bytes: ByteArray, offset: Int, count: Int): Int {
        var value = 0
        for (index in 0 until count) {
            value = (value shl 7) or (bytes[offset + index].toInt() and 0x7F)
        }
        return value
    }

    private fun bigEndian(bytes: ByteArray, offset: Int, count: Int): Int {
        var value = 0
        for (index in 0 until count) {
            value = (value shl 8) or (bytes[offset + index].toInt() and 0xFF)
        }
        return value
    }
}
