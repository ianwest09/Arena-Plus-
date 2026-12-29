package com.example.domain

import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class ChatExportFormat(
    val label: String,
    val extension: String,
    val mimeType: String
) {
    MARKDOWN("Markdown", "md", "text/markdown"),
    JSON("JSON", "json", "application/json")
}

data class ChatExportOptions(
    val includeThreadSummary: Boolean = true,
    val includeAllThreadSummaries: Boolean = false,
    val includeMetadata: Boolean = true,
    val includeTokenMetrics: Boolean = true,
    val includeAttachments: Boolean = true,
    val includeArenaVotes: Boolean = true
)

data class ThreadSummary(
    val conversationId: String,
    val title: String,
    val projectName: String?,
    val modelLabel: String,
    val isPrivate: Boolean,
    val isPinned: Boolean,
    val isArchived: Boolean,
    val messageCount: Int,
    val userTurns: Int,
    val assistantTurns: Int,
    val totalInputTokens: Int,
    val totalOutputTokens: Int,
    val averageLatencyMs: Long,
    val codeBlockCount: Int,
    val arenaWinnerModels: List<String>,
    val tags: List<String>,
    val createdAt: Long,
    val updatedAt: Long,
    val topicHighlight: String,
    val latestAssistantSnippet: String
)

data class ChatExportBundle(
    val fileName: String,
    val mimeType: String,
    val format: ChatExportFormat,
    val content: String,
    val messageCount: Int,
    val threadSummaryCount: Int,
    val sizeBytes: Int
)

/**
 * Offline-capable formatter for exporting Arena Studio chat history and structured
 * thread summaries to Markdown (.md) or pretty-printed JSON (.json).
 */
object ChatTranscriptExporter {

    private const val MAX_SLUG_LENGTH = 36
    private const val MAX_HIGHLIGHT_LENGTH = 180
    private val CODE_FENCE_REGEX = Regex("```[a-zA-Z0-9_+-]*")

    fun suggestFileName(
        title: String,
        format: ChatExportFormat,
        timestampMs: Long = System.currentTimeMillis()
    ): String {
        val slug = title
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(MAX_SLUG_LENGTH)
            .ifBlank { "chat" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date(timestampMs))
        return "arena_${slug}_${stamp}.${format.extension}"
    }

    fun buildThreadSummary(
        conversation: ConversationEntity,
        messages: List<MessageEntity>,
        projectName: String? = null
    ): ThreadSummary {
        val active = messages.filter { it.isActive }
        val userMsgs = active.filter { it.role == "user" }
        val assistantMsgs = active.filter { it.role == "assistant" }

        val totalInput = active.sumOf { it.inputTokens.coerceAtLeast(0) }
        val totalOutput = active.sumOf { it.outputTokens.coerceAtLeast(0) }
        val latencies = assistantMsgs.map { it.latencyMs }.filter { it > 0L }
        val avgLatency = if (latencies.isNotEmpty()) latencies.average().toLong() else 0L

        val codeBlockCount = assistantMsgs.sumOf { msg ->
            CODE_FENCE_REGEX.findAll(msg.content).count() / 2
        }

        val winnerModels = assistantMsgs
            .filter { it.arenaVote == "WINNER" }
            .map { it.modelId.ifBlank { it.providerName.ifBlank { "Assistant" } } }
            .distinct()

        val firstPrompt = userMsgs.firstOrNull()?.content.orEmpty()
        val lastAssistant = assistantMsgs
            .lastOrNull { it.content.isNotBlank() && it.status != "ERROR" }
            ?.content
            .orEmpty()

        val tags = conversation.tagsCsv
            .split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }

        val modelLabel = conversation.modelId?.takeIf { it.isNotBlank() }
            ?: assistantMsgs.lastOrNull()?.modelId?.takeIf { it.isNotBlank() }
            ?: "Not specified"

        return ThreadSummary(
            conversationId = conversation.id,
            title = conversation.title.ifBlank { "Untitled Chat" },
            projectName = projectName?.takeIf { it.isNotBlank() },
            modelLabel = modelLabel,
            isPrivate = conversation.isPrivate,
            isPinned = conversation.isPinned,
            isArchived = conversation.isArchived,
            messageCount = active.size,
            userTurns = userMsgs.size,
            assistantTurns = assistantMsgs.size,
            totalInputTokens = totalInput,
            totalOutputTokens = totalOutput,
            averageLatencyMs = avgLatency,
            codeBlockCount = codeBlockCount,
            arenaWinnerModels = winnerModels,
            tags = tags,
            createdAt = conversation.createdAt,
            updatedAt = maxOf(conversation.updatedAt, active.maxOfOrNull { it.createdAt } ?: 0L),
            topicHighlight = condenseSnippet(firstPrompt),
            latestAssistantSnippet = condenseSnippet(stripMarkdownNoise(lastAssistant))
        )
    }

    fun formatMarkdown(
        conversation: ConversationEntity,
        messages: List<MessageEntity>,
        projectName: String? = null,
        options: ChatExportOptions = ChatExportOptions(),
        allThreadSummaries: List<ThreadSummary> = emptyList(),
        exportedAtMs: Long = System.currentTimeMillis()
    ): String = buildString {
        val active = messages.filter { it.isActive }
        val summary = buildThreadSummary(conversation, active, projectName)

        appendLine("# ${summary.title}")
        appendLine()

        if (options.includeMetadata) {
            appendLine("> **Exported from Arena Studio** on ${formatHumanTimestamp(exportedAtMs)}")
            appendLine()
            val metaItems = buildList {
                add("**Model:** `${summary.modelLabel}`")
                summary.projectName?.let { add("**Project:** $it") }
                if (summary.isPrivate) add("**Privacy:** Private isolated thread")
                if (summary.isPinned) add("**Status:** Pinned")
                if (summary.tags.isNotEmpty()) add("**Tags:** ${summary.tags.joinToString(", ") { "`$it`" }}")
                add("**Created:** ${formatHumanTimestamp(summary.createdAt)}")
                add("**Updated:** ${formatHumanTimestamp(summary.updatedAt)}")
            }
            metaItems.forEach { appendLine("- $it") }
            appendLine()
        }

        if (options.includeThreadSummary) {
            appendLine("## Thread Summary")
            appendLine()
            appendLine("| Metric | Value |")
            appendLine("| :--- | :--- |")
            appendLine("| Messages | ${summary.messageCount} (${summary.userTurns} user / ${summary.assistantTurns} assistant) |")
            if (options.includeTokenMetrics) {
                val totalTok = summary.totalInputTokens + summary.totalOutputTokens
                appendLine("| Tokens | $totalTok total (${summary.totalInputTokens} in / ${summary.totalOutputTokens} out) |")
                if (summary.averageLatencyMs > 0L) {
                    appendLine("| Avg Latency | ${summary.averageLatencyMs} ms |")
                }
            }
            if (summary.codeBlockCount > 0) {
                appendLine("| Code Blocks | ${summary.codeBlockCount} |")
            }
            if (options.includeArenaVotes && summary.arenaWinnerModels.isNotEmpty()) {
                appendLine("| Arena Winners | ${summary.arenaWinnerModels.joinToString(", ")} |")
            }
            appendLine()

            if (summary.topicHighlight.isNotBlank()) {
                appendLine("**Opening Prompt:** ${summary.topicHighlight}")
                appendLine()
            }
            if (summary.latestAssistantSnippet.isNotBlank()) {
                appendLine("**Latest Takeaway:** ${summary.latestAssistantSnippet}")
                appendLine()
            }
        }

        appendLine("---")
        appendLine()
        appendLine("## Conversation Transcript")
        appendLine()

        if (active.isEmpty()) {
            appendLine("_No messages recorded in this thread yet._")
            appendLine()
        } else {
            val seenGroups = mutableSetOf<String>()
            for (msg in active) {
                val groupId = msg.arenaGroupId
                if (groupId != null) {
                    if (!seenGroups.add(groupId)) continue
                    val contenders = active.filter { it.arenaGroupId == groupId }
                        .sortedBy { it.arenaSlotIndex }
                    appendLine("### Arena Comparison (${contenders.size} models)")
                    appendLine()
                    contenders.forEach { contender ->
                        val winnerBadge = if (options.includeArenaVotes && contender.arenaVote == "WINNER") {
                            " [WINNER]"
                        } else ""
                        val modelTitle = contender.modelId.ifBlank { contender.providerName.ifBlank { "Assistant" } }
                        appendLine("#### $modelTitle$winnerBadge")
                        appendMessageMetaLine(contender, options)
                        appendLine(contender.content.trimEnd())
                        appendLine()
                    }
                    appendLine("---")
                    appendLine()
                } else if (msg.role == "system") {
                    appendLine("> *System:* ${msg.content.trim()}")
                    appendLine()
                } else {
                    val heading = when (msg.role) {
                        "user" -> "### You"
                        else -> "### ${msg.modelId.ifBlank { msg.providerName.ifBlank { "Assistant" } }}"
                    }
                    appendLine(heading)
                    appendMessageMetaLine(msg, options)
                    if (options.includeAttachments && msg.attachmentsSummary.isNotBlank()) {
                        appendLine("_Attachments: ${msg.attachmentsSummary}_")
                        appendLine()
                    }
                    appendLine(msg.content.trimEnd())
                    appendLine()
                }
            }
        }

        if (options.includeAllThreadSummaries && allThreadSummaries.isNotEmpty()) {
            appendLine("---")
            appendLine()
            appendLine("## All Thread Summaries (${allThreadSummaries.size})")
            appendLine()
            appendLine("| Thread | Model | Messages | Tokens | Updated | Opening Topic |")
            appendLine("| :--- | :--- | ---: | ---: | :--- | :--- |")
            allThreadSummaries.forEach { ts ->
                val totalTok = ts.totalInputTokens + ts.totalOutputTokens
                val safeTitle = escapeMdCell(ts.title)
                val safeModel = escapeMdCell(ts.modelLabel)
                val safeTopic = escapeMdCell(ts.topicHighlight.ifBlank { "—" })
                val updated = formatShortDate(ts.updatedAt)
                appendLine("| $safeTitle | $safeModel | ${ts.messageCount} | $totalTok | $updated | $safeTopic |")
            }
            appendLine()
        }
    }.trimEnd() + "\n"

    private fun StringBuilder.appendMessageMetaLine(
        msg: MessageEntity,
        options: ChatExportOptions
    ) {
        val parts = buildList {
            if (options.includeMetadata) {
                if (msg.providerName.isNotBlank() && msg.role != "user") add(msg.providerName)
                add(formatHumanTimestamp(msg.createdAt))
            }
            if (options.includeTokenMetrics && msg.role == "assistant") {
                val total = msg.inputTokens + msg.outputTokens
                if (total > 0) add("$total tokens (${msg.inputTokens}/${msg.outputTokens})")
                if (msg.latencyMs > 0L) add("${msg.latencyMs} ms")
            }
            if (msg.status == "ERROR") add("status: ERROR")
            else if (msg.status == "QUEUED") add("status: QUEUED")
        }
        if (parts.isNotEmpty()) {
            appendLine("*${parts.joinToString(" • ")}*")
            appendLine()
        }
    }

    fun formatJson(
        conversation: ConversationEntity,
        messages: List<MessageEntity>,
        projectName: String? = null,
        options: ChatExportOptions = ChatExportOptions(),
        allThreadSummaries: List<ThreadSummary> = emptyList(),
        exportedAtMs: Long = System.currentTimeMillis()
    ): String {
        val active = messages.filter { it.isActive }
        val summary = buildThreadSummary(conversation, active, projectName)

        val root = JSONObject().apply {
            put("app", "Arena Studio")
            put("format", "arena_studio_chat_export")
            put("schemaVersion", 1)
            put("exportedAt", exportedAtMs)
            put("exportedAtIso", formatIsoUtc(exportedAtMs))
            put("conversation", JSONObject().apply {
                put("id", summary.conversationId)
                put("title", summary.title)
                if (options.includeMetadata) {
                    put("projectId", conversation.projectId ?: JSONObject.NULL)
                    put("projectName", summary.projectName ?: JSONObject.NULL)
                    put("providerId", conversation.providerId ?: JSONObject.NULL)
                    put("modelId", summary.modelLabel)
                    put("tags", JSONArray(summary.tags))
                    put("isPrivate", summary.isPrivate)
                    put("isPinned", summary.isPinned)
                    put("isArchived", summary.isArchived)
                    put("createdAt", summary.createdAt)
                    put("createdAtIso", formatIsoUtc(summary.createdAt))
                    put("updatedAt", summary.updatedAt)
                    put("updatedAtIso", formatIsoUtc(summary.updatedAt))
                }
            })

            if (options.includeThreadSummary) {
                put("threadSummary", summary.toJsonObject(options.includeTokenMetrics, options.includeArenaVotes))
            }

            put("messages", JSONArray().apply {
                active.forEach { m ->
                    put(JSONObject().apply {
                        put("id", m.id)
                        put("role", m.role)
                        put("content", m.content)
                        if (options.includeMetadata) {
                            put("providerName", m.providerName)
                            put("modelId", m.modelId)
                            put("status", m.status)
                            put("createdAt", m.createdAt)
                            put("createdAtIso", formatIsoUtc(m.createdAt))
                        }
                        if (options.includeAttachments && m.attachmentsSummary.isNotBlank()) {
                            put("attachmentsSummary", m.attachmentsSummary)
                        }
                        if (options.includeTokenMetrics && m.role == "assistant") {
                            put("inputTokens", m.inputTokens)
                            put("outputTokens", m.outputTokens)
                            put("totalTokens", m.inputTokens + m.outputTokens)
                            put("latencyMs", m.latencyMs)
                        }
                        if (options.includeArenaVotes && !m.arenaGroupId.isNullOrBlank()) {
                            put("arenaGroupId", m.arenaGroupId)
                            put("arenaSlotIndex", m.arenaSlotIndex)
                            put("arenaVote", m.arenaVote)
                        }
                    })
                }
            })

            if (options.includeAllThreadSummaries) {
                put("allThreadSummaries", JSONArray().apply {
                    allThreadSummaries.forEach { ts ->
                        put(ts.toJsonObject(options.includeTokenMetrics, options.includeArenaVotes))
                    }
                })
            }
        }
        return root.toString(2) + "\n"
    }

    private fun ThreadSummary.toJsonObject(
        includeTokens: Boolean,
        includeArenaVotes: Boolean
    ): JSONObject = JSONObject().apply {
        put("conversationId", conversationId)
        put("title", title)
        put("projectName", projectName ?: JSONObject.NULL)
        put("modelLabel", modelLabel)
        put("isPrivate", isPrivate)
        put("isPinned", isPinned)
        put("isArchived", isArchived)
        put("messageCount", messageCount)
        put("userTurns", userTurns)
        put("assistantTurns", assistantTurns)
        put("codeBlockCount", codeBlockCount)
        if (includeTokens) {
            put("totalInputTokens", totalInputTokens)
            put("totalOutputTokens", totalOutputTokens)
            put("totalTokens", totalInputTokens + totalOutputTokens)
            put("averageLatencyMs", averageLatencyMs)
        }
        if (includeArenaVotes) {
            put("arenaWinnerModels", JSONArray(arenaWinnerModels))
        }
        put("tags", JSONArray(tags))
        put("topicHighlight", topicHighlight)
        put("latestAssistantSnippet", latestAssistantSnippet)
        put("createdAt", createdAt)
        put("updatedAt", updatedAt)
        put("updatedAtIso", formatIsoUtc(updatedAt))
    }

    fun buildBundle(
        conversation: ConversationEntity,
        messages: List<MessageEntity>,
        format: ChatExportFormat,
        options: ChatExportOptions,
        projectName: String? = null,
        allThreadSummaries: List<ThreadSummary> = emptyList(),
        exportedAtMs: Long = System.currentTimeMillis()
    ): ChatExportBundle {
        val content = when (format) {
            ChatExportFormat.MARKDOWN -> formatMarkdown(
                conversation = conversation,
                messages = messages,
                projectName = projectName,
                options = options,
                allThreadSummaries = allThreadSummaries,
                exportedAtMs = exportedAtMs
            )
            ChatExportFormat.JSON -> formatJson(
                conversation = conversation,
                messages = messages,
                projectName = projectName,
                options = options,
                allThreadSummaries = allThreadSummaries,
                exportedAtMs = exportedAtMs
            )
        }
        return ChatExportBundle(
            fileName = suggestFileName(conversation.title, format, exportedAtMs),
            mimeType = format.mimeType,
            format = format,
            content = content,
            messageCount = messages.count { it.isActive },
            threadSummaryCount = if (options.includeAllThreadSummaries) allThreadSummaries.size else 1,
            sizeBytes = content.toByteArray(Charsets.UTF_8).size
        )
    }

    private fun stripMarkdownNoise(text: String): String {
        if (text.isBlank()) return ""
        return text
            .replace(Regex("```[\\s\\S]*?```"), "[code snippet]")
            .replace(Regex("`([^`]*)`"), "$1")
            .replace(Regex("\\*\\*([^*]*)\\*\\*"), "$1")
            .replace(Regex("#+\\s+"), "")
    }

    private fun condenseSnippet(text: String): String {
        val singleLine = text.replace(Regex("\\s+"), " ").trim()
        return if (singleLine.length <= MAX_HIGHLIGHT_LENGTH) singleLine
        else singleLine.take(MAX_HIGHLIGHT_LENGTH - 1).trimEnd() + "…"
    }

    private fun escapeMdCell(value: String): String =
        value.replace("|", "\\|").replace("\n", " ").trim()

    private fun formatHumanTimestamp(ts: Long): String {
        if (ts <= 0L) return "Unknown"
        return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(ts))
    }

    private fun formatShortDate(ts: Long): String {
        if (ts <= 0L) return "—"
        return SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(ts))
    }

    private fun formatIsoUtc(ts: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date(ts))
    }
}
