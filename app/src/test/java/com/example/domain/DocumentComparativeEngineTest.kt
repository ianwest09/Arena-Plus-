package com.example.domain

import com.example.data.local.DocumentEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DocumentComparativeEngineTest {

    private val docA = DocumentEntity(
        id = "doc_alpha",
        title = "Cloud Infrastructure Architecture",
        mimeType = "text/markdown",
        fileExtension = "md",
        extractedText = """
            Cloud infrastructure scalability requires decoupled microservices and event queues.
            Distributed databases ensure multi-region redundancy and high availability.
            Security protocols mandate OAuth2 tokens and strict zero-trust network boundaries.
            Release milestone scheduled for 2026-06-15.
        """.trimIndent(),
        summary = "Cloud infrastructure architecture specifications focusing on scalability and security.",
        detectedDatesCsv = "2026-06-15"
    )

    private val docB = DocumentEntity(
        id = "doc_beta",
        title = "Edge Computing Implementation",
        mimeType = "text/plain",
        fileExtension = "txt",
        extractedText = """
            Edge computing reduces latency by executing inference closer to mobile endpoints.
            Local SQLite caches ensure offline availability without cloud infrastructure dependencies.
            Security protocols enforce hardware-backed Android Keystore and encrypted payloads.
            Testing milestone target is 2026-07-01.
        """.trimIndent(),
        summary = "Edge computing deployment plan for mobile devices and local caches.",
        detectedDatesCsv = "2026-07-01"
    )

    @Test
    fun testComparativeAnalysisExtractsSharedThemesAndCitations() {
        val report = DocumentComparativeEngine.compare(listOf(docA, docB))

        assertEquals(2, report.documents.size)
        assertEquals(2, report.matrix.size)

        // Matrix checks
        val matrixA = report.matrix.first { it.docId == docA.id }
        assertEquals("Cloud Infrastructure Architecture", matrixA.title)
        assertEquals("MD", matrixA.extension)
        assertTrue(matrixA.wordCount > 10)
        assertTrue(matrixA.detectedDates.contains("2026-06-15"))

        val matrixB = report.matrix.first { it.docId == docB.id }
        assertEquals("Edge Computing Implementation", matrixB.title)
        assertEquals("TXT", matrixB.extension)
        assertTrue(matrixB.detectedDates.contains("2026-07-01"))

        // Common themes should detect shared vocabulary like "security", "protocols", "infrastructure", or "availability"
        assertTrue("Expected shared topics between docA and docB", report.commonThemes.isNotEmpty())
        val securityTheme = report.commonThemes.firstOrNull { it.topic.equals("security", ignoreCase = true) }
        assertNotNull("Should identify 'security' as a shared theme", securityTheme)

        // Verify citations
        val citations = securityTheme?.citations ?: emptyList()
        assertTrue("Theme should cite both documents", citations.size >= 2)
        assertTrue(citations.any { it.docId == docA.id })
        assertTrue(citations.any { it.docId == docB.id })

        // Unique perspectives
        val uniqueA = report.uniquePerspectives[docA.id] ?: emptyList()
        val uniqueB = report.uniquePerspectives[docB.id] ?: emptyList()
        assertTrue("Unique terms for docA should exist", uniqueA.isNotEmpty())
        assertTrue("Unique terms for docB should exist", uniqueB.isNotEmpty())

        // Markdown report format
        val md = report.fullMarkdown
        assertTrue(md.contains("# Multi-Document Comparative Analysis & Synthesis"))
        assertTrue(md.contains("## Executive Summary"))
        assertTrue(md.contains("## Document Comparison Matrix"))
        assertTrue(md.contains("Cloud Infrastructure Architecture"))
        assertTrue(md.contains("Edge Computing Implementation"))
        assertTrue(md.contains("## Unique Perspectives by Source"))
    }

    @Test
    fun testEmptyDocumentListReturnsGracefulReport() {
        val emptyReport = DocumentComparativeEngine.compare(emptyList())
        assertEquals("Empty Comparison", emptyReport.title)
        assertTrue(emptyReport.documents.isEmpty())
        assertTrue(emptyReport.matrix.isEmpty())
        assertTrue(emptyReport.commonThemes.isEmpty())
        assertTrue(emptyReport.fullMarkdown.contains("No documents selected"))
    }

    @Test
    fun testSingleDocumentComparisonHandlesGracefully() {
        val singleReport = DocumentComparativeEngine.compare(listOf(docA))
        assertEquals(1, singleReport.documents.size)
        assertEquals(1, singleReport.matrix.size)
        // With 1 doc, no 2-doc overlap themes
        assertTrue(singleReport.commonThemes.isEmpty())
        assertFalse(singleReport.comparativeSummary.isBlank())
    }
}
