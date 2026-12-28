package com.example.domain

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.*
import com.example.ui.screens.DocumentExtractionDialog
import com.example.ui.theme.ArenaStudioTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DocumentAndMemoryWorkspaceTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: ArenaDatabase
    private lateinit var processor: DocumentProcessor
    private lateinit var memoryEngine: MemoryEngine

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, ArenaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        processor = DocumentProcessor(context)
        memoryEngine = MemoryEngine(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `document processor creates, indexes tables and dates, and reindexes updated text`() = runBlocking {
        val rawCsv = """
            Item,Deadline,Cost
            Fabric Sourcing,2026-03-15,1200
            Sample Review,2026-04-02,450
        """.trimIndent()

        val result = processor.createTextDocument(
            title = "Spring Production Plan",
            rawText = rawCsv,
            extension = "csv",
            projectId = "proj_1"
        )
        assertTrue(result.isSuccess)
        val doc = result.getOrThrow()
        assertEquals("Spring Production Plan.csv", doc.title)
        assertEquals("proj_1", doc.projectId)
        assertTrue(doc.detectedDatesCsv.contains("2026-03-15"))
        assertTrue(doc.detectedDatesCsv.contains("2026-04-02"))
        assertTrue(doc.extractedTablesText.contains("Fabric Sourcing"))

        val reindexed = processor.reindexDocument(doc, "Updated launch target 2026-05-10 with final pricing.")
        assertTrue(reindexed.detectedDatesCsv.contains("2026-05-10"))
        assertTrue(reindexed.summary.contains("Updated launch target"))
    }

    @Test
    fun `memory engine blends cross-conversation preferences with project docs and isolates unrelated projects`() = runBlocking {
        val projectA = ProjectEntity(id = "proj_a", name = "Alpha App", instructions = "Use Kotlin Compose.")
        val projectB = ProjectEntity(id = "proj_b", name = "Beta App", instructions = "Legacy system.")
        db.projectDao().upsert(projectA)
        db.projectDao().upsert(projectB)

        val prefMem = MemoryEntity(
            id = "mem_pref",
            title = "Concise Kotlin Preference",
            content = "Prefer concise Kotlin code snippets and dark mode UI specs.",
            category = "PERSONAL",
            classification = "PREFERENCE",
            tagsCsv = "kotlin,ui,concise",
            projectId = null,
            status = "APPROVED"
        )
        val projectBMem = MemoryEntity(
            id = "mem_b",
            title = "Beta Secret Spec",
            content = "Beta uses legacy XML layouts for Kotlin modules.",
            category = "PROJECT",
            classification = "PROJECT_DECISION",
            tagsCsv = "kotlin",
            projectId = "proj_b",
            status = "APPROVED"
        )
        db.memoryDao().upsert(prefMem)
        db.memoryDao().upsert(projectBMem)

        val docA = DocumentEntity(
            id = "doc_a",
            title = "Alpha Architecture.md",
            mimeType = "text/markdown",
            fileExtension = "md",
            extractedText = "Kotlin architecture milestones and concise UI specs.",
            projectId = "proj_a"
        )
        db.documentDao().upsert(docA)

        val pkg = memoryEngine.buildContextPackage(
            userQuery = "Draft concise Kotlin architecture specs",
            conversationId = "conv_1",
            project = projectA,
            agent = null,
            includeGlobalMemories = true,
            includeDocuments = true,
            attachedDocIds = setOf("doc_a"),
            isPrivateMode = false
        )

        assertTrue(pkg.selectedMemoryTitles.contains("Concise Kotlin Preference"))
        assertTrue(!pkg.selectedMemoryTitles.contains("Beta Secret Spec"))
        assertTrue(pkg.selectedDocTitles.contains("Alpha Architecture.md"))
        assertTrue(pkg.systemPrompt.contains("Use Kotlin Compose."))
    }

    @Test
    fun `DocumentExtractionDialog switches between Text, Data, and Context tabs`() {
        val doc = DocumentEntity(
            id = "doc_ui",
            title = "Spec Sheet.md",
            mimeType = "text/markdown",
            fileExtension = "md",
            sizeBytes = 512L,
            extractedText = "# Heading\nRelease date 2026-06-01",
            extractionNote = "Full plain-text extracted & indexed offline.",
            detectedDatesCsv = "2026-06-01",
            extractedTablesText = "| Key | Value |\n| API | Compose |"
        )
        var attachedToggled = false

        composeTestRule.setContent {
            ArenaStudioTheme {
                DocumentExtractionDialog(
                    doc = doc,
                    projects = listOf(ProjectEntity(id = "p1", name = "Arena Core")),
                    isAttachedToContext = false,
                    onToggleAttach = { attachedToggled = true },
                    onAssignProject = {},
                    onUpdateExtractedText = {},
                    onSaveToMemory = {},
                    onAskAi = {},
                    onSpeechify = {},
                    onNotify = {},
                    onDismiss = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Release date 2026-06-01", substring = true).assertIsDisplayed()

        composeTestRule.onNodeWithText("Data").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("2026-06-01").assertIsDisplayed()

        composeTestRule.onNodeWithText("Context").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Active Chat Context").assertIsDisplayed()
        composeTestRule.onNodeWithText("Arena Core").assertIsDisplayed()
    }
}
