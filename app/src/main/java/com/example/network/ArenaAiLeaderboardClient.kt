package com.example.network

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class ArenaLeaderboardEntry(
    val rank: Int,
    val modelName: String,
    val organization: String,
    val rating: Double,
    val confidenceInterval: String,
    val votes: Long,
    val license: String
)

data class ArenaLeaderboardSnapshot(
    val category: String,
    val entries: List<ArenaLeaderboardEntry>,
    val sourceLabel: String,
    val fetchedAtMs: Long,
    val fromCache: Boolean = false
)

enum class ArenaLeaderboardCategory(val apiName: String, val label: String) {
    TEXT("text", "Text"),
    CODING("coding", "Coding"),
    VISION("vision", "Vision"),
    SEARCH("search", "Search")
}

/**
 * Fetches free, public Arena.ai / LMArena Elo leaderboard snapshots without any API key.
 * Primary source: community-maintained REST mirror api.wulong.dev.
 * Fallback source: raw GitHub JSON snapshot oolong-tea-2026/arena-ai-leaderboards.
 * Caches last successful response locally for offline browsing.
 */
class ArenaAiLeaderboardClient(private val context: Context? = null) {

    suspend fun fetchLeaderboard(
        category: ArenaLeaderboardCategory
    ): Result<ArenaLeaderboardSnapshot> = withContext(Dispatchers.IO) {
        val urls = listOf(
            "https://api.wulong.dev/arena-ai-leaderboards/v1/leaderboard?name=${category.apiName}" to "api.wulong.dev (Arena.ai public mirror)",
            "https://raw.githubusercontent.com/oolong-tea-2026/arena-ai-leaderboards/main/data/latest.json" to "GitHub public snapshot"
        )

        var lastError: Throwable? = null
        for ((urlStr, label) in urls) {
            try {
                val raw = httpGet(urlStr)
                val parsed = parseLeaderboardJson(raw, category.apiName)
                if (parsed.isNotEmpty()) {
                    val snapshot = ArenaLeaderboardSnapshot(
                        category = category.apiName,
                        entries = parsed,
                        sourceLabel = label,
                        fetchedAtMs = System.currentTimeMillis(),
                        fromCache = false
                    )
                    saveCache(category.apiName, raw, label)
                    return@withContext Result.success(snapshot)
                }
            } catch (e: Exception) {
                lastError = e
            }
        }

        // Offline fallback: return cached snapshot if available
        val cached = loadCache(category.apiName)
        if (cached != null) {
            return@withContext Result.success(cached)
        }

        Result.failure(lastError ?: IllegalStateException("Unable to load Arena.ai leaderboard right now."))
    }

    private fun httpGet(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 10000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "ArenaStudio-Android/1.0")
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code from $urlStr")
            }
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun cacheFile(category: String): File? {
        val dir = context?.filesDir ?: return null
        val folder = File(dir, "arena_leaderboard_cache").apply { mkdirs() }
        val safe = category.lowercase().replace(Regex("[^a-z0-9_]"), "")
        return File(folder, "$safe.json")
    }

    private fun saveCache(category: String, rawJson: String, sourceLabel: String) {
        runCatching {
            val wrapper = JSONObject().apply {
                put("sourceLabel", sourceLabel)
                put("fetchedAtMs", System.currentTimeMillis())
                put("payload", rawJson)
            }
            cacheFile(category)?.writeText(wrapper.toString(), Charsets.UTF_8)
        }
    }

    private fun loadCache(category: String): ArenaLeaderboardSnapshot? {
        return runCatching {
            val file = cacheFile(category) ?: return null
            if (!file.exists()) return null
            val wrapper = JSONObject(file.readText(Charsets.UTF_8))
            val payload = wrapper.optString("payload")
            val entries = parseLeaderboardJson(payload, category)
            if (entries.isEmpty()) return null
            ArenaLeaderboardSnapshot(
                category = category,
                entries = entries,
                sourceLabel = wrapper.optString("sourceLabel", "Local cache"),
                fetchedAtMs = wrapper.optLong("fetchedAtMs", file.lastModified()),
                fromCache = true
            )
        }.getOrNull()
    }

    companion object {
        const val ARENA_WEB_HOME_URL = "https://arena.ai/"
        const val LMARENA_MIRROR_URL = "https://lmarena.ai/"
        const val ARENA_LEADERBOARD_WEB_URL = "https://arena.ai/leaderboard"

        /**
         * Defensively parses common Arena.ai / LMArena leaderboard JSON response formats:
         * - Top-level array of model objects
         * - { "data": [...] }, { "leaderboard": [...] }, { "models": [...] }, { "entries": [...] }
         * - Category-keyed object like { "text": [...], "coding": [...] } or { "leaderboards": { "text": ... } }
         */
        fun parseLeaderboardJson(rawJson: String, category: String = "text"): List<ArenaLeaderboardEntry> {
            val trimmed = rawJson.trim()
            if (trimmed.isEmpty()) return emptyList()

            val array = runCatching {
                if (trimmed.startsWith("[")) {
                    JSONArray(trimmed)
                } else {
                    val obj = JSONObject(trimmed)
                    extractArrayFromObject(obj, category)
                }
            }.getOrNull() ?: return emptyList()

            val rawItems = buildList {
                for (i in 0 until array.length()) {
                    val o = array.optJSONObject(i) ?: continue
                    val model = o.optString("model_name")
                        .ifBlank { o.optString("model") }
                        .ifBlank { o.optString("name") }
                        .ifBlank { o.optString("key") }
                        .trim()
                    if (model.isBlank()) continue

                    val org = o.optString("organization")
                        .ifBlank { o.optString("provider") }
                        .ifBlank { o.optString("org") }
                        .ifBlank { o.optString("creator") }
                        .trim()

                    val rating = listOf("rating", "score", "elo", "arena_score")
                        .firstNotNullOfOrNull { k -> o.optDouble(k).takeIf { !it.isNaN() && it > 0.0 } }
                        ?: 0.0

                    val upper = o.optDouble("rating_upper").takeIf { !it.isNaN() && it > 0.0 }
                    val lower = o.optDouble("rating_lower").takeIf { !it.isNaN() && it > 0.0 }
                    val ci = when {
                        upper != null && lower != null -> "±${((upper - lower) / 2.0).toInt()}"
                        o.optString("confidence_interval").isNotBlank() -> o.optString("confidence_interval")
                        o.optString("ci").isNotBlank() -> o.optString("ci")
                        else -> ""
                    }

                    val votes = listOf("vote_count", "votes", "num_votes", "battles")
                        .firstNotNullOfOrNull { k -> o.optLong(k).takeIf { it > 0L } }
                        ?: 0L

                    val explicitRank = o.optInt("rank", 0)
                    val license = o.optString("license").ifBlank { o.optString("access") }.trim()

                    add(
                        ArenaLeaderboardEntry(
                            rank = explicitRank,
                            modelName = model,
                            organization = org,
                            rating = rating,
                            confidenceInterval = ci,
                            votes = votes,
                            license = license
                        )
                    )
                }
            }

            if (rawItems.isEmpty()) return emptyList()

            val sorted = rawItems.sortedWith(
                compareBy<ArenaLeaderboardEntry> { if (it.rank > 0) it.rank else Int.MAX_VALUE }
                    .thenByDescending { it.rating }
            )
            return sorted.mapIndexed { idx, item ->
                if (item.rank > 0) item else item.copy(rank = idx + 1)
            }.take(60)
        }

        private fun extractArrayFromObject(obj: JSONObject, category: String): JSONArray? {
            obj.optJSONArray(category)?.let { return it }
            obj.optJSONArray("entries")?.let { return it }
            obj.optJSONArray("leaderboard")?.let { return it }
            obj.optJSONArray("models")?.let { return it }
            obj.optJSONArray("data")?.let { return it }
            obj.optJSONArray("rows")?.let { return it }

            obj.optJSONObject("data")?.let { nested ->
                extractArrayFromObject(nested, category)?.let { return it }
            }
            obj.optJSONObject("leaderboards")?.let { lbs ->
                lbs.optJSONArray(category)?.let { return it }
                lbs.optJSONObject(category)?.let { nested ->
                    extractArrayFromObject(nested, category)?.let { return it }
                }
            }

            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val arr = obj.optJSONArray(k)
                if (arr != null && arr.length() > 0 && arr.optJSONObject(0) != null) {
                    return arr
                }
            }
            return null
        }

        fun isAllowedArenaHost(host: String?): Boolean {
            if (host.isNullOrBlank()) return false
            val lower = host.lowercase()
            return lower == "arena.ai" || lower.endsWith(".arena.ai") ||
                lower == "lmarena.ai" || lower.endsWith(".lmarena.ai") ||
                lower == "accounts.google.com" || lower == "challenges.cloudflare.com"
        }
    }
}
