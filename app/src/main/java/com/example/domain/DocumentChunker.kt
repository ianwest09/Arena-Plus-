package com.example.domain

data class DocumentChunk(
    val documentId: String,
    val index: Int,
    val charStart: Int,
    val charEnd: Int,
    val text: String,
    val tokenEstimate: Int,
    val headingHint: String? = null,
    val chunkSize: Int = 800,
    val overlap: Int = 100
) {
    val key: String get() = "$documentId::$index::$chunkSize::$overlap"
}

data class ParsedChunkKey(
    val documentId: String,
    val index: Int,
    val chunkSize: Int = 800,
    val overlap: Int = 100
)

data class ScoredDocumentChunk(
    val chunk: DocumentChunk,
    val semanticScore: Float,
    val matchedTerms: List<String>
)

/**
 * Deterministic overlapping document chunker & semantic chunk ranker.
 * Splits PDF, TXT, Markdown, CSV, DOCX, and XLSX extracted text into grounded
 * prompt chunks for Gemini, OpenAI, and Anthropic context injection.
 */
object DocumentChunker {

    fun splitIntoChunks(
        documentId: String,
        rawText: String,
        chunkSize: Int = 800,
        overlap: Int = 100
    ): List<DocumentChunk> {
        val clean = rawText.replace("\r\n", "\n").trim()
        if (clean.isEmpty()) return emptyList()

        val safeSize = chunkSize.coerceIn(200, 4000)
        val safeOverlap = overlap.coerceIn(0, safeSize / 2)
        val chunks = mutableListOf<DocumentChunk>()

        var start = 0
        var chunkIdx = 0
        var lastHeading: String? = null

        while (start < clean.length && chunkIdx < 400) {
            val hardEnd = (start + safeSize).coerceAtMost(clean.length)
            val end = if (hardEnd < clean.length) {
                findCleanBoundary(clean, start, hardEnd)
            } else {
                hardEnd
            }
            val slice = clean.substring(start, end).trim()
            if (slice.isNotEmpty()) {
                val detectedHeading = detectHeading(slice) ?: lastHeading
                if (detectHeading(slice) != null) {
                    lastHeading = detectedHeading
                }
                chunks.add(
                    DocumentChunk(
                        documentId = documentId,
                        index = chunkIdx,
                        charStart = start,
                        charEnd = end,
                        text = slice,
                        tokenEstimate = (slice.length / 4).coerceAtLeast(1),
                        headingHint = detectedHeading,
                        chunkSize = safeSize,
                        overlap = safeOverlap
                    )
                )
                chunkIdx++
            }
            if (end >= clean.length) break
            val nextStart = (end - safeOverlap).coerceAtLeast(start + 1)
            start = nextStart
        }

        return chunks
    }

    fun rankChunksForQuery(
        query: String,
        chunks: List<DocumentChunk>,
        topK: Int = 3
    ): List<ScoredDocumentChunk> {
        if (chunks.isEmpty()) return emptyList()
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) {
            return chunks.take(topK).map { ScoredDocumentChunk(it, 0f, emptyList()) }
        }
        val corpus = chunks.map { "${it.headingHint.orEmpty()} ${it.text}" }
        val idf = SemanticVectorEngine.buildIdfMap(corpus)
        val qVec = SemanticVectorEngine.embed(cleanQuery, idf)
        val qStems = SemanticVectorEngine.extractStems(cleanQuery).toSet()

        return chunks.map { chunk ->
            val chunkText = "${chunk.headingHint.orEmpty()} ${chunk.text}"
            val cVec = SemanticVectorEngine.embed(chunkText, idf)
            val cos = SemanticVectorEngine.cosineSimilarity(qVec, cVec).coerceAtLeast(0f)
            val cStems = SemanticVectorEngine.extractStems(chunkText).toSet()
            val matched = qStems.intersect(cStems).toList().sorted()
            val lex = if (qStems.isEmpty()) 0f else matched.size.toFloat() / qStems.size.toFloat()
            val score = (cos * 0.65f + lex * 0.35f).coerceIn(0f, 1f)
            ScoredDocumentChunk(chunk, score, matched)
        }.sortedWith(
            compareByDescending<ScoredDocumentChunk> { it.semanticScore }
                .thenBy { it.chunk.index }
        ).take(topK)
    }

    fun parseChunkKeySpec(key: String): ParsedChunkKey? {
        val parts = key.split("::")
        return when (parts.size) {
            2 -> {
                val idx = parts[1].toIntOrNull() ?: return null
                ParsedChunkKey(parts[0], idx)
            }
            4 -> {
                val idx = parts[1].toIntOrNull() ?: return null
                val size = parts[2].toIntOrNull() ?: return null
                val ov = parts[3].toIntOrNull() ?: return null
                ParsedChunkKey(parts[0], idx, size, ov)
            }
            else -> null
        }
    }

    fun parseChunkKey(key: String): Pair<String, Int>? {
        val spec = parseChunkKeySpec(key) ?: return null
        return spec.documentId to spec.index
    }

    private fun findCleanBoundary(text: String, start: Int, hardEnd: Int): Int {
        val minBoundary = start + ((hardEnd - start) * 0.55f).toInt()
        val paraBreak = text.lastIndexOf("\n\n", hardEnd)
        if (paraBreak >= minBoundary) return paraBreak + 2
        val lineBreak = text.lastIndexOf('\n', hardEnd)
        if (lineBreak >= minBoundary) return lineBreak + 1
        val sentenceBreak = maxOf(
            text.lastIndexOf(". ", hardEnd),
            text.lastIndexOf("? ", hardEnd),
            text.lastIndexOf("! ", hardEnd)
        )
        if (sentenceBreak >= minBoundary) return sentenceBreak + 2
        val spaceBreak = text.lastIndexOf(' ', hardEnd)
        if (spaceBreak >= minBoundary) return spaceBreak + 1
        return hardEnd
    }

    private fun detectHeading(slice: String): String? {
        val lines = slice.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.toList()
        if (lines.isEmpty()) return null
        val markdownHeading = lines.firstOrNull { it.startsWith("#") }
        if (markdownHeading != null) {
            return markdownHeading.trimStart('#', ' ').take(48).ifBlank { null }
        }
        val firstLine = lines.first()
        return if (firstLine.length in 4..52 && firstLine == firstLine.uppercase() && firstLine.any { it.isLetter() }) {
            firstLine
        } else {
            null
        }
    }
}
