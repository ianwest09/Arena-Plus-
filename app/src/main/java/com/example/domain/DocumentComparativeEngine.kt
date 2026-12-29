package com.example.domain

import com.example.data.local.DocumentEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.sqrt

data class DocumentCitation(
    val docId: String,
    val docTitle: String,
    val chunkIndex: Int,
    val excerpt: String
)

data class DocumentTopicAlignment(
    val topic: String,
    val sharedTerms: List<String>,
    val citations: List<DocumentCitation>
)

data class DocumentComparisonMatrix(
    val docId: String,
    val title: String,
    val extension: String,
    val wordCount: Int,
    val detectedDates: List<String>,
    val keyPhrases: List<String>
)

data class DocumentComparisonReport(
    val id: String = "rep_${UUID.randomUUID()}",
    val title: String,
    val generatedAtMs: Long = System.currentTimeMillis(),
    val documents: List<DocumentEntity>,
    val matrix: List<DocumentComparisonMatrix>,
    val commonThemes: List<DocumentTopicAlignment>,
    val uniquePerspectives: Map<String, List<String>>,
    val comparativeSummary: String,
    val fullMarkdown: String
)

object DocumentComparativeEngine {

    private val STOPWORDS = setOf(
        "the", "and", "a", "an", "of", "to", "in", "is", "for", "that", "on", "with",
        "by", "this", "be", "are", "from", "as", "at", "or", "which", "it", "not",
        "was", "were", "but", "has", "have", "had", "will", "would", "can", "could",
        "all", "any", "been", "into", "more", "also", "their", "its", "about", "other"
    )

    fun compare(docs: List<DocumentEntity>): DocumentComparisonReport {
        if (docs.isEmpty()) {
            return DocumentComparisonReport(
                title = "Empty Comparison",
                documents = emptyList(),
                matrix = emptyList(),
                commonThemes = emptyList(),
                uniquePerspectives = emptyMap(),
                comparativeSummary = "No documents selected for comparative analysis.",
                fullMarkdown = "# Comparative Analysis\n\nNo documents selected."
            )
        }

        val docChunks = docs.associate { doc ->
            doc.id to DocumentChunker.splitIntoChunks(doc.id, doc.extractedText.ifBlank { doc.summary }, chunkSize = 600, overlap = 80)
        }

        val docTokens = docs.associate { doc ->
            doc.id to extractTerms(doc.extractedText.ifBlank { doc.summary })
        }

        val matrix = docs.map { doc ->
            val text = doc.extractedText.ifBlank { doc.summary }
            val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }
            val dates = if (doc.detectedDatesCsv.isNotBlank()) {
                doc.detectedDatesCsv.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            } else {
                emptyList()
            }
            val keyPhrases = docTokens[doc.id]?.take(8)?.map { it.first } ?: emptyList()

            DocumentComparisonMatrix(
                docId = doc.id,
                title = doc.title,
                extension = doc.fileExtension.uppercase(),
                wordCount = words.size,
                detectedDates = dates,
                keyPhrases = keyPhrases
            )
        }

        // Compute common themes: terms appearing in 2+ documents
        val termDocCounts = mutableMapOf<String, MutableSet<String>>()
        docTokens.forEach { (docId, termFrequencies) ->
            termFrequencies.forEach { (term, _) ->
                termDocCounts.getOrPut(term) { mutableSetOf() }.add(docId)
            }
        }

        val sharedTerms = termDocCounts
            .filter { it.value.size >= 2 }
            .keys
            .toList()
            .take(12)

        val commonThemes = sharedTerms.map { term ->
            val citations = mutableListOf<DocumentCitation>()
            docs.forEach { doc ->
                val chunks = docChunks[doc.id] ?: emptyList()
                val matchingChunk = chunks.firstOrNull { it.text.contains(term, ignoreCase = true) }
                if (matchingChunk != null) {
                    val excerpt = extractSnippetAround(matchingChunk.text, term, radius = 90)
                    citations.add(
                        DocumentCitation(
                            docId = doc.id,
                            docTitle = doc.title,
                            chunkIndex = matchingChunk.index,
                            excerpt = excerpt
                        )
                    )
                }
            }
            DocumentTopicAlignment(
                topic = term.replaceFirstChar { it.uppercase() },
                sharedTerms = listOf(term),
                citations = citations
            )
        }.filter { it.citations.size >= 2 }

        // Compute unique perspectives: high-frequency terms unique to each doc
        val uniquePerspectives = docs.associate { doc ->
            val terms = docTokens[doc.id] ?: emptyList()
            val unique = terms.filter { (term, _) ->
                val docSet = termDocCounts[term]
                docSet == null || docSet.size == 1
            }.take(5).map { it.first }
            doc.id to unique
        }

        val summary = buildString {
            append("Comparative cross-source analysis across ${docs.size} document(s): ")
            append(docs.joinToString(", ") { "\"${it.title}\"" })
            append(". ")
            if (commonThemes.isNotEmpty()) {
                append("Primary shared conceptual anchors include: ")
                append(commonThemes.take(5).joinToString(", ") { it.topic.lowercase() })
                append(". ")
            }
            val totalWords = matrix.sumOf { it.wordCount }
            append("Aggregated corpus size is $totalWords words with ${commonThemes.size} cross-document citation intersections.")
        }

        val markdown = formatMarkdownReport(docs, matrix, commonThemes, uniquePerspectives, summary)

        return DocumentComparisonReport(
            title = if (docs.size <= 2) "Comparison: ${docs.joinToString(" vs ") { it.title.take(24) }}" else "Comparative Synthesis (${docs.size} Sources)",
            documents = docs,
            matrix = matrix,
            commonThemes = commonThemes,
            uniquePerspectives = uniquePerspectives,
            comparativeSummary = summary,
            fullMarkdown = markdown
        )
    }

    private fun extractTerms(text: String): List<Pair<String, Int>> {
        val freq = mutableMapOf<String, Int>()
        text.lowercase(Locale.US)
            .split(Regex("[^a-z0-9_-]+"))
            .filter { it.length >= 3 && it !in STOPWORDS }
            .forEach { word ->
                freq[word] = (freq[word] ?: 0) + 1
            }
        return freq.entries
            .sortedByDescending { it.value }
            .map { it.key to it.value }
    }

    private fun extractSnippetAround(text: String, term: String, radius: Int = 90): String {
        val idx = text.indexOf(term, ignoreCase = true)
        if (idx == -1) return text.take(radius * 2).trim()
        val start = (idx - radius).coerceAtLeast(0)
        val end = (idx + term.length + radius).coerceAtMost(text.length)
        val prefix = if (start > 0) "…" else ""
        val suffix = if (end < text.length) "…" else ""
        return prefix + text.substring(start, end).replace('\n', ' ').trim() + suffix
    }

    fun formatMarkdownReport(
        docs: List<DocumentEntity>,
        matrix: List<DocumentComparisonMatrix>,
        commonThemes: List<DocumentTopicAlignment>,
        uniquePerspectives: Map<String, List<String>>,
        summary: String
    ): String = buildString {
        appendLine("# Multi-Document Comparative Analysis & Synthesis")
        appendLine()
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        appendLine("> **Generated by Arena Studio Intelligence** on $stamp")
        appendLine()
        appendLine("## Executive Summary")
        appendLine()
        appendLine(summary)
        appendLine()
        appendLine("## Document Comparison Matrix")
        appendLine()
        appendLine("| Source | Format | Word Count | Key Topics | Chronology / Dates |")
        appendLine("|---|---|---|---|---|")
        matrix.forEach { row ->
            val dates = if (row.detectedDates.isEmpty()) "None detected" else row.detectedDates.take(3).joinToString(", ")
            val topics = row.keyPhrases.take(4).joinToString(", ")
            appendLine("| **${row.title}** | `${row.extension}` | ${row.wordCount} | $topics | $dates |")
        }
        appendLine()

        if (commonThemes.isNotEmpty()) {
            appendLine("## Cross-Source Alignment & Shared Themes")
            appendLine()
            commonThemes.forEach { theme ->
                appendLine("### Topic: ${theme.topic}")
                appendLine()
                theme.citations.forEach { cit ->
                    appendLine("- **${cit.docTitle}** (chunk #${cit.chunkIndex}):")
                    appendLine("  > \"${cit.excerpt}\"")
                }
                appendLine()
            }
        }

        appendLine("## Unique Perspectives by Source")
        appendLine()
        docs.forEach { doc ->
            val uniqueTerms = uniquePerspectives[doc.id] ?: emptyList()
            appendLine("### ${doc.title}")
            if (uniqueTerms.isNotEmpty()) {
                appendLine("- **Distinctive terminology / focal points:** ${uniqueTerms.joinToString(", ") { "`$it`" }}")
            }
            if (doc.summary.isNotBlank()) {
                appendLine("- **Document Essence:** ${doc.summary}")
            }
            appendLine()
        }
    }
}
