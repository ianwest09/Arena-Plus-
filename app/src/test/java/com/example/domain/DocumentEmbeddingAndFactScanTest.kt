package com.example.domain

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ArenaDatabase
import com.example.data.local.ConversationEntity
import com.example.data.local.DocumentEntity
import com.example.data.local.MessageEntity
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DocumentEmbeddingAndFactScanTest {

    private lateinit var context: Context
    private lateinit var db: ArenaDatabase
    private lateinit var embeddingIndex: DocumentEmbeddingIndex
    private lateinit var processor: DocumentProcessor

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, ArenaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        embeddingIndex = DocumentEmbeddingIndex(context)
        processor = DocumentProcessor(context)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `decodeTextBytes handles UTF-8 UTF-16LE and UTF-16BE BOMs cleanly`() {
        val sample = "Offline TXT note: launch deadline 2026-08-10"

        val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
            sample.toByteArray(Charsets.UTF_8)
        assertEquals(sample, processor.decodeTextBytes(utf8Bom))

        val utf16LeBom = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
            sample.toByteArray(Charsets.UTF_16LE)
        assertEquals(sample, processor.decodeTextBytes(utf16LeBom))

        val utf16BeBom = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) +
            sample.toByteArray(Charsets.UTF_16BE)
        assertEquals(sample, processor.decodeTextBytes(utf16BeBom))
    }

    @Test
    fun `extractPdfTextFromBytesDetailed estimates page count alongside FlateDecode extraction`() {
        val streamBody = "BT /F1 12 Tf (Annual Roadmap and Embedding Spec) Tj ET"
            .toByteArray(Charsets.ISO_8859_1)
        val compressed = deflate(streamBody)
        val pdfBytes = "%PDF-1.4\n".toByteArray(Charsets.ISO_8859_1) +
            "1 0 obj << /Type /Pages /Count 2 >> endobj\n".toByteArray(Charsets.ISO_8859_1) +
            "2 0 obj << /Type /Page /Parent 1 0 R >> endobj\n".toByteArray(Charsets.ISO_8859_1) +
            "3 0 obj << /Type /Page /Parent 1 0 R >> endobj\n".toByteArray(Charsets.ISO_8859_1) +
            "4 0 obj << /Filter /FlateDecode /Length ${compressed.size} >>\nstream\n".toByteArray(Charsets.ISO_8859_1) +
            compressed +
            "\nendstream\nendobj\n%%EOF".toByteArray(Charsets.ISO_8859_1)

        val result = processor.extractPdfTextFromBytesDetailed(pdfBytes)
        assertEquals(2, result.estimatedPages)
        assertTrue(result.decompressedStreams >= 1)
        assertTrue(result.text.contains("Annual Roadmap and Embedding Spec"))
    }

    @Test
    fun `DocumentEmbeddingIndex persists doc and chunk embeddings and merges hybrid results`() {
        val pdfDoc = DocumentEntity(
            id = "doc_pdf_emb",
            title = "Vendor Pricing.pdf",
            mimeType = "application/pdf",
            fileExtension = "pdf",
            extractedText = "Organic cotton jersey supplier pricing tier is 12.40 EUR per meter with 500m minimum order in Lisbon.",
            summary = "Supplier cotton pricing schedule"
        )
        val txtDoc = DocumentEntity(
            id = "doc_txt_emb",
            title = "Engineering Checklist.txt",
            mimeType = "text/plain",
            fileExtension = "txt",
            extractedText = "Verify Room database migration hashes, offline indexing latency, and Compose accessibility targets.",
            summary = "Android engineering release checklist"
        )

        val (snap, stats) = embeddingIndex.rebuildAndPersist(listOf(pdfDoc, txtDoc))
        assertEquals(2, stats.documentCount)
        assertTrue(stats.chunkCount >= 2)
        assertEquals(SemanticVectorEngine.EMBEDDING_DIM, stats.dimensions)

        val reloaded = embeddingIndex.loadSnapshot()
        assertEquals(setOf("doc_pdf_emb", "doc_txt_emb"), reloaded.indexedDocIds)
        assertEquals(snap.totalChunkCount, reloaded.totalChunkCount)

        // Simulate empty FTS4 result; hybrid search should still surface Vendor Pricing via embeddings
        val hybrid = DocumentEmbeddingIndex.mergeHybridResults(
            query = "fabric supplier cost order",
            filteredDocs = listOf(pdfDoc, txtDoc),
            ftsResults = emptyList(),
            snapshot = reloaded
        )
        assertTrue(hybrid.isNotEmpty())
        assertEquals("doc_pdf_emb", hybrid.first().document.id)
        assertEquals("Embedding", hybrid.first().retrievalSource)
        assertTrue(hybrid.first().semanticScore > 0f)

        // Simulate FTS4 hit; merge should upgrade source to Hybrid and boost score
        val ftsHit = DocumentSearchResult(
            document = txtDoc,
            snippet = "Verify Room database migration hashes",
            matchedField = "Text",
            matchCount = 1,
            score = 10.0
        )
        val mergedWithFts = DocumentEmbeddingIndex.mergeHybridResults(
            query = "Room database migration",
            filteredDocs = listOf(pdfDoc, txtDoc),
            ftsResults = listOf(ftsHit),
            snapshot = reloaded
        )
        assertEquals("doc_txt_emb", mergedWithFts.first().document.id)
        assertEquals("Hybrid", mergedWithFts.first().retrievalSource)
        assertTrue(mergedWithFts.first().score > ftsHit.score)
    }

    @Test
    fun `MemoryEngine ranks unpinned documents using cached offline embeddings`() = runTest {
        val docA = DocumentEntity(
            id = "doc_ctx_a",
            title = "Release Notes.txt",
            mimeType = "text/plain",
            fileExtension = "txt",
            extractedText = "Offline PDF extraction supports FlateDecode streams and UTF-16 BOM text files.",
            summary = "Extraction notes"
        )
        val docB = DocumentEntity(
            id = "doc_ctx_b",
            title = "Cooking Recipes.md",
            mimeType = "text/markdown",
            fileExtension = "md",
            extractedText = "Simmer tomatoes with basil, olive oil, and garlic for forty minutes.",
            summary = "Pasta sauce recipe"
        )
        db.documentDao().upsert(docA)
        db.documentDao().upsert(docB)
        val (snap, _) = embeddingIndex.rebuildAndPersist(listOf(docA, docB))

        val pkg = MemoryEngine(db).buildContextPackage(
            userQuery = "How does offline PDF FlateDecode stream extraction work?",
            conversationId = "c_test",
            project = null,
            agent = null,
            includeGlobalMemories = false,
            includeDocuments = true,
            isPrivateMode = false,
            docEmbeddings = snap
        )
        val debugRanks = DocumentEmbeddingIndex.rankDocuments(
            query = "How does offline PDF FlateDecode stream extraction work?",
            documents = listOf(docA, docB),
            snapshot = snap,
            minScore = 0.0f
        ).joinToString { "${it.document.title}:cos=${it.cosineScore},terms=${it.matchedTerms}" }
        assertTrue("Expected Release Notes in ${pkg.selectedDocTitles} ($debugRanks)", pkg.selectedDocTitles.contains("Release Notes.txt"))
        assertFalse("Unexpected Cooking Recipes in ${pkg.selectedDocTitles} ($debugRanks)", pkg.selectedDocTitles.contains("Cooking Recipes.md"))
    }

    @Test
    fun `scanConversationsForFacts queues non-private user facts and skips private chats`() = runTest {
        db.conversationDao().upsert(
            ConversationEntity(id = "c_pub", title = "Work Planning", isPrivate = false)
        )
        db.conversationDao().upsert(
            ConversationEntity(id = "c_priv", title = "Secret Notes", isPrivate = true)
        )
        db.messageDao().upsert(
            MessageEntity(
                id = "m1",
                conversationId = "c_pub",
                role = "user",
                content = "I always prefer concise Kotlin code examples with coroutines."
            )
        )
        db.messageDao().upsert(
            MessageEntity(
                id = "m2",
                conversationId = "c_priv",
                role = "user",
                content = "I prefer private mode secret preferences never saved."
            )
        )

        val engine = MemoryEngine(db)
        val found = engine.scanConversationsForFacts()
        assertEquals(1, found.size)
        assertEquals("PENDING_REVIEW", found.first().status)
        assertEquals("Chat: Work Planning", found.first().sourceLabel)

        // Second scan should deduplicate and return empty
        val secondRun = engine.scanConversationsForFacts()
        assertTrue(secondRun.isEmpty())
    }

    private fun deflate(input: ByteArray): ByteArray {
        val deflater = Deflater()
        deflater.setInput(input)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (!deflater.finished()) {
            val count = deflater.deflate(buf)
            out.write(buf, 0, count)
        }
        deflater.end()
        return out.toByteArray()
    }
}
