package com.example.domain

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ArenaDatabase
import com.example.data.local.ArenaRepository
import com.example.data.local.DocumentEntity
import kotlinx.coroutines.runBlocking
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
import java.io.File
import java.util.zip.Deflater

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DocumentFtsSearchTest {

    private lateinit var context: Context
    private lateinit var db: ArenaDatabase
    private lateinit var repo: ArenaRepository
    private lateinit var processor: DocumentProcessor

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, ArenaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = ArenaRepository(context, db)
        processor = DocumentProcessor(context)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `extracts text from FlateDecode compressed PDF stream with Tj and TJ arrays`() {
        val rawContent = """
            BT
            /F1 12 Tf
            (Quarterly Budget Report \(2026\)) Tj
            T*
            [(Revenue) -240 (grew) -220 (to) -220 (420k)] TJ
            T*
            <53756d6d6172793a20417070726f766564> Tj
            ET
        """.trimIndent().toByteArray(Charsets.ISO_8859_1)

        val compressed = deflateBytes(rawContent)
        val header = "<< /Length ${compressed.size} /Filter /FlateDecode >>\nstream\n".toByteArray(Charsets.ISO_8859_1)
        val footer = "\nendstream\n".toByteArray(Charsets.ISO_8859_1)
        val pdfBytes = "%PDF-1.4\n4 0 obj\n".toByteArray(Charsets.ISO_8859_1) + header + compressed + footer + "endobj\n%%EOF".toByteArray(Charsets.ISO_8859_1)

        val result = processor.extractPdfTextFromBytesDetailed(pdfBytes)
        assertTrue("Expected at least 1 decompressed stream", result.decompressedStreams >= 1)
        assertTrue("Expected title from Tj: ${result.text}", result.text.contains("Quarterly Budget Report (2026)"))
        assertTrue("Expected words from TJ: ${result.text}", result.text.contains("Revenue grew to 420k"))
        assertTrue("Expected hex string Tj: ${result.text}", result.text.contains("Summary: Approved"))
    }

    @Test
    fun `offline FTS4 indexes PDF TXT and MD documents with prefix matching, ranking, and format filtering`() = runBlocking {
        val pdfDoc = DocumentEntity(
            id = "doc_pdf",
            title = "Supplier Agreement.pdf",
            mimeType = "application/pdf",
            fileExtension = "pdf",
            extractedText = "Contract terms include cotton jersey GSM 180 delivery by 2026-09-15 in Lisbon.",
            summary = "Supplier contract for cotton fabric"
        )
        val mdDoc = DocumentEntity(
            id = "doc_md",
            title = "Architecture Notes.md",
            mimeType = "text/markdown",
            fileExtension = "md",
            extractedText = "# Offline Search\nUsing SQLite FTS4 for deterministic local indexing across markdown notes.",
            summary = "FTS4 architecture notes"
        )
        val txtDoc = DocumentEntity(
            id = "doc_txt",
            title = "Meeting Transcript.txt",
            mimeType = "text/plain",
            fileExtension = "txt",
            extractedText = "We decided to prioritize cotton sustainability certifications before launch.",
            summary = "Meeting transcript about sustainability"
        )

        repo.upsertDocumentAndIndex(pdfDoc)
        repo.upsertDocumentAndIndex(mdDoc)
        repo.upsertDocumentAndIndex(txtDoc)
        assertEquals(3, repo.getDocumentFtsCount())

        // Prefix + multi-word query across PDF & TXT
        val cottonMatches = repo.searchDocumentsOffline("cott deliv")
        assertEquals(1, cottonMatches.size)
        assertEquals("doc_pdf", cottonMatches.first().document.id)
        assertTrue(cottonMatches.first().snippet.contains("cotton", ignoreCase = true))

        // Format filter PDF only vs TXT only
        val allCotton = repo.searchDocumentsOffline("cotton")
        assertEquals(2, allCotton.size)
        val pdfOnly = repo.searchDocumentsOffline("cotton", formatFilter = "PDF")
        assertEquals(listOf("doc_pdf"), pdfOnly.map { it.document.id })
        val txtOnly = repo.searchDocumentsOffline("cotton", formatFilter = "TXT")
        assertEquals(listOf("doc_txt"), txtOnly.map { it.document.id })
        val mdOnly = repo.searchDocumentsOffline("fts4", formatFilter = "MD")
        assertEquals(listOf("doc_md"), mdOnly.map { it.document.id })

        // Special characters should be safely sanitized and never crash FTS4
        val sanitized = repo.searchDocumentsOffline("\"SQLite\": (FTS4*)")
        assertTrue(sanitized.any { it.document.id == "doc_md" })

        // Update + delete keep FTS index in sync
        val updatedMd = processor.reindexDocument(mdDoc, "Replaced content with quantum telemetry.")
        repo.upsertDocumentAndIndex(updatedMd)
        assertTrue(repo.searchDocumentsOffline("fts4").none { it.document.id == "doc_md" })
        assertTrue(repo.searchDocumentsOffline("quant").any { it.document.id == "doc_md" })

        repo.deleteDocumentAndIndex("doc_pdf")
        assertEquals(2, repo.getDocumentFtsCount())
        assertTrue(repo.searchDocumentsOffline("lisbon").isEmpty())
    }

    @Test
    fun `buildFtsQuery strips syntax characters and produces prefix tokens`() {
        assertEquals("hello* world*", DocumentSearchUtils.buildFtsQuery("Hello, world!"))
        assertEquals("pdf* 2026* draft*", DocumentSearchUtils.buildFtsQuery("\"pdf\": (2026*) -draft"))
        assertEquals("", DocumentSearchUtils.buildFtsQuery("!!! --- ()"))
    }

    @Test
    fun `rebuildDocumentFtsIndex restores missing index entries`() = runBlocking {
        val doc = DocumentEntity(
            id = "doc_legacy",
            title = "Legacy Guide.md",
            mimeType = "text/markdown",
            fileExtension = "md",
            extractedText = "Backfill check for offline full text index."
        )
        // Simulate pre-FTS insert directly into documents table
        db.documentDao().upsert(doc)
        assertEquals(0, repo.getDocumentFtsCount())

        val rebuiltCount = repo.ensureDocumentFtsSynced()
        assertEquals(1, rebuiltCount)
        assertFalse(repo.searchDocumentsOffline("backfill").isEmpty())
    }

    @Test
    fun `MIGRATION_2_3 and MIGRATION_3_4 backfill documents_fts and add conversation label columns`() {
        val dbFile = File(context.cacheDir, "migration_2_3_test.db")
        if (dbFile.exists()) dbFile.delete()

        // Create a schema matching v4, insert a document, downgrade tables to v2 shape and version = 2
        val bootstrap = Room.databaseBuilder(context, ArenaDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries()
            .build()
        val writable = bootstrap.openHelper.writableDatabase
        writable.execSQL("DROP TABLE IF EXISTS `documents_fts`")
        writable.execSQL("PRAGMA foreign_keys = OFF")
        writable.execSQL("DROP TABLE IF EXISTS `conversations`")
        writable.execSQL(
            """
            CREATE TABLE `conversations` (
                `id` TEXT NOT NULL,
                `title` TEXT NOT NULL,
                `projectId` TEXT,
                `agentId` TEXT,
                `providerId` TEXT,
                `modelId` TEXT,
                `tagsCsv` TEXT NOT NULL,
                `isPinned` INTEGER NOT NULL,
                `isArchived` INTEGER NOT NULL,
                `isPrivate` INTEGER NOT NULL,
                `parentConversationId` TEXT,
                `branchedFromMessageId` TEXT,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        writable.execSQL("CREATE INDEX `index_conversations_projectId` ON `conversations` (`projectId`)")
        writable.execSQL("CREATE INDEX `index_conversations_agentId` ON `conversations` (`agentId`)")
        writable.execSQL("CREATE INDEX `index_conversations_updatedAt` ON `conversations` (`updatedAt`)")
        writable.execSQL(
            """
            INSERT INTO `conversations` VALUES (
                'conv_m1', 'Legacy Thread', NULL, NULL, NULL, 'gemini-2.5-flash', 'legacy',
                0, 0, 0, NULL, NULL, 1000, 2000
            )
            """.trimIndent()
        )
        writable.execSQL("PRAGMA foreign_keys = ON")
        writable.execSQL(
            """
            INSERT INTO `documents` VALUES (
                'doc_m1', 'Migrated Spec.txt', 'text/plain', 'txt', '', '', 42,
                'Offline migration preserves searchable markdown and PDF text.',
                'ok', 'summary', '2026-12-01', '', NULL, 0, 1, 1
            )
            """.trimIndent()
        )
        writable.version = 2
        bootstrap.close()

        // Re-open with Room so MIGRATION_2_3 and MIGRATION_3_4 run and Room validates the full v4 schema hash
        val migratedRoom = Room.databaseBuilder(context, ArenaDatabase::class.java, dbFile.absolutePath)
            .addMigrations(
                ArenaDatabase.MIGRATION_1_2,
                ArenaDatabase.MIGRATION_2_3,
                ArenaDatabase.MIGRATION_3_4
            )
            .allowMainThreadQueries()
            .build()

        try {
            runBlocking {
                val ids = migratedRoom.documentFtsDao().searchDocIds("migrati* search*")
                assertEquals(listOf("doc_m1"), ids)

                val migratedConvo = migratedRoom.conversationDao().getById("conv_m1")
                assertEquals("Legacy Thread", migratedConvo?.title)
                assertEquals("", migratedConvo?.categoryLabel)
                assertEquals("", migratedConvo?.colorLabelHex)
            }
        } finally {
            migratedRoom.close()
            dbFile.delete()
        }
    }

    private fun deflateBytes(input: ByteArray): ByteArray {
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
