package com.example.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

data class ResearchSource(
    val title: String,
    val url: String,
    val snippet: String,
    val publishedDate: String,
    val retrievedAt: Long = System.currentTimeMillis()
)

data class WebFetchResult(
    val success: Boolean,
    val sources: List<ResearchSource> = emptyList(),
    val rawSummary: String = "",
    val errorMessage: String = ""
)

/**
 * Fetches real web sources via Wikipedia OpenSearch / REST summary API (no API key needed)
 * and direct user-supplied HTTPS URLs via OkHttp. Preserves URLs and retrieval timestamps.
 */
class WebResearchClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun searchPublicSources(query: String): WebFetchResult = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isBlank()) return@withContext WebFetchResult(false, errorMessage = "Enter a research topic or URL.")

        if (clean.startsWith("http://", ignoreCase = true) || clean.startsWith("https://", ignoreCase = true)) {
            return@withContext fetchUrlAsSource(clean)
        }

        val sources = mutableListOf<ResearchSource>()
        val now = System.currentTimeMillis()
        try {
            val encoded = URLEncoder.encode(clean, "UTF-8")
            val url = "https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=$encoded&srlimit=5&utf8=&format=json"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "ArenaStudioAndroid/1.0 (PersonalResearchWorkspace)")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext WebFetchResult(false, errorMessage = "Source query returned HTTP ${resp.code}.")
                }
                val body = resp.body?.string().orEmpty()
                val root = JSONObject(body)
                val items = root.optJSONObject("query")?.optJSONArray("search") ?: JSONArray()
                for (i in 0 until items.length()) {
                    val obj = items.getJSONObject(i)
                    val title = obj.optString("title")
                    val snippet = stripHtml(obj.optString("snippet"))
                    val ts = obj.optString("timestamp").take(10).ifBlank { "Date unavailable" }
                    val pageUrl = "https://en.wikipedia.org/wiki/${title.replace(' ', '_')}"
                    sources.add(
                        ResearchSource(
                            title = title,
                            url = pageUrl,
                            snippet = snippet,
                            publishedDate = "Updated $ts",
                            retrievedAt = now
                        )
                    )
                }
            }
            if (sources.isEmpty()) {
                WebFetchResult(false, errorMessage = "No public reference entries found for \"$clean\". Try a URL or broader term.")
            } else {
                val combined = sources.joinToString("\n\n") { "• ${it.title} (${it.publishedDate}): ${it.snippet}" }
                WebFetchResult(true, sources, combined)
            }
        } catch (e: Exception) {
            WebFetchResult(false, errorMessage = "Web research unavailable: ${e.message ?: "Network error"}")
        }
    }

    suspend fun fetchUrlAsSource(targetUrl: String): WebFetchResult = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(targetUrl.trim())
                .header("User-Agent", "ArenaStudioAndroid/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext WebFetchResult(false, errorMessage = "URL returned HTTP ${resp.code}.")
                }
                val html = resp.body?.string().orEmpty().take(120_000)
                val titleMatch = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                    .find(html)
                val title = stripHtml(titleMatch?.groupValues?.getOrNull(1).orEmpty()).ifBlank { targetUrl }
                val plain = stripHtml(
                    html.replace(Regex("<script[^>]*>.*?</script>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
                        .replace(Regex("<style[^>]*>.*?</style>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
                ).take(1200)
                val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                val src = ResearchSource(
                    title = title,
                    url = targetUrl.trim(),
                    snippet = plain.take(500),
                    publishedDate = "Fetched $dateFmt",
                    retrievedAt = System.currentTimeMillis()
                )
                WebFetchResult(true, listOf(src), plain.take(900))
            }
        } catch (e: Exception) {
            WebFetchResult(false, errorMessage = "Could not fetch URL: ${e.message ?: "Network error"}")
        }
    }

    fun encodeSourcesJson(sources: List<ResearchSource>): String {
        val arr = JSONArray()
        sources.forEach {
            arr.put(
                JSONObject()
                    .put("title", it.title)
                    .put("url", it.url)
                    .put("snippet", it.snippet)
                    .put("publishedDate", it.publishedDate)
                    .put("retrievedAt", it.retrievedAt)
            )
        }
        return arr.toString()
    }

    fun decodeSourcesJson(json: String): List<ResearchSource> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                ResearchSource(
                    title = o.optString("title"),
                    url = o.optString("url"),
                    snippet = o.optString("snippet"),
                    publishedDate = o.optString("publishedDate"),
                    retrievedAt = o.optLong("retrievedAt", 0L)
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun stripHtml(raw: String): String {
        return raw.replace(Regex("<[^>]+>"), " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
