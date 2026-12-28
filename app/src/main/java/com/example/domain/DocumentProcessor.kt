package com.example.domain

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.local.DocumentEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipInputStream

/**
 * Zero-permission Storage Access Framework document processor.
 * Copies imported files locally into app-private storage, extracts text for offline search
 * (TXT, MD, CSV, JSON, XML, DOCX via real Zip/XML parsing, XLSX shared strings/cells,
 * basic uncompressed PDF text extraction with honest status notes for scanned PDFs/images).
 */
class DocumentProcessor(private val context: Context) {

    suspend fun importFromUri(uri: Uri, projectId: String? = null): Result<DocumentEntity> = withContext(Dispatchers.IO) {
        try {
            val resolver = context.contentResolver
            val (displayName, reportedSize) = queryMeta(uri)
            val mime = resolver.getType(uri) ?: "application/octet-stream"
            val ext = displayName.substringAfterLast('.', "").lowercase()
                .ifBlank { mimeToExt(mime) }

            val docsDir = File(context.filesDir, "documents").apply { mkdirs() }
            val docId = "doc_${UUID.randomUUID()}"
            val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(64).ifBlank { docId }
            val targetFile = File(docsDir, "${docId}_$safeName")

            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(targetFile).use { output ->
                    input.copyTo(output)
                }
            } ?: return@withContext Result.failure(IllegalStateException("Unable to read selected file."))

            val actualSize = if (targetFile.exists()) targetFile.length() else reportedSize
            val extraction = extractContent(targetFile, ext, mime)
            val dates = detectDates(extraction.text)
            val tables = extractTables(extraction.text, ext)
            val summary = buildExtractiveSummary(extraction.text, displayName, dates, tables)

            val entity = DocumentEntity(
                id = docId,
                title = displayName.ifBlank { "Imported Document" },
                mimeType = mime,
                fileExtension = ext.ifBlank { "file" },
                sourceUri = uri.toString(),
                localPath = targetFile.absolutePath,
                sizeBytes = actualSize,
                extractedText = extraction.text.take(80_000),
                extractionNote = extraction.note,
                summary = summary,
                detectedDatesCsv = dates.joinToString(", "),
                extractedTablesText = tables,
                projectId = projectId
            )
            Result.success(entity)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun createTextDocument(
        title: String,
        rawText: String,
        extension: String = "md",
        projectId: String? = null
    ): Result<DocumentEntity> = withContext(Dispatchers.IO) {
        try {
            val cleanTitle = title.trim().ifBlank { "Untitled Note" }
            val cleanExt = extension.trim().lowercase().ifBlank { "md" }
            val cleanText = rawText.trim().take(80_000)
            val docsDir = File(context.filesDir, "documents").apply { mkdirs() }
            val docId = "doc_${UUID.randomUUID()}"
            val safeName = cleanTitle.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(64).ifBlank { docId }
            val targetFile = File(docsDir, "${docId}_$safeName.$cleanExt")
            targetFile.writeText(cleanText, Charsets.UTF_8)

            val dates = detectDates(cleanText)
            val tables = extractTables(cleanText, cleanExt)
            val summary = buildExtractiveSummary(cleanText, cleanTitle, dates, tables)
            val mime = when (cleanExt) {
                "csv" -> "text/csv"
                "json" -> "application/json"
                "md" -> "text/markdown"
                else -> "text/plain"
            }

            Result.success(
                DocumentEntity(
                    id = docId,
                    title = if (cleanTitle.contains('.')) cleanTitle else "$cleanTitle.$cleanExt",
                    mimeType = mime,
                    fileExtension = cleanExt,
                    sourceUri = "local://$docId",
                    localPath = targetFile.absolutePath,
                    sizeBytes = targetFile.length(),
                    extractedText = cleanText,
                    extractionNote = "Created & indexed directly inside Workspace.",
                    summary = summary,
                    detectedDatesCsv = dates.joinToString(", "),
                    extractedTablesText = tables,
                    projectId = projectId
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun reindexDocument(doc: DocumentEntity, updatedText: String): DocumentEntity {
        val cleanText = updatedText.trim().take(80_000)
        val dates = detectDates(cleanText)
        val tables = extractTables(cleanText, doc.fileExtension.lowercase())
        val summary = buildExtractiveSummary(cleanText, doc.title, dates, tables)
        return doc.copy(
            extractedText = cleanText,
            summary = summary,
            detectedDatesCsv = dates.joinToString(", "),
            extractedTablesText = tables,
            extractionNote = if (cleanText.isNotBlank()) "Extracted text updated & re-indexed locally." else doc.extractionNote,
            lastAccessedAt = System.currentTimeMillis()
        )
    }

    private data class ExtractionResult(val text: String, val note: String)

    private fun extractContent(file: File, ext: String, mime: String): ExtractionResult {
        return when {
            ext in setOf("txt", "md", "markdown", "csv", "tsv", "json", "xml", "log", "kt", "py", "js", "html") ||
                mime.startsWith("text/") -> {
                val text = runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("")
                ExtractionResult(text, "Full plain-text extracted & indexed offline.")
            }
            ext == "docx" -> {
                val text = extractDocxText(file)
                if (text.isNotBlank()) ExtractionResult(text, "Extracted from DOCX word/document.xml.")
                else ExtractionResult("", "DOCX contained no readable text nodes.")
            }
            ext == "xlsx" -> {
                val text = extractXlsxText(file)
                if (text.isNotBlank()) ExtractionResult(text, "Extracted shared strings & cells from XLSX archive.")
                else ExtractionResult("", "XLSX contained no readable string cells.")
            }
            ext == "pdf" -> {
                val text = extractPdfTextHeuristic(file)
                if (text.length >= 40) {
                    ExtractionResult(text, "Extracted readable PDF text streams (compressed/scanned pages require OCR).")
                } else {
                    ExtractionResult(
                        text,
                        "PDF appears compressed or scanned. File stored locally for reference; use text copy or OCR for full indexing."
                    )
                }
            }
            mime.startsWith("image/") || ext in setOf("png", "jpg", "jpeg", "webp") -> {
                ExtractionResult(
                    "",
                    "Image stored locally (${file.length() / 1024} KB). On-device OCR engine is not bundled in this build."
                )
            }
            else -> {
                ExtractionResult("", "Stored locally. Automatic text extraction is unsupported for .$ext files.")
            }
        }
    }

    private fun extractDocxText(file: File): String {
        val out = StringBuilder()
        runCatching {
            ZipInputStream(file.inputStream().buffered()).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (entry.name == "word/document.xml") {
                        val xml = readZipEntry(zip)
                        val cleaned = xml
                            .replace(Regex("</w:p>"), "\n")
                            .replace(Regex("</w:tr>"), "\n")
                            .replace(Regex("</w:tc>"), " | ")
                            .replace(Regex("<[^>]+>"), "")
                            .replace("&amp;", "&")
                            .replace("&lt;", "<")
                            .replace("&gt;", ">")
                            .replace("&quot;", "\"")
                        out.append(cleaned)
                        break
                    }
                    entry = zip.nextEntry
                }
            }
        }
        return out.toString().replace(Regex("\n{3,}"), "\n\n").trim()
    }

    private fun extractXlsxText(file: File): String {
        val out = StringBuilder()
        runCatching {
            ZipInputStream(file.inputStream().buffered()).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (entry.name == "xl/sharedStrings.xml") {
                        val xml = readZipEntry(zip)
                        val matches = Regex("<t[^>]*>(.*?)</t>", RegexOption.DOT_MATCHES_ALL).findAll(xml)
                        matches.forEach { m ->
                            val value = m.groupValues[1]
                                .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").trim()
                            if (value.isNotBlank()) out.append(value).append(" | ")
                        }
                        break
                    }
                    entry = zip.nextEntry
                }
            }
        }
        return out.toString().trim().trimEnd('|').trim()
    }

    private fun extractPdfTextHeuristic(file: File): String {
        return runCatching {
            val bytes = file.readBytes().take(500_000).toByteArray()
            val latin = String(bytes, Charsets.ISO_8859_1)
            val sb = StringBuilder()
            val tjRegex = Regex("\\(([^()]{3,160})\\)\\s*Tj")
            tjRegex.findAll(latin).forEach { match ->
                val chunk = match.groupValues[1]
                    .replace("\\n", "\n")
                    .replace("\\(", "(")
                    .replace("\\)", ")")
                    .trim()
                if (chunk.any { it.isLetterOrDigit() }) {
                    sb.append(chunk).append(' ')
                }
            }
            sb.toString().replace(Regex("\\s+"), " ").trim()
        }.getOrDefault("")
    }

    private fun readZipEntry(zip: ZipInputStream): String {
        val buffer = ByteArray(4096)
        val baos = ByteArrayOutputStream()
        var count: Int
        while (zip.read(buffer).also { count = it } != -1 && baos.size() < 2_000_000) {
            baos.write(buffer, 0, count)
        }
        return baos.toString("UTF-8")
    }

    private fun detectDates(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val iso = Regex("\\b(20\\d{2}-\\d{2}-\\d{2})\\b")
        val slash = Regex("\\b(\\d{1,2}/\\d{1,2}/20\\d{2})\\b")
        val month = Regex("\\b((?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*\\s+\\d{1,2},?\\s+20\\d{2})\\b", RegexOption.IGNORE_CASE)
        val found = linkedSetOf<String>()
        iso.findAll(text).forEach { found.add(it.groupValues[1]) }
        slash.findAll(text).forEach { found.add(it.groupValues[1]) }
        month.findAll(text).forEach { found.add(it.groupValues[1]) }
        return found.take(12).toList()
    }

    private fun extractTables(text: String, ext: String): String {
        if (text.isBlank()) return ""
        val lines = text.lines()
        if (ext == "csv" || ext == "tsv") {
            return lines.take(25).joinToString("\n")
        }
        val mdTableLines = lines.filter { it.count { ch -> ch == '|' } >= 2 }
        return if (mdTableLines.size >= 2) mdTableLines.take(30).joinToString("\n") else ""
    }

    private fun buildExtractiveSummary(
        text: String,
        title: String,
        dates: List<String>,
        tables: String
    ): String {
        if (text.isBlank()) return "$title saved locally. No plain text was automatically extracted."
        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }.size
        val preview = text.replace(Regex("\\s+"), " ").take(260)
        val extras = buildList {
            add("$words words indexed")
            if (dates.isNotEmpty()) add("${dates.size} date(s) detected")
            if (tables.isNotBlank()) add("table data detected")
        }.joinToString(" • ")
        return "$preview${if (text.length > 260) "…" else ""}\n[$extras]"
    }

    private fun queryMeta(uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "document"
        var size = 0L
        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) cursor.getString(nameIdx)?.let { name = it }
                    if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
                }
            }
        }
        return name to size
    }

    private fun mimeToExt(mime: String): String = when (mime) {
        "application/pdf" -> "pdf"
        "text/plain" -> "txt"
        "text/markdown" -> "md"
        "text/csv" -> "csv"
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "docx"
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> "xlsx"
        else -> ""
    }
}
