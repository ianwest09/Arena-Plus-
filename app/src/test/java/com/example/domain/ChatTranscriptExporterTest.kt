package com.example.domain

import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ChatTranscriptExporterTest {

    private fun sampleConversation() = ConversationEntity(
        id = "conv_1",
        title = "Kotlin Coroutines & Flow!",
        projectId = "proj_1",
        modelId = "gemini-2.5-pro",
        tagsCsv = "kotlin, async",
        isPinned = true,
        isPrivate = false,
        createdAt = 1_767_000_000_000L,
        updatedAt = 1_767_000_600_000L
    )

    private fun sampleMessages() = listOf(
        MessageEntity(
            id = "m1",
            conversationId = "conv_1",
            role = "user",
            content = "How do I safely collect a StateFlow in Compose?",
            attachmentsSummary = "Guide.pdf",
            createdAt = 1_767_000_010_000L
        ),
        MessageEntity(
            id = "m2",
            conversationId = "conv_1",
            role = "assistant",
            providerName = "Gemini",
            modelId = "gemini-2.5-pro",
            content = "Use **collectAsStateWithLifecycle()** inside your composable.\n\n```kotlin\nval state by vm.uiState.collectAsStateWithLifecycle()\n```",
            inputTokens = 120,
            outputTokens = 80,
            latencyMs = 450L,
            arenaGroupId = "grp_1",
            arenaSlotIndex = 0,
            arenaVote = "WINNER",
            createdAt = 1_767_000_020_000L
        ),
        MessageEntity(
            id = "m3",
            conversationId = "conv_1",
            role = "assistant",
            providerName = "Anthropic",
            modelId = "claude-3-7-sonnet",
            content = "Prefer lifecycle-aware collection to stop work in background.",
            inputTokens = 120,
            outputTokens = 60,
            latencyMs = 650L,
            arenaGroupId = "grp_1",
            arenaSlotIndex = 1,
            arenaVote = "",
            createdAt = 1_767_000_021_000L
        ),
        MessageEntity(
            id = "m4",
            conversationId = "conv_1",
            role = "system",
            content = "Thread pinned by user.",
            createdAt = 1_767_000_030_000L
        )
    )

    @Test
    fun suggestFileName_sanitizesTitleAndMatchesExtension() {
        val mdName = ChatTranscriptExporter.suggestFileName("Q4 Launch / Spec?!", ChatExportFormat.MARKDOWN, 1_767_000_000_000L)
        assertTrue(mdName.startsWith("arena_q4_launch_spec_"))
        assertTrue(mdName.endsWith(".md"))

        val jsonName = ChatTranscriptExporter.suggestFileName("   ", ChatExportFormat.JSON, 1_767_000_000_000L)
        assertTrue(jsonName.startsWith("arena_chat_"))
        assertTrue(jsonName.endsWith(".json"))
    }

    @Test
    fun buildThreadSummary_aggregatesCountsTokensArenaWinnersAndCodeBlocks() {
        val summary = ChatTranscriptExporter.buildThreadSummary(
            conversation = sampleConversation(),
            messages = sampleMessages(),
            projectName = "Android App"
        )
        assertEquals("Kotlin Coroutines & Flow!", summary.title)
        assertEquals("Android App", summary.projectName)
        assertEquals(4, summary.messageCount)
        assertEquals(1, summary.userTurns)
        assertEquals(2, summary.assistantTurns)
        assertEquals(240, summary.totalInputTokens)
        assertEquals(140, summary.totalOutputTokens)
        assertEquals(550L, summary.averageLatencyMs)
        assertEquals(1, summary.codeBlockCount)
        assertEquals(listOf("gemini-2.5-pro"), summary.arenaWinnerModels)
        assertEquals(listOf("kotlin", "async"), summary.tags)
        assertTrue(summary.topicHighlight.contains("StateFlow"))
        assertTrue(summary.latestAssistantSnippet.contains("lifecycle-aware"))
    }

    @Test
    fun formatMarkdown_includesSummaryArenaWinnerSystemNoteAndAllThreadsTable() {
        val conv = sampleConversation()
        val msgs = sampleMessages()
        val otherSummary = ChatTranscriptExporter.buildThreadSummary(
            ConversationEntity(id = "conv_2", title = "SQL | Indexing"),
            listOf(MessageEntity(id = "x1", conversationId = "conv_2", role = "user", content = "Explain FTS4"))
        )
        val md = ChatTranscriptExporter.formatMarkdown(
            conversation = conv,
            messages = msgs,
            projectName = "Android App",
            options = ChatExportOptions(includeAllThreadSummaries = true),
            allThreadSummaries = listOf(
                ChatTranscriptExporter.buildThreadSummary(conv, msgs, "Android App"),
                otherSummary
            ),
            exportedAtMs = 1_767_000_700_000L
        )
        assertTrue(md.contains("# Kotlin Coroutines & Flow!"))
        assertTrue(md.contains("## Thread Summary"))
        assertTrue(md.contains("| Tokens | 380 total (240 in / 140 out) |"))
        assertTrue(md.contains("### Arena Comparison (2 models)"))
        assertTrue(md.contains("#### gemini-2.5-pro [WINNER]"))
        assertTrue(md.contains("> *System:* Thread pinned by user."))
        assertTrue(md.contains("## All Thread Summaries (2)"))
        assertTrue(md.contains("SQL \\| Indexing"))
    }

    @Test
    fun formatJson_emitsStructuredPayloadAndRespectsOptionToggles() {
        val conv = sampleConversation()
        val msgs = sampleMessages()
        val summary = ChatTranscriptExporter.buildThreadSummary(conv, msgs, "Android App")

        val fullJson = ChatTranscriptExporter.formatJson(
            conversation = conv,
            messages = msgs,
            projectName = "Android App",
            options = ChatExportOptions(includeAllThreadSummaries = true),
            allThreadSummaries = listOf(summary),
            exportedAtMs = 1_767_000_700_000L
        )
        val root = JSONObject(fullJson)
        assertEquals("arena_studio_chat_export", root.getString("format"))
        assertEquals(1, root.getInt("schemaVersion"))
        assertEquals("Kotlin Coroutines & Flow!", root.getJSONObject("conversation").getString("title"))
        assertEquals(380, root.getJSONObject("threadSummary").getInt("totalTokens"))
        assertEquals(4, root.getJSONArray("messages").length())
        assertEquals(1, root.getJSONArray("allThreadSummaries").length())
        assertEquals("WINNER", root.getJSONArray("messages").getJSONObject(1).getString("arenaVote"))

        val minimalJson = ChatTranscriptExporter.formatJson(
            conversation = conv,
            messages = msgs,
            options = ChatExportOptions(
                includeThreadSummary = false,
                includeAllThreadSummaries = false,
                includeMetadata = false,
                includeTokenMetrics = false,
                includeAttachments = false,
                includeArenaVotes = false
            )
        )
        val minRoot = JSONObject(minimalJson)
        assertFalse(minRoot.has("threadSummary"))
        assertFalse(minRoot.has("allThreadSummaries"))
        assertFalse(minRoot.getJSONArray("messages").getJSONObject(1).has("inputTokens"))
        assertFalse(minRoot.getJSONArray("messages").getJSONObject(1).has("arenaVote"))
    }

    @Test
    fun buildBundle_populatesMetadataAndByteSize() {
        val bundle = ChatTranscriptExporter.buildBundle(
            conversation = sampleConversation(),
            messages = sampleMessages(),
            format = ChatExportFormat.MARKDOWN,
            options = ChatExportOptions(),
            projectName = "Android App"
        )
        assertEquals("text/markdown", bundle.mimeType)
        assertEquals(4, bundle.messageCount)
        assertEquals(1, bundle.threadSummaryCount)
        assertEquals(bundle.content.toByteArray(Charsets.UTF_8).size, bundle.sizeBytes)
    }
}
