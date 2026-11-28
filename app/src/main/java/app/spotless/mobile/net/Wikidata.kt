package app.spotless.mobile.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import app.spotless.mobile.data.dedupeKey
import java.net.URLEncoder

/**
 * Artist portraits from Wikidata, and nothing else: the Archive has no artist photography, so
 * the credit rows and artist pages borrow the portrait Wikidata records for the act (P18).
 *
 * Two requests, both to wikidata.org, kept in a small session cache; Coil then caches the image.
 * Everything is best-effort: a miss falls back to the cover that is already on screen.
 */
object Wikidata {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val cache = object : LinkedHashMap<String, String?>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String?>?): Boolean =
            size > 120
    }

    private val act = Regex(
        "(band|musical|singer|musician|composer|rapper|songwriter|duo|trio|group|orchestra|" +
            "ensemble|dj|producer|pianist|guitarist|drummer|vocalist|conductor|artist)",
        RegexOption.IGNORE_CASE,
    )
    private val notAnAct = Regex(
        "(album|song|single|record label|film|company|magazine|book|painting|studio)",
        RegexOption.IGNORE_CASE,
    )

    /** Portrait URL for an artist name, or null when Wikidata has no confident match. */
    suspend fun artistImage(name: String): String? {
        val clean = name.trim()
        if (clean.length < 2) return null
        val key = clean.lowercase()
        synchronized(cache) {
            if (cache.containsKey(key)) return cache[key]
        }
        val found = withContext(Dispatchers.IO) {
            runCatching { resolve(clean) }.getOrNull()
        }
        synchronized(cache) { cache[key] = found }
        return found
    }

    // ------------------------------------------------------------------ song titles

    private val songCache = object : LinkedHashMap<String, String?>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String?>?): Boolean =
            size > 80
    }

    private val songWord = Regex("(song|single|composition|track|ballad|anthem)", RegexOption.IGNORE_CASE)
    private val notSong = Regex("(^album|^ep |record label|film|video game|book)", RegexOption.IGNORE_CASE)

    /**
     * Wikidata's proper name for a recording, so the lyrics search can use the name the song is
     * actually filed under instead of an upload title like "01 - mood_indigo_64kb".
     *
     * Only an item described as a song, whose label matches what is playing, is accepted; the
     * caller still verifies the act against the lyrics database, so a namesake is harmless.
     */
    suspend fun songTitle(artist: String, title: String): String? {
        val wanted = title.trim()
        if (wanted.length < 2) return null
        val key = artist.trim().lowercase() + "|" + wanted.lowercase()
        synchronized(songCache) {
            if (songCache.containsKey(key)) return songCache[key]
        }
        val found = withContext(Dispatchers.IO) {
            runCatching { resolveSong(artist.trim(), wanted) }.getOrNull()
        }
        synchronized(songCache) { songCache[key] = found }
        return found
    }

    private suspend fun resolveSong(artist: String, title: String): String? {
        val query = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" ")
        val url = "https://www.wikidata.org/w/api.php?action=wbsearchentities&format=json" +
            "&language=en&uselang=en&type=item&limit=10&search=" + URLEncoder.encode(query, "UTF-8")
        val root = json.parseToJsonElement(Ia.getText(url)).asObject() ?: return null
        val hits = root["search"]?.asArray() ?: return null
        val wantedKey = dedupeKey(title)
        if (wantedKey.isBlank()) return null
        return hits.mapNotNull { element ->
            val hit = element.asObject() ?: return@mapNotNull null
            val label = (hit["label"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val description = (hit["description"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            if (label.isBlank()) return@mapNotNull null
            if (!songWord.containsMatchIn(description)) return@mapNotNull null
            if (notSong.containsMatchIn(description)) return@mapNotNull null
            val labelKey = dedupeKey(label)
            val rank = when {
                labelKey == wantedKey -> 2
                labelKey.contains(wantedKey) || wantedKey.contains(labelKey) -> 1
                else -> return@mapNotNull null
            }
            label to rank
        }.maxByOrNull { it.second }?.first
    }

    private suspend fun resolve(name: String): String? {
        val ids = searchEntities(name)
        if (ids.isEmpty()) return null
        return fetchPortraits(ids).firstOrNull { it != null }
    }

    private suspend fun searchEntities(name: String): List<String> {
        val url = "https://www.wikidata.org/w/api.php?action=wbsearchentities&format=json" +
            "&language=en&uselang=en&type=item&limit=8&search=" + URLEncoder.encode(name, "UTF-8")
        val root = json.parseToJsonElement(Ia.getText(url)).asObject() ?: return emptyList()
        val hits = root["search"]?.asArray() ?: return emptyList()
        return hits.mapNotNull { element ->
            val hit = element.asObject() ?: return@mapNotNull null
            val id = (hit["id"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            val label = (hit["label"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val description = (hit["description"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            when {
                description.isNotBlank() && notAnAct.containsMatchIn(description) -> null
                label.equals(name, true) -> id
                description.isNotBlank() &&
                    act.containsMatchIn(description) &&
                    label.startsWith(name.take(4), true) -> id
                else -> null
            }
        }.take(3)
    }

    private suspend fun fetchPortraits(ids: List<String>): List<String?> {
        val url = "https://www.wikidata.org/w/api.php?action=wbgetentities&format=json&props=claims&ids=" +
            URLEncoder.encode(ids.joinToString("|"), "UTF-8")
        val root = json.parseToJsonElement(Ia.getText(url)).asObject() ?: return emptyList()
        val entities = root["entities"]?.asObject() ?: return emptyList()
        return ids.map { id ->
            val claims = entities[id]?.asObject()?.get("claims") as? JsonObject
            val claim = claims?.get("P18")?.asArray()?.firstOrNull()?.asObject()
            val value = (claim?.get("mainsnak") as? JsonObject)
                ?.get("datavalue") as? JsonObject
            val file = ((value?.get("value")) as? JsonPrimitive)?.contentOrNull
            if (file.isNullOrBlank()) null else fileUrl(file)
        }
    }

    /** Wikidata records the Commons file name; Special:FilePath serves a sized thumbnail. */
    private fun fileUrl(file: String): String {
        val name = file.removePrefix("File:").trim()
        val encoded = name.split(' ').joinToString("%20") { URLEncoder.encode(it, "UTF-8") }
        return "https://www.wikidata.org/wiki/Special:FilePath/$encoded?width=640"
    }

    private fun JsonElement.asObject(): JsonObject? = this as? JsonObject
    private fun JsonElement.asArray(): JsonArray? = this as? JsonArray
}
