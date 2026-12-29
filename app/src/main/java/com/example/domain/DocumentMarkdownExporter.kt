package com.example.domain

import com.example.data.local.DocumentEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DocumentExportBundle(
    val fileName: String,
    val mimeType: String,
    val content: String,
    val sizeBytes: Int
)

object DocumentMarkdownExporter {

    fun formatMarkdown(doc: DocumentEntity, exportedAtMs: Long = System.currentTimeMillis()): String = buildString {
        appendLine("# ${doc.title}")
        appendLine()
        appendLine("> **Exported from Arena Studio Document Intelligence** on ${formatHumanTimestamp(exportedAtMs)}")
        appendLine()
        appendLine("- **File Type:** `${doc.fileExtension.uppercase()}`")
        appendLine("- **MIME Type:** `${doc.mimeType}`")
        appendLine("- **File Size:** ${formatBytes(doc.sizeBytes)}")
        if (doc.detectedDatesCsv.isNotBlank()) {
            appendLine("- **Detected Dates:** ${doc.detectedDatesCsv}")
        }
        appendLine("- **Extraction Note:** ${doc.extractionNote}")
        appendLine()

        if (doc.summary.isNotBlank()) {
            appendLine("## Summary")
            appendLine()
            appendLine(doc.summary)
            appendLine()
        }

        if (doc.extractedTablesText.isNotBlank()) {
            appendLine("## Extracted Tables & Structured Data")
            appendLine()
            appendLine("```csv")
            appendLine(doc.extractedTablesText.trim())
            appendLine("```")
            appendLine()
        }

        appendLine("## Extracted Text Content")
        appendLine()
        val text = doc.extractedText.ifBlank { doc.summary }
        if (text.isNotBlank()) {
            appendLine(text.trimEnd())
        } else {
            appendLine("_No plain text extracted for this document._")
        }
        appendLine()
    }.trimEnd() + "\n"

    fun suggestFileName(title: String, timestampMs: Long = System.currentTimeMillis()): String {
        val slug = title
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(36)
            .ifBlank { "note" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date(timestampMs))
        return "arena_doc_${slug}_${stamp}.md"
    }

    fun buildBundle(doc: DocumentEntity, exportedAtMs: Long = System.currentTimeMillis()): DocumentExportBundle {
        val content = formatMarkdown(doc, exportedAtMs)
        return DocumentExportBundle(
            fileName = suggestFileName(doc.title, exportedAtMs),
            mimeType = "text/markdown",
            content = content,
            sizeBytes = content.toByteArray(Charsets.UTF_8).size
        )
    }

    private fun formatHumanTimestamp(ts: Long): String {
        if (ts <= 0L) return "Unknown"
        return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(ts))
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        return String.format(Locale.US, "%.1f MB", mb)
    }
}
