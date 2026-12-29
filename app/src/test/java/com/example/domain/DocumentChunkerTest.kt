package com.example.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentChunkerTest {

    @Test
    fun splitIntoChunks_respectsSizeOverlapAndHeadingHints() {
        val sample = buildString {
            appendLine("# Executive Summary")
            appendLine("Arena Studio coordinates Gemini, OpenAI, and Anthropic models securely on Android. ".repeat(10))
            appendLine()
            appendLine("# Costing Breakdown")
            appendLine("Fabric cost is 4.50 USD per unit and ocean freight adds 0.80 USD per unit. ".repeat(10))
            appendLine()
            appendLine("# Launch Timeline")
            appendLine("Beta testing begins in February with production rollout in March. ".repeat(10))
        }

        val chunks = DocumentChunker.splitIntoChunks(
            documentId = "doc_123",
            rawText = sample,
            chunkSize = 400,
            overlap = 80
        )

        assertTrue("Expected multiple chunks, got ${chunks.size}", chunks.size >= 4)
        assertEquals("doc_123::0::400::80", chunks.first().key)
        assertTrue(chunks.first().tokenEstimate > 0)
        assertNotNull(chunks.first().headingHint)
        assertTrue(chunks.any { it.headingHint?.contains("Costing") == true })
        assertTrue(chunks.zipWithNext().all { (a, b) -> b.charStart < a.charEnd })
    }

    @Test
    fun rankChunksForQuery_prioritizesMostRelevantChunk() {
        val chunks = listOf(
            DocumentChunk("d1", 0, 0, 120, "Team retreat schedule with beach volleyball and dinner reservations.", 15, "Social"),
            DocumentChunk("d1", 1, 120, 240, "Encryption uses AES-256-GCM inside Android Keystore for API keys.", 16, "Security"),
            DocumentChunk("d1", 2, 240, 360, "Marketing newsletter drafts and social media calendar.", 12, "Growth")
        )
        val ranked = DocumentChunker.rankChunksForQuery("Android Keystore AES encryption", chunks, topK = 2)
        assertEquals(2, ranked.size)
        assertEquals(1, ranked.first().chunk.index)
        assertTrue(ranked.first().semanticScore > ranked.last().semanticScore)
    }

    @Test
    fun parseChunkKey_handlesValidAndInvalidInputs() {
        assertEquals("doc_abc" to 3, DocumentChunker.parseChunkKey("doc_abc::3"))
        assertNull(DocumentChunker.parseChunkKey("invalid_key"))
        assertNull(DocumentChunker.parseChunkKey("doc_abc::notanint"))
    }
}
