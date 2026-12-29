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
                extractedText = extraction.text.take(MAX_EXTRACTED_CHARS),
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
            val cleanText = rawText.trim().take(MAX_EXTRACTED_CHARS)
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
                    extractionNote = "Created & indexed offline via SQLite FTS4.",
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
        val cleanText = updatedText.trim().take(MAX_EXTRACTED_CHARS)
        val dates = detectDates(cleanText)
        val tables = extractTables(cleanText, doc.fileExtension.lowercase())
        val summary = buildExtractiveSummary(cleanText, doc.title, dates, tables)
        return doc.copy(
            extractedText = cleanText,
            summary = summary,
            detectedDatesCsv = dates.joinToString(", "),
            extractedTablesText = tables,
            extractionNote = if (cleanText.isNotBlank()) "Extracted text updated & re-indexed offline (FTS4)." else doc.extractionNote,
            lastAccessedAt = System.currentTimeMillis()
        )
    }

    private data class ExtractionResult(val text: String, val note: String)

    private fun extractContent(file: File, ext: String, mime: String): ExtractionResult {
        return when {
            ext in setOf("txt", "md", "markdown", "csv", "tsv", "json", "xml", "log", "kt", "py", "js", "html") ||
                mime.startsWith("text/") -> {
                val text = readTextWithFallback(file)
                val label = when (ext) {
                    "md", "markdown" -> "Markdown"
                    "txt" -> "TXT"
                    else -> ext.uppercase().ifBlank { "Text" }
                }
                ExtractionResult(text, "Full $label extracted & indexed offline (FTS4).")
            }
            ext == "docx" -> {
                val text = extractDocxText(file)
                if (text.isNotBlank()) ExtractionResult(text, "Extracted from DOCX word/document.xml & indexed offline.")
                else ExtractionResult("", "DOCX contained no readable text nodes.")
            }
            ext == "xlsx" -> {
                val text = extractXlsxText(file)
                if (text.isNotBlank()) ExtractionResult(text, "Extracted shared strings & cells from XLSX archive & indexed offline.")
                else ExtractionResult("", "XLSX contained no readable string cells.")
            }
            ext == "pdf" -> {
                val bytes = runCatching { readBytesCapped(file, MAX_PDF_BYTES) }.getOrDefault(ByteArray(0))
                val pdfResult = extractPdfTextFromBytesDetailed(bytes)
                if (pdfResult.text.length >= 20) {
                    val pageNote = if (pdfResult.estimatedPages > 0) "${pdfResult.estimatedPages} page(s), " else ""
                    val streamDetail = if (pdfResult.decompressedStreams > 0) {
                        "Extracted PDF offline ($pageNote${pdfResult.decompressedStreams} stream(s)) — FTS4 & embeddings ready."
                    } else {
                        "Extracted readable PDF text offline ($pageNote plain streams) — FTS4 & embeddings ready."
                    }
                    ExtractionResult(pdfResult.text, streamDetail)
                } else {
                    ExtractionResult(
                        pdfResult.text,
                        "PDF appears scanned or uses unsupported font encoding. File stored locally; use Edit / Paste OCR for full offline search & embeddings."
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

    private fun readTextWithFallback(file: File): String {
        return runCatching {
            val bytes = readBytesCapped(file, MAX_TEXT_FILE_BYTES)
            decodeTextBytes(bytes)
        }.getOrDefault("")
    }

    internal fun decodeTextBytes(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        return when {
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() ->
                String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            else -> {
                val utf8 = String(bytes, Charsets.UTF_8)
                val replacementCount = utf8.count { it == '\uFFFD' }
                if (replacementCount > 0 && replacementCount * 20 > utf8.length) {
                    String(bytes, Charsets.ISO_8859_1)
                } else {
                    utf8
                }
            }
        }
    }

    private fun readBytesCapped(file: File, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        file.inputStream().buffered().use { input ->
            val buf = ByteArray(8192)
            var remaining = maxBytes
            while (remaining > 0) {
                val read = input.read(buf, 0, minOf(buf.size, remaining))
                if (read <= 0) break
                out.write(buf, 0, read)
                remaining -= read
            }
        }
        return out.toByteArray()
    }

    internal data class PdfExtractionResult(
        val text: String,
        val decompressedStreams: Int,
        val estimatedPages: Int = 0
    )

    internal fun extractPdfTextFromBytes(bytes: ByteArray): String =
        extractPdfTextFromBytesDetailed(bytes).text

    internal fun extractPdfTextFromBytesDetailed(bytes: ByteArray): PdfExtractionResult {
        if (bytes.isEmpty()) return PdfExtractionResult("", 0, 0)
        val collector = StringBuilder()
        var decompressedCount = 0

        val streamMarker = "stream".toByteArray(Charsets.ISO_8859_1)
        val endStreamMarker = "endstream".toByteArray(Charsets.ISO_8859_1)
        val flateHint = "/FlateDecode"
        var searchPos = 0

        while (searchPos < bytes.size && collector.length < MAX_EXTRACTED_CHARS) {
            val streamIdx = indexOfBytes(bytes, streamMarker, searchPos)
            if (streamIdx < 0) break

            // Avoid matching "endstream" or words ending in "stream"
            val prevByte = if (streamIdx > 0) bytes[streamIdx - 1].toInt().toChar() else '\n'
            val nextIdx = streamIdx + streamMarker.size
            if (prevByte.isLetterOrDigit() || nextIdx >= bytes.size) {
                searchPos = nextIdx
                continue
            }

            // Stream data begins right after EOL (\r\n, \n, or \r)
            val dataStart = when {
                bytes[nextIdx] == '\r'.code.toByte() && nextIdx + 1 < bytes.size && bytes[nextIdx + 1] == '\n'.code.toByte() -> nextIdx + 2
                bytes[nextIdx] == '\n'.code.toByte() || bytes[nextIdx] == '\r'.code.toByte() -> nextIdx + 1
                else -> {
                    searchPos = nextIdx
                    continue
                }
            }

            val endIdx = indexOfBytes(bytes, endStreamMarker, dataStart)
            if (endIdx < 0) break

            var dataEnd = endIdx
            while (dataEnd > dataStart && (bytes[dataEnd - 1] == '\n'.code.toByte() || bytes[dataEnd - 1] == '\r'.code.toByte())) {
                dataEnd--
            }

            val headerStart = (streamIdx - 512).coerceAtLeast(0)
            val header = String(bytes, headerStart, streamIdx - headerStart, Charsets.ISO_8859_1)
            val isFlate = header.contains(flateHint, ignoreCase = true)

            if (dataEnd > dataStart) {
                val contentText: String = if (isFlate) {
                    val inflated = tryInflate(bytes, dataStart, dataEnd - dataStart)
                    if (inflated != null) {
                        decompressedCount++
                        String(inflated, Charsets.ISO_8859_1)
                    } else ""
                } else {
                    String(bytes, dataStart, dataEnd - dataStart, Charsets.ISO_8859_1)
                }

                if (contentText.isNotEmpty() &&
                    (contentText.contains("Tj") || contentText.contains("TJ") || contentText.contains("BT"))
                ) {
                    extractPdfOperators(contentText, collector)
                }
            }

            searchPos = endIdx + endStreamMarker.size
        }

        // Fallback scan for PDFs with inline text operators outside stream markers
        val wholeLatin = String(bytes, Charsets.ISO_8859_1)
        if (collector.length < 20) {
            extractPdfOperators(wholeLatin, collector)
        }

        val estimatedPages = Regex("/Type\\s*/Page\\b(?!s)").findAll(wholeLatin).count()

        val normalized = collector.toString()
            .replace(Regex("[ \\t\\x0B\\f\\r]+"), " ")
            .replace(Regex(" ?\\n ?"), "\n")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
            .take(MAX_EXTRACTED_CHARS)

        return PdfExtractionResult(normalized, decompressedCount, estimatedPages)
    }

    private fun tryInflate(source: ByteArray, offset: Int, length: Int): ByteArray? {
        return inflateWithNoWrap(source, offset, length, nowrap = false)
            ?: inflateWithNoWrap(source, offset, length, nowrap = true)
    }

    private fun inflateWithNoWrap(source: ByteArray, offset: Int, length: Int, nowrap: Boolean): ByteArray? {
        val inflater = java.util.zip.Inflater(nowrap)
        return try {
            inflater.setInput(source, offset, length)
            val buffer = ByteArray(4096)
            val output = ByteArrayOutputStream()
            while (!inflater.finished() && output.size() < MAX_PDF_STREAM_BYTES) {
                val count = inflater.inflate(buffer)
                if (count == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                } else {
                    output.write(buffer, 0, count)
                }
            }
            if (output.size() > 0) output.toByteArray() else null
        } catch (_: Exception) {
            null
        } finally {
            inflater.end()
        }
    }

    private fun extractPdfOperators(content: String, out: StringBuilder) {
        val len = content.length
        var i = 0
        while (i < len && out.length < MAX_EXTRACTED_CHARS) {
            when (content[i]) {
                '(' -> {
                    val (decoded, nextIdx) = readPdfLiteralString(content, i)
                    val lookAhead = content.substring(nextIdx, minOf(len, nextIdx + 12)).trimStart()
                    if (lookAhead.startsWith("Tj") || lookAhead.startsWith("'") || lookAhead.startsWith("\"")) {
                        appendPrintableChunk(decoded, out)
                        if (lookAhead.startsWith("'") || lookAhead.startsWith("\"")) out.append('\n')
                    }
                    i = nextIdx
                }
                '<' -> {
                    if (i + 1 < len && content[i + 1] != '<') {
                        val closeIdx = content.indexOf('>', i + 1)
                        if (closeIdx > i + 1 && closeIdx - i < 2048) {
                            val lookAhead = content.substring(closeIdx + 1, minOf(len, closeIdx + 12)).trimStart()
                            if (lookAhead.startsWith("Tj")) {
                                val decoded = decodePdfHexString(content.substring(i + 1, closeIdx))
                                appendPrintableChunk(decoded, out)
                            }
                            i = closeIdx + 1
                            continue
                        }
                    }
                    i++
                }
                '[' -> {
                    val closeBracket = findMatchingBracket(content, i)
                    if (closeBracket > i + 1) {
                        val lookAhead = content.substring(closeBracket + 1, minOf(len, closeBracket + 10)).trimStart()
                        if (lookAhead.startsWith("TJ")) {
                            parseTjArray(content.substring(i + 1, closeBracket), out)
                            out.append(' ')
                            i = closeBracket + 1
                            continue
                        }
                    }
                    i++
                }
                'T' -> {
                    if (i + 1 < len && (content[i + 1] == '*' || content[i + 1] == 'd' || content[i + 1] == 'D')) {
                        if (out.isNotEmpty() && out.last() != '\n') out.append('\n')
                        i += 2
                    } else {
                        i++
                    }
                }
                else -> i++
            }
        }
    }

    private fun parseTjArray(arrayBody: String, out: StringBuilder) {
        var i = 0
        val len = arrayBody.length
        val lineBuf = StringBuilder()
        while (i < len) {
            val ch = arrayBody[i]
            when {
                ch == '(' -> {
                    val (decoded, nextIdx) = readPdfLiteralString(arrayBody, i)
                    lineBuf.append(decoded)
                    i = nextIdx
                }
                ch == '<' -> {
                    val closeIdx = arrayBody.indexOf('>', i + 1)
                    if (closeIdx > i + 1) {
                        lineBuf.append(decodePdfHexString(arrayBody.substring(i + 1, closeIdx)))
                        i = closeIdx + 1
                    } else {
                        i++
                    }
                }
                ch == '-' || ch.isDigit() -> {
                    val start = i
                    i++
                    while (i < len && (arrayBody[i].isDigit() || arrayBody[i] == '.')) i++
                    val num = arrayBody.substring(start, i).toDoubleOrNull() ?: 0.0
                    // Large negative kerning adjustment typically represents a word space in PDF TJ arrays
                    if (num <= -120.0 && lineBuf.isNotEmpty() && lineBuf.last() != ' ') {
                        lineBuf.append(' ')
                    }
                }
                else -> i++
            }
        }
        appendPrintableChunk(lineBuf.toString(), out)
    }

    private fun readPdfLiteralString(source: String, startIndex: Int): Pair<String, Int> {
        val sb = StringBuilder()
        var i = startIndex + 1
        var depth = 1
        val len = source.length
        while (i < len && depth > 0) {
            val ch = source[i]
            if (ch == '\\' && i + 1 < len) {
                val next = source[i + 1]
                when (next) {
                    'n' -> { sb.append('\n'); i += 2 }
                    'r' -> { sb.append('\n'); i += 2 }
                    't' -> { sb.append('\t'); i += 2 }
                    'b' -> { sb.append(' '); i += 2 }
                    'f' -> { sb.append('\n'); i += 2 }
                    '(', ')', '\\' -> { sb.append(next); i += 2 }
                    '\r' -> {
                        i += if (i + 2 < len && source[i + 2] == '\n') 3 else 2
                    }
                    '\n' -> { i += 2 }
                    in '0'..'7' -> {
                        var octEnd = i + 2
                        while (octEnd < len && octEnd < i + 4 && source[octEnd] in '0'..'7') octEnd++
                        val code = source.substring(i + 1, octEnd).toIntOrNull(8)
                        if (code != null && code in 32..126) sb.append(code.toChar())
                        else if (code == 10 || code == 13) sb.append('\n')
                        i = octEnd
                    }
                    else -> { sb.append(next); i += 2 }
                }
            } else if (ch == '(') {
                depth++
                sb.append(ch)
                i++
            } else if (ch == ')') {
                depth--
                if (depth > 0) sb.append(ch)
                i++
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString() to i
    }

    private fun decodePdfHexString(hexRaw: String): String {
        val hex = hexRaw.filter { it.isLetterOrDigit() }
        if (hex.isEmpty()) return ""
        val padded = if (hex.length % 2 == 1) "${hex}0" else hex
        val bytes = ByteArray(padded.length / 2)
        for (i in bytes.indices) {
            bytes[i] = padded.substring(i * 2, i * 2 + 2).toIntOrNull(16)?.toByte() ?: return ""
        }
        // Handle UTF-16BE BOM
        return if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        } else {
            String(bytes, Charsets.ISO_8859_1)
        }
    }

    private fun findMatchingBracket(source: String, startIndex: Int): Int {
        var i = startIndex + 1
        var inString = false
        val len = source.length
        while (i < len && i - startIndex < 32_768) {
            val ch = source[i]
            if (inString) {
                if (ch == '\\') {
                    i += 2
                    continue
                } else if (ch == ')') {
                    inString = false
                }
            } else {
                if (ch == '(') inString = true
                else if (ch == ']') return i
            }
            i++
        }
        return -1
    }

    private fun appendPrintableChunk(raw: String, out: StringBuilder) {
        val cleaned = raw.filter { it == '\n' || it == '\t' || it.code in 32..126 || it.code in 160..65533 }.trim()
        if (cleaned.isNotEmpty() && cleaned.any { it.isLetterOrDigit() }) {
            if (out.isNotEmpty() && out.last() != '\n' && out.last() != ' ') out.append(' ')
            out.append(cleaned)
        }
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray, start: Int): Int {
        if (needle.isEmpty() || start < 0 || haystack.size < needle.size) return -1
        val limit = haystack.size - needle.size
        var i = start
        while (i <= limit) {
            if (haystack[i] == needle[0]) {
                var matched = true
                for (j in 1 until needle.size) {
                    if (haystack[i + j] != needle[j]) {
                        matched = false
                        break
                    }
                }
                if (matched) return i
            }
            i++
        }
        return -1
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

    companion object {
        const val MAX_EXTRACTED_CHARS = 250_000
        private const val MAX_TEXT_FILE_BYTES = 2_000_000
        private const val MAX_PDF_BYTES = 4_000_000
        private const val MAX_PDF_STREAM_BYTES = 512_000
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
