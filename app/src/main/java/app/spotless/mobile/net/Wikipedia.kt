package app.spotless.mobile.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import java.net.URLEncoder

/** A short, already-summarised artist biography taken from Wikipedia. */
data class WikiSummary(
    val title: String,
    val description: String,
    val extract: String,
    val url: String,
    val thumbnail: String? = null,
)

/** What the About tab should draw while it waits for, or fails to find, an article. */
sealed interface WikiBio {
    /** The listener turned Wikipedia summaries off in Settings. */
    data object Off : WikiBio
    data object Missing : WikiBio
    data class Found(val summary: WikiSummary) : WikiBio
}

/**
 * Artist biographies from Wikipedia, summarised rather than reproduced.
 *
 * Two endpoints, both key-less and read-only:
 *  - the REST summary endpoint for the artist's own article (it already returns the lead
 *    section, two or three sentences, plus the canonical URL);
 *  - a one-result search, used only when the name is not a page title (e.g. an Archive
 *    creator string like "The Meters (musical group)").
 *
 * Only the opening summary is ever shown: [summarise] cuts the extract at a sentence boundary
 * so the About tab gets a paragraph, never the whole article. Everything is best-effort and
 * cached in memory; a miss simply leaves the archive.org details on their own.
 */
object Wikipedia {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Longest summary shown in the About tab. */
    private const val SUMMARY_CHARS = 560

    private val cache = object : LinkedHashMap<String, WikiSummary?>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, WikiSummary?>?): Boolean =
            size > 80
    }

    /** Words that make an article look like it is about an act rather than a namesake. */
    private val act = Regex(
        "(band|musical|singer|musician|composer|rapper|songwriter|duo|trio|group|orchestra|" +
            "ensemble|dj|producer|pianist|guitarist|drummer|vocalist|conductor|artist|" +
            "record label|discography)",
        RegexOption.IGNORE_CASE,
    )

    suspend fun artistSummary(name: String): WikiSummary? {
        val clean = name.trim()
        if (clean.length < 2) return null
        val key = clean.lowercase()
        synchronized(cache) {
            if (cache.containsKey(key)) return cache[key]
        }
        val found = withContext(Dispatchers.IO) {
            runCatching { summaryFor(clean) ?: searchAndSummarise(clean) }.getOrNull()
        }
        synchronized(cache) { cache[key] = found }
        return found
    }

    // ------------------------------------------------------------------ requests

    private fun summaryFor(title: String): WikiSummary? {
        val body = get(
            "https://en.wikipedia.org/api/rest_v1/page/summary/${pathEscape(title)}?redirect=true",
        ) ?: return null
        val root = runCatching { json.parseToJsonElement(body) as JsonObject }.getOrNull() ?: return null
        // Disambiguation pages list homonyms; there is nothing to summarise.
        if (root["type"]?.jsonPrimitive?.contentOrNull == "disambiguation") return null
        return read(root)
    }

    /** The Archive's creator string is often not a Wikipedia title, so try one search result. */
    private fun searchAndSummarise(name: String): WikiSummary? {
        val query = URLEncoder.encode(name, "UTF-8")
        val body = get(
            "https://en.wikipedia.org/w/api.php?action=query&format=json&list=search" +
                "&srnamespace=0&srlimit=1&srsearch=$query",
        ) ?: return null
        val root = runCatching { json.parseToJsonElement(body) as JsonObject }.getOrNull() ?: return null
        val hit = (root["query"] as? JsonObject)
            ?.get("search")
            ?.let { it as? kotlinx.serialization.json.JsonArray }
            ?.firstOrNull() as? JsonObject
        val title = hit?.get("title")?.jsonPrimitive?.contentOrNull ?: return null
        val found = summaryFor(title) ?: return null
        // A namesake (a town, a film) is worse than nothing: require an act-flavoured line.
        val probe = found.description + " " + found.extract.take(240)
        return if (act.containsMatchIn(probe)) found else null
    }

    /** Path-segment encoding: URLEncoder writes "+" for a space, which is a literal plus in a path. */
    private fun pathEscape(title: String): String =
        URLEncoder.encode(title.replace(' ', '_'), "UTF-8").replace("+", "%20")

    private fun get(url: String): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", Ia.USER_AGENT)
            .header("Accept", "application/json")
            .build()
        return runCatching {
            Ia.client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) null else response.body?.string()
            }
        }.getOrNull()
    }

    private fun read(root: JsonObject): WikiSummary? {
        val title = root["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val extract = summarise(root["extract"]?.jsonPrimitive?.contentOrNull.orEmpty())
        if (extract.length < 40) return null
        val description = root["description"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val page = (root["content_urls"] as? JsonObject)
            ?.get("desktop")?.let { it as? JsonObject }
            ?.get("page")?.jsonPrimitive?.contentOrNull
            ?: "https://en.wikipedia.org/wiki/" + pathEscape(title)
        val thumbnail = (root["thumbnail"] as? JsonObject)
            ?.get("source")?.jsonPrimitive?.contentOrNull
        return WikiSummary(
            title = title,
            description = description,
            extract = extract,
            url = page,
            thumbnail = thumbnail,
        )
    }

    /** Collapses whitespace and cuts the lead section at a sentence, never mid-word. */
    internal fun summarise(raw: String): String {
        val clean = raw.replace(Regex("\\s+"), " ").trim()
        if (clean.length <= SUMMARY_CHARS) return clean
        val cut = clean.take(SUMMARY_CHARS)
        val end = cut.indexOfLast { it == '.' || it == '!' || it == '?' }
        if (end > 200) return cut.substring(0, end + 1)
        val space = cut.lastIndexOf(' ')
        return if (space > 0) cut.substring(0, space).trimEnd() + "\u2026" else cut + "\u2026"
    }
}
