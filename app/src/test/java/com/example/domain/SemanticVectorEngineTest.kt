package com.example.domain

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ArenaDatabase
import com.example.data.local.DocumentEntity
import com.example.data.local.MemoryEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SemanticVectorEngineTest {

    @Test
    fun embed_producesUnitLength128DimVector() {
        val vec = SemanticVectorEngine.embed("Quarterly supplier pricing strategy and logistics deadlines")
        assertEquals(SemanticVectorEngine.EMBEDDING_DIM, vec.size)
        val norm = sqrt(vec.sumOf { (it * it).toDouble() }).toFloat()
        assertTrue("Expected L2 norm close to 1.0, got $norm", abs(norm - 1.0f) < 0.01f)
    }

    @Test
    fun stemToken_alignsPricingAndPrices() {
        val a = SemanticVectorEngine.stemToken("pricing")
        val b = SemanticVectorEngine.stemToken("prices")
        val c = SemanticVectorEngine.stemToken("deliveries")
        assertEquals("pric", a)
        assertEquals("pric", b)
        assertEquals("delivery", c)
    }

    @Test
    fun rankMemories_ordersSemanticMatchesAboveUnrelated() {
        val memFinance = MemoryEntity(
            id = "m1",
            title = "Supplier Pricing Negotiation",
            content = "Vendor quoted unit prices at 14 USD with volume discounts.",
            category = "PROJECT",
            classification = "CONFIRMED_FACT",
            tagsCsv = "pricing,vendor",
            status = "APPROVED"
        )
        val memTravel = MemoryEntity(
            id = "m2",
            title = "Vacation Itinerary",
            content = "Book coastal train tickets and hotel near the harbor.",
            category = "PERSONAL",
            classification = "PREFERENCE",
            tagsCsv = "travel",
            status = "APPROVED"
        )
        val ranked = SemanticVectorEngine.rankMemories("vendor price quote", listOf(memTravel, memFinance))
        assertEquals("m1", ranked.first().memory.id)
        assertTrue(ranked.first().combinedScore > ranked.last().combinedScore)
    }

    @Test
    fun findNearestNeighbors_findsRelatedMemoriesAcrossConversations() {
        val m1 = MemoryEntity(
            id = "m1",
            title = "Anthropic API Key Rotation",
            content = "Rotate Claude API keys every 90 days in Android Keystore.",
            category = "PROFESSIONAL",
            classification = "CONFIRMED_FACT",
            sourceLabel = "Chat: Security",
            status = "APPROVED"
        )
        val m2 = MemoryEntity(
            id = "m2",
            title = "OpenAI Key Vault Storage",
            content = "Encrypt API keys using AES-256-GCM inside Android Keystore.",
            category = "PROFESSIONAL",
            classification = "CONFIRMED_FACT",
            sourceLabel = "Chat: Mobile Arch",
            status = "APPROVED"
        )
        val m3 = MemoryEntity(
            id = "m3",
            title = "Coffee Brew Ratio",
            content = "Pour-over coffee tastes best at 1:16 beans to water.",
            category = "PERSONAL",
            classification = "PREFERENCE",
            sourceLabel = "Chat: Kitchen",
            status = "APPROVED"
        )
        val all = listOf(m1, m2, m3)
        val neighbors = SemanticVectorEngine.findNearestNeighbors(m1, all, emptyMap(), topK = 2)
        assertTrue(neighbors.isNotEmpty())
        assertEquals("m2", neighbors.first().memory.id)
    }

    @Test
    fun base64RoundTrip_andTagHelpers_workCorrectly() {
        val vec = SemanticVectorEngine.embed("test persistence round trip")
        val encoded = SemanticVectorEngine.encodeVectorBase64(vec)
        val decoded = SemanticVectorEngine.decodeVectorBase64(encoded)
        assertEquals(vec.size, decoded.size)
        for (i in vec.indices) {
            assertTrue(abs(vec[i] - decoded[i]) < 1e-6f)
        }

        val added = SemanticVectorEngine.addTag("pricing, vendor", "Urgent")
        assertEquals(listOf("pricing", "vendor", "urgent"), SemanticVectorEngine.parseTagsCsv(added))
        val toggledOff = SemanticVectorEngine.toggleTag(added, "vendor")
        assertEquals(listOf("pricing", "urgent"), SemanticVectorEngine.parseTagsCsv(toggledOff))
        val toggledOn = SemanticVectorEngine.toggleTag(toggledOff, "decision")
        assertEquals(listOf("pricing", "urgent", "decision"), SemanticVectorEngine.parseTagsCsv(toggledOn))
    }

    @Test
    fun persistentVectorStore_savesAndReloadsVectors() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val store = PersistentVectorStore(context)
        val mem = MemoryEntity(
            id = "persist_1",
            title = "Cloud Budget",
            content = "Keep monthly inference spend below 50 dollars.",
            category = "PROJECT",
            classification = "PROJECT_DECISION",
            status = "APPROVED"
        )
        val (saved, stats) = store.rebuildAndPersist(listOf(mem))
        assertEquals(1, stats.memoryCount)
        assertEquals(SemanticVectorEngine.EMBEDDING_DIM, stats.dimensions)
        assertTrue(stats.vocabTermsIndexed > 0)

        val reloaded = store.loadVectors()
        assertTrue("persist_1" in reloaded.keys)
        val sim = SemanticVectorEngine.cosineSimilarity(saved["persist_1"]!!, reloaded["persist_1"]!!)
        assertTrue("Expected persisted vector similarity ~1.0, got $sim", sim > 0.999f)
    }

    @Test
    fun memoryEngine_injectsPinnedChunksAndSemanticVectorScores() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val db = Room.inMemoryDatabaseBuilder(context, ArenaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val mem = MemoryEntity(
                id = "mem_v1",
                title = "Deployment Target",
                content = "Always ship signed APK artifacts for phone-only testing.",
                category = "PROFESSIONAL",
                classification = "CONFIRMED_FACT",
                tagsCsv = "apk,release",
                status = "APPROVED"
            )
            db.memoryDao().upsert(mem)
            val doc = DocumentEntity(
                id = "doc_p1",
                title = "Release Runbook",
                fileExtension = "md",
                mimeType = "text/markdown",
                sizeBytes = 600L,
                extractedText = "# Build\nCompile release APK.\n\n".repeat(12) + "# Rollback\nKeep previous signing keystore safe."
            )
            db.documentDao().upsert(doc)

            val chunks = DocumentChunker.splitIntoChunks(doc.id, doc.extractedText, chunkSize = 250, overlap = 40)
            assertTrue(chunks.size >= 2)
            val pinnedKey = chunks.last().key

            val engine = MemoryEngine(db)
            val pkg = engine.buildContextPackage(
                userQuery = "How do we ship the APK?",
                conversationId = "c1",
                project = null,
                agent = null,
                includeGlobalMemories = true,
                includeDocuments = false,
                attachedDocIds = emptySet(),
                isPrivateMode = false,
                pinnedChunkKeys = setOf(pinnedKey),
                vectorMap = mapOf(mem.id to SemanticVectorEngine.embed(SemanticVectorEngine.memoryCorpusText(mem)))
            )

            assertTrue(pkg.selectedMemoryIds.contains(mem.id))
            assertTrue(pkg.systemPrompt.contains("Pinned Chunk: Release Runbook"))
            assertTrue(pkg.systemPrompt.contains("Rollback"))
            assertTrue(pkg.inspectableJson.contains("pinnedChunks"))
            assertTrue(pkg.inspectableJson.contains("vec"))
        } finally {
            db.close()
        }
    }
}
