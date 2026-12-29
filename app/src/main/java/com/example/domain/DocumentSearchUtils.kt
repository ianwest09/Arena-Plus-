package com.example.domain

import com.example.data.local.DocumentEntity

data class DocumentSearchResult(
    val document: DocumentEntity,
    val snippet: String,
    val matchedField: String,
    val matchCount: Int,
    val score: Double,
    val semanticScore: Float = 0f,
    val bestChunkIndex: Int? = null,
    val retrievalSource: String = "FTS4"
)

/**
 * Helpers for offline SQLite FTS4 querying, safe token sanitization,
 * deterministic ranking (since FTS4 lacks FTS5's bm25()), and snippet extraction.
 */
object DocumentSearchUtils {

    private val NON_TOKEN_REGEX = Regex("[^\\p{L}\\p{N}_]+")
    private val WHITESPACE_REGEX = Regex("\\s+")

    /**
     * Converts raw user search text into lowercase alphanumeric tokens.
     */
    fun extractSearchTokens(rawQuery: String): List<String> {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) return emptyList()
        return trimmed
            .split(NON_TOKEN_REGEX)
            .map { it.trim().lowercase() }
            .filter { it.length >= 2 || (it.length == 1 && it[0].isDigit()) }
            .distinct()
            .take(12)
    }

    /**
     * Builds a safe SQLite FTS4 MATCH expression with prefix matching (`term*`).
     * Strips FTS4 syntax characters (`"`, `*`, `:`, `^`, `(`, `)`, `-`, etc.)
     * so user queries can never throw SQLiteException.
     */
    fun buildFtsQuery(rawQuery: String): String {
        val tokens = extractSearchTokens(rawQuery)
        if (tokens.isEmpty()) return ""
        return tokens.joinToString(" ") { "$it*" }
    }

    /**
     * Scores a matching document deterministically (higher = more relevant).
     * Rewards title matches, exact phrase matches, and total term frequency.
     */
    fun scoreDocument(doc: DocumentEntity, rawQuery: String, tokens: List<String>): DocumentSearchResult {
        val lowerQuery = rawQuery.trim().lowercase()
        val lowerTitle = doc.title.lowercase()
        val lowerText = doc.extractedText.lowercase()
        val lowerTables = doc.extractedTablesText.lowercase()
        val lowerDates = doc.detectedDatesCsv.lowercase()
        val lowerSummary = doc.summary.lowercase()

        var score = 0.0
        var totalHits = 0
        var matchedField = "Text"

        if (lowerQuery.isNotBlank()) {
            if (lowerTitle.contains(lowerQuery)) score += 40.0
            if (lowerText.contains(lowerQuery)) score += 18.0
            if (lowerTables.contains(lowerQuery)) score += 12.0
            if (lowerDates.contains(lowerQuery)) score += 10.0
        }

        var bestFieldHits = 0
        val fieldWeights = listOf(
            Triple("Title", lowerTitle, 12.0),
            Triple("Text", lowerText, 2.0),
            Triple("Tables", lowerTables, 3.5),
            Triple("Dates", lowerDates, 4.0),
            Triple("Summary", lowerSummary, 1.5)
        )

        for ((fieldName, content, weight) in fieldWeights) {
            if (content.isEmpty()) continue
            var fieldHits = 0
            for (token in tokens) {
                val count = countOccurrences(content, token, maxCount = 30)
                if (count > 0) {
                    fieldHits += count
                    totalHits += count
                    score += count.coerceAtMost(10) * weight
                }
            }
            if (fieldHits > bestFieldHits) {
                bestFieldHits = fieldHits
                matchedField = fieldName
            }
        }

        val snippetSource = when (matchedField) {
            "Title" -> doc.extractedText.ifBlank { doc.summary }
            "Tables" -> doc.extractedTablesText.ifBlank { doc.extractedText }
            "Dates" -> if (doc.detectedDatesCsv.isNotBlank()) "Dates: ${doc.detectedDatesCsv}" else doc.extractedText
            "Summary" -> doc.summary.ifBlank { doc.extractedText }
            else -> doc.extractedText.ifBlank { doc.summary }
        }

        val snippet = buildMatchSnippet(snippetSource, lowerQuery, tokens, maxChars = 180)
        return DocumentSearchResult(
            document = doc,
            snippet = snippet,
            matchedField = matchedField,
            matchCount = totalHits.coerceAtLeast(1),
            score = score
        )
    }

    /**
     * Extracts a compact single-line preview window centered around the first query/token match.
     */
    fun buildMatchSnippet(
        source: String,
        rawQueryLower: String,
        tokens: List<String>,
        maxChars: Int = 180
    ): String {
        val normalized = source.replace(WHITESPACE_REGEX, " ").trim()
        if (normalized.isEmpty()) return ""

        val lower = normalized.lowercase()
        var matchIndex = if (rawQueryLower.length >= 2) lower.indexOf(rawQueryLower) else -1
        if (matchIndex < 0) {
            for (token in tokens) {
                val idx = lower.indexOf(token)
                if (idx >= 0) {
                    matchIndex = idx
                    break
                }
            }
        }

        if (matchIndex < 0) {
            return if (normalized.length > maxChars) normalized.take(maxChars).trimEnd() + "…" else normalized
        }

        val leadingContext = (maxChars / 3).coerceAtLeast(36)
        val start = (matchIndex - leadingContext).coerceAtLeast(0)
        val end = (start + maxChars).coerceAtMost(normalized.length)
        val adjustedStart = if (end - start < maxChars && start > 0) {
            (end - maxChars).coerceAtLeast(0)
        } else start

        val rawSlice = normalized.substring(adjustedStart, end).trim()
        val prefix = if (adjustedStart > 0) "…" else ""
        val suffix = if (end < normalized.length) "…" else ""
        return "$prefix$rawSlice$suffix"
    }

    private fun countOccurrences(haystack: String, needle: String, maxCount: Int): Int {
        if (needle.isEmpty() || haystack.isEmpty()) return 0
        var count = 0
        var idx = 0
        while (count < maxCount) {
            val found = haystack.indexOf(needle, idx)
            if (found < 0) break
            count++
            idx = found + needle.length
        }
        return count
    }
}
