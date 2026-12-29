package com.example.domain

import com.example.data.local.ArenaRepository
import com.example.network.ChatPayloadMessage
import com.example.network.ResearchSource
import com.example.network.WebResearchClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.util.UUID

enum class AgentToolType(val wireName: String, val badgeLabel: String) {
    WEB_SEARCH("web_search", "WEB"),
    FETCH_URL("fetch_url", "URL"),
    DOC_SEARCH("doc_search", "DOCS"),
    READ_DOC("read_doc", "READ"),
    SYNTHESIZE("synthesize", "SYNTH");

    companion object {
        fun fromWire(raw: String): AgentToolType {
            return when (raw.trim().lowercase()) {
                "web_search", "web", "search" -> WEB_SEARCH
                "fetch_url", "url", "fetch" -> FETCH_URL
                "doc_search", "docs", "document_search", "documents" -> DOC_SEARCH
                "read_doc", "read_document", "read" -> READ_DOC
                "synthesize", "report", "summary" -> SYNTHESIZE
                else -> WEB_SEARCH
            }
        }
    }
}

enum class AgentStepStatus {
    PENDING,
    AWAITING_APPROVAL,
    RUNNING,
    COMPLETED,
    FAILED,
    SKIPPED
}

enum class AgentRunStatus {
    IDLE,
    PLANNING,
    RUNNING,
    PAUSED_APPROVAL,
    SYNTHESIZING,
    COMPLETED,
    CANCELLED,
    FAILED
}

data class AgentTaskStep(
    val index: Int,
    val tool: AgentToolType,
    val input: String,
    val reason: String,
    val status: AgentStepStatus = AgentStepStatus.PENDING,
    val observation: String = "",
    val citationCount: Int = 0,
    val durationMs: Long = 0L,
    val error: String? = null
)

data class AgentTaskRun(
    val id: String,
    val goal: String,
    val agentId: String,
    val agentName: String,
    val backendLabel: String,
    val modelId: String,
    val status: AgentRunStatus,
    val steps: List<AgentTaskStep>,
    val sources: List<ResearchSource> = emptyList(),
    val matchedDocTitles: List<String> = emptyList(),
    val finalReport: String = "",
    val errorMessage: String? = null,
    val startedAt: Long,
    val completedAt: Long? = null,
    val totalTokensEstimate: Int = 0,
    val savedToResearch: Boolean = false
)

data class AgentPlanStep(
    val tool: AgentToolType,
    val input: String,
    val reason: String
)

data class AgentFollowUpDecision(
    val shouldContinue: Boolean,
    val nextStep: AgentPlanStep? = null,
    val rationale: String = ""
)

data class AgentToolOutcome(
    val success: Boolean,
    val observation: String,
    val sources: List<ResearchSource> = emptyList(),
    val matchedDocTitles: List<String> = emptyList(),
    val error: String? = null
)

data class LlmCompletionOutcome(
    val success: Boolean,
    val text: String = "",
    val tokensUsed: Int = 0,
    val resolvedBackendLabel: String = "",
    val resolvedModelId: String = "",
    val errorMessage: String? = null
)

interface AgentToolExecutor {
    suspend fun execute(tool: AgentToolType, input: String): AgentToolOutcome
}

class DefaultAgentToolExecutor(
    private val webResearch: WebResearchClient,
    private val repository: ArenaRepository
) : AgentToolExecutor {

    override suspend fun execute(tool: AgentToolType, input: String): AgentToolOutcome {
        val cleanInput = input.trim()
        if (cleanInput.isBlank()) {
            return AgentToolOutcome(false, "", error = "Tool input cannot be empty.")
        }
        return when (tool) {
            AgentToolType.WEB_SEARCH -> {
                val res = webResearch.searchPublicSources(cleanInput)
                if (res.success) {
                    val obs = res.sources.joinToString("\n") { s ->
                        "• ${s.title} (${s.publishedDate})\n  URL: ${s.url}\n  ${s.snippet}"
                    }.ifBlank { res.rawSummary }
                    AgentToolOutcome(
                        success = true,
                        observation = obs.take(3000),
                        sources = res.sources
                    )
                } else {
                    AgentToolOutcome(
                        success = false,
                        observation = res.errorMessage,
                        error = res.errorMessage
                    )
                }
            }
            AgentToolType.FETCH_URL -> {
                val lower = cleanInput.lowercase()
                if (!lower.startsWith("https://") && !lower.startsWith("http://")) {
                    return AgentToolOutcome(
                        success = false,
                        observation = "Skipped non-HTTP(S) URL: $cleanInput",
                        error = "Only http:// and https:// URLs are permitted."
                    )
                }
                val res = webResearch.fetchUrlAsSource(cleanInput)
                if (res.success) {
                    val obs = res.sources.firstOrNull()?.let { s ->
                        "Title: ${s.title}\nURL: ${s.url}\n${res.rawSummary}"
                    } ?: res.rawSummary
                    AgentToolOutcome(
                        success = true,
                        observation = obs.take(3000),
                        sources = res.sources
                    )
                } else {
                    AgentToolOutcome(
                        success = false,
                        observation = res.errorMessage,
                        error = res.errorMessage
                    )
                }
            }
            AgentToolType.DOC_SEARCH -> {
                val matches = repository.searchDocumentsOffline(rawQuery = cleanInput)
                    .take(5)
                if (matches.isEmpty()) {
                    AgentToolOutcome(
                        success = true,
                        observation = "No imported local documents matched \"$cleanInput\"."
                    )
                } else {
                    val obs = matches.joinToString("\n\n") { m ->
                        "[${m.document.fileExtension.uppercase()}] ${m.document.title}\nSnippet: ${m.snippet}"
                    }
                    AgentToolOutcome(
                        success = true,
                        observation = obs.take(3000),
                        matchedDocTitles = matches.map { it.document.title }.distinct()
                    )
                }
            }
            AgentToolType.READ_DOC -> {
                val allDocs = repository.db.documentDao().getAll()
                val doc = allDocs.firstOrNull {
                    it.id.equals(cleanInput, ignoreCase = true) ||
                        it.title.equals(cleanInput, ignoreCase = true) ||
                        it.title.contains(cleanInput, ignoreCase = true)
                }
                if (doc == null) {
                    AgentToolOutcome(
                        success = false,
                        observation = "No local document found matching \"$cleanInput\".",
                        error = "Document not found."
                    )
                } else {
                    val content = doc.extractedText.ifBlank { doc.summary }.take(2800)
                    AgentToolOutcome(
                        success = true,
                        observation = "Document: ${doc.title} (${doc.fileExtension.uppercase()})\n$content",
                        matchedDocTitles = listOf(doc.title)
                    )
                }
            }
            AgentToolType.SYNTHESIZE -> {
                AgentToolOutcome(true, "Ready to synthesize gathered evidence.")
            }
        }
    }
}

internal fun stripJsonCodeFence(raw: String): String {
    val trimmed = raw.trim()
    val fenceMatch = Regex("```(?:json)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE).find(trimmed)
    if (fenceMatch != null) {
        return fenceMatch.groupValues[1].trim()
    }
    val start = trimmed.indexOf('{')
    val end = trimmed.lastIndexOf('}')
    return if (start >= 0 && end > start) {
        trimmed.substring(start, end + 1).trim()
    } else {
        trimmed
    }
}

internal fun parseAgentPlanJson(
    raw: String,
    goal: String,
    allowWeb: Boolean,
    allowDocs: Boolean,
    maxSteps: Int
): List<AgentPlanStep> {
    val allowedLimit = maxSteps.coerceIn(2, 8)
    val parsedSteps = mutableListOf<AgentPlanStep>()
    runCatching {
        val json = JSONObject(stripJsonCodeFence(raw))
        val arr = json.optJSONArray("steps")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val tool = AgentToolType.fromWire(item.optString("action").ifBlank { item.optString("tool") })
                if (tool == AgentToolType.SYNTHESIZE) continue
                if (!allowWeb && (tool == AgentToolType.WEB_SEARCH || tool == AgentToolType.FETCH_URL)) continue
                if (!allowDocs && (tool == AgentToolType.DOC_SEARCH || tool == AgentToolType.READ_DOC)) continue
                val input = item.optString("input").ifBlank { item.optString("query") }.trim()
                val reason = item.optString("reason").ifBlank { "Gather relevant evidence." }.trim()
                if (input.isNotBlank()) {
                    parsedSteps.add(AgentPlanStep(tool, input, reason))
                }
            }
        }
    }

    if (parsedSteps.isNotEmpty()) {
        return parsedSteps.take(allowedLimit)
    }

    // Deterministic fallback plan if LLM output is plain text or malformed JSON
    val fallback = mutableListOf<AgentPlanStep>()
    val cleanGoal = goal.trim()
    if (allowDocs) {
        fallback.add(
            AgentPlanStep(
                tool = AgentToolType.DOC_SEARCH,
                input = cleanGoal.take(80),
                reason = "Search imported PDF, TXT, and Markdown documents first."
            )
        )
    }
    if (allowWeb) {
        val isUrl = cleanGoal.startsWith("http://", ignoreCase = true) ||
            cleanGoal.startsWith("https://", ignoreCase = true)
        fallback.add(
            AgentPlanStep(
                tool = if (isUrl) AgentToolType.FETCH_URL else AgentToolType.WEB_SEARCH,
                input = cleanGoal.take(100),
                reason = "Gather cited public web sources for the goal."
            )
        )
    }
    return fallback.take(allowedLimit)
}

internal fun parseAgentDecisionJson(
    raw: String,
    allowWeb: Boolean,
    allowDocs: Boolean
): AgentFollowUpDecision {
    return runCatching {
        val obj = JSONObject(stripJsonCodeFence(raw))
        val shouldContinue = obj.optBoolean("continue", false)
        val rationale = obj.optString("rationale").trim()
        if (!shouldContinue) {
            return@runCatching AgentFollowUpDecision(false, null, rationale)
        }
        val tool = AgentToolType.fromWire(obj.optString("action").ifBlank { obj.optString("tool") })
        val input = obj.optString("input").ifBlank { obj.optString("query") }.trim()
        val allowed = when (tool) {
            AgentToolType.WEB_SEARCH, AgentToolType.FETCH_URL -> allowWeb
            AgentToolType.DOC_SEARCH, AgentToolType.READ_DOC -> allowDocs
            AgentToolType.SYNTHESIZE -> false
        }
        if (!allowed || input.isBlank()) {
            AgentFollowUpDecision(false, null, rationale)
        } else {
            AgentFollowUpDecision(
                shouldContinue = true,
                nextStep = AgentPlanStep(tool, input, rationale.ifBlank { "Follow up on previous findings." }),
                rationale = rationale
            )
        }
    }.getOrDefault(AgentFollowUpDecision(false, null, ""))
}

class AutonomousAgentRunner(
    private val toolExecutor: AgentToolExecutor
) {
    suspend fun runTask(
        goal: String,
        agentId: String,
        agentName: String,
        agentInstructions: String,
        backendLabel: String,
        modelId: String,
        allowWeb: Boolean,
        allowDocs: Boolean,
        maxSteps: Int,
        requireApproval: Boolean,
        llmComplete: suspend (List<ChatPayloadMessage>) -> LlmCompletionOutcome,
        onRequestApproval: suspend (AgentTaskStep) -> Boolean,
        onProgress: (AgentTaskRun) -> Unit
    ): AgentTaskRun {
        val cappedSteps = maxSteps.coerceIn(2, 8)
        val startedAt = System.currentTimeMillis()
        var currentRun = AgentTaskRun(
            id = "run_${UUID.randomUUID()}",
            goal = goal.trim(),
            agentId = agentId,
            agentName = agentName,
            backendLabel = backendLabel,
            modelId = modelId,
            status = AgentRunStatus.PLANNING,
            steps = emptyList(),
            startedAt = startedAt
        )
        onProgress(currentRun)

        if (!allowWeb && !allowDocs) {
            val failed = currentRun.copy(
                status = AgentRunStatus.FAILED,
                errorMessage = "Enable at least one tool (Web Search or Local Docs).",
                completedAt = System.currentTimeMillis()
            )
            onProgress(failed)
            return failed
        }

        val collectedSources = mutableListOf<ResearchSource>()
        val collectedDocTitles = mutableSetOf<String>()
        val observationsLog = mutableListOf<String>()
        var totalTokens = 0

        try {
            currentCoroutineContext().ensureActive()

            // Phase 1: Ask routed LLM for a concrete multi-step plan
            val allowedToolsList = buildList {
                if (allowWeb) {
                    add("web_search (input: concise search query)")
                    add("fetch_url (input: full https:// URL)")
                }
                if (allowDocs) {
                    add("doc_search (input: keywords for offline FTS4 document search)")
                    add("read_doc (input: exact document title or ID)")
                }
            }.joinToString("; ")

            val planMessages = listOf(
                ChatPayloadMessage(
                    "system",
                    "You are an autonomous research planner. Respond ONLY with valid JSON: " +
                        "{\"steps\":[{\"action\":\"tool_name\",\"input\":\"query or url\",\"reason\":\"why\"}]}. " +
                        "Allowed actions: $allowedToolsList. Output between 1 and ${(cappedSteps - 1).coerceAtLeast(1)} steps."
                ),
                ChatPayloadMessage(
                    "user",
                    "Research goal: ${goal.trim()}\nAgent focus: $agentName — ${agentInstructions.take(280)}"
                )
            )
            val planResult = llmComplete(planMessages)
            if (!planResult.success) {
                val failed = currentRun.copy(
                    status = AgentRunStatus.FAILED,
                    errorMessage = planResult.errorMessage ?: "Planning failed.",
                    completedAt = System.currentTimeMillis()
                )
                onProgress(failed)
                return failed
            }
            totalTokens += planResult.tokensUsed
            val resolvedBackend = planResult.resolvedBackendLabel.ifBlank { backendLabel }
            val resolvedModel = planResult.resolvedModelId.ifBlank { modelId }

            val planned = parseAgentPlanJson(
                raw = planResult.text,
                goal = goal,
                allowWeb = allowWeb,
                allowDocs = allowDocs,
                maxSteps = (cappedSteps - 1).coerceAtLeast(1)
            ).toMutableList()

            val steps = planned.mapIndexed { idx, p ->
                AgentTaskStep(
                    index = idx + 1,
                    tool = p.tool,
                    input = p.input,
                    reason = p.reason,
                    status = AgentStepStatus.PENDING
                )
            }.toMutableList()

            currentRun = currentRun.copy(
                backendLabel = resolvedBackend,
                modelId = resolvedModel,
                status = AgentRunStatus.RUNNING,
                steps = steps.toList(),
                totalTokensEstimate = totalTokens
            )
            onProgress(currentRun)

            // Phase 2: Execute planned + adaptive follow-up steps
            val executedSignatures = mutableSetOf<String>()
            var idx = 0
            while (idx < steps.size && idx < cappedSteps) {
                currentCoroutineContext().ensureActive()
                val step = steps[idx]

                if (requireApproval) {
                    val awaiting = step.copy(status = AgentStepStatus.AWAITING_APPROVAL)
                    steps[idx] = awaiting
                    currentRun = currentRun.copy(
                        status = AgentRunStatus.PAUSED_APPROVAL,
                        steps = steps.toList()
                    )
                    onProgress(currentRun)

                    val approved = onRequestApproval(awaiting)
                    currentCoroutineContext().ensureActive()
                    if (!approved) {
                        steps[idx] = awaiting.copy(
                            status = AgentStepStatus.SKIPPED,
                            observation = "Skipped by user."
                        )
                        currentRun = currentRun.copy(
                            status = AgentRunStatus.RUNNING,
                            steps = steps.toList()
                        )
                        onProgress(currentRun)
                        idx++
                        continue
                    }
                }

                val sig = "${step.tool.wireName}::${step.input.lowercase()}"
                if (!executedSignatures.add(sig)) {
                    steps[idx] = step.copy(
                        status = AgentStepStatus.SKIPPED,
                        observation = "Skipped duplicate step."
                    )
                    currentRun = currentRun.copy(steps = steps.toList())
                    onProgress(currentRun)
                    idx++
                    continue
                }

                val runningStep = step.copy(status = AgentStepStatus.RUNNING)
                steps[idx] = runningStep
                currentRun = currentRun.copy(
                    status = AgentRunStatus.RUNNING,
                    steps = steps.toList()
                )
                onProgress(currentRun)

                val stepStart = System.currentTimeMillis()
                val outcome = toolExecutor.execute(step.tool, step.input)
                val duration = System.currentTimeMillis() - stepStart

                if (outcome.sources.isNotEmpty()) {
                    outcome.sources.forEach { src ->
                        if (collectedSources.none { it.url == src.url }) {
                            collectedSources.add(src)
                        }
                    }
                }
                if (outcome.matchedDocTitles.isNotEmpty()) {
                    collectedDocTitles.addAll(outcome.matchedDocTitles)
                }

                val finishedStep = runningStep.copy(
                    status = if (outcome.success) AgentStepStatus.COMPLETED else AgentStepStatus.FAILED,
                    observation = outcome.observation,
                    citationCount = outcome.sources.size + outcome.matchedDocTitles.size,
                    durationMs = duration,
                    error = outcome.error
                )
                steps[idx] = finishedStep
                observationsLog.add(
                    "Step ${finishedStep.index} [${finishedStep.tool.wireName}: ${finishedStep.input}]\n${finishedStep.observation.take(1200)}"
                )

                currentRun = currentRun.copy(
                    steps = steps.toList(),
                    sources = collectedSources.toList(),
                    matchedDocTitles = collectedDocTitles.toList()
                )
                onProgress(currentRun)

                // Adaptive autonomous follow-up when planned queue finishes and step budget remains
                val remainingBudget = (cappedSteps - 1) - steps.size
                if (idx == steps.lastIndex && remainingBudget > 0) {
                    val reflectMessages = listOf(
                        ChatPayloadMessage(
                            "system",
                            "You are reviewing research progress. Respond ONLY with JSON: " +
                                "{\"continue\":true/false,\"action\":\"web_search|fetch_url|doc_search|read_doc\",\"input\":\"query or url\",\"rationale\":\"short reason\"}. " +
                                "Allowed actions: $allowedToolsList. Set continue=false when enough evidence is gathered."
                        ),
                        ChatPayloadMessage(
                            "user",
                            "Goal: ${goal.trim()}\nCollected findings:\n${observationsLog.joinToString("\n\n").take(3500)}"
                        )
                    )
                    val decisionResult = llmComplete(reflectMessages)
                    if (decisionResult.success) {
                        totalTokens += decisionResult.tokensUsed
                        val decision = parseAgentDecisionJson(decisionResult.text, allowWeb, allowDocs)
                        val next = decision.nextStep
                        if (decision.shouldContinue && next != null) {
                            val nextSig = "${next.tool.wireName}::${next.input.lowercase()}"
                            if (nextSig !in executedSignatures) {
                                steps.add(
                                    AgentTaskStep(
                                        index = steps.size + 1,
                                        tool = next.tool,
                                        input = next.input,
                                        reason = next.reason,
                                        status = AgentStepStatus.PENDING
                                    )
                                )
                                currentRun = currentRun.copy(
                                    steps = steps.toList(),
                                    totalTokensEstimate = totalTokens
                                )
                                onProgress(currentRun)
                            }
                        }
                    }
                }
                idx++
            }

            // Phase 3: Final synthesis report
            currentCoroutineContext().ensureActive()
            val synthStep = AgentTaskStep(
                index = steps.size + 1,
                tool = AgentToolType.SYNTHESIZE,
                input = "Synthesize cited report",
                reason = "Combine web findings and local document excerpts into a concise summary.",
                status = AgentStepStatus.RUNNING
            )
            steps.add(synthStep)
            currentRun = currentRun.copy(
                status = AgentRunStatus.SYNTHESIZING,
                steps = steps.toList()
            )
            onProgress(currentRun)

            val synthStart = System.currentTimeMillis()
            val evidenceText = if (observationsLog.isEmpty()) {
                "No external or document evidence was gathered (steps skipped or unavailable)."
            } else {
                observationsLog.joinToString("\n\n---\n\n").take(6500)
            }
            val synthMessages = listOf(
                ChatPayloadMessage(
                    "system",
                    "You are $agentName. ${agentInstructions.take(360)} " +
                        "Write a concise, well-structured Markdown research report using only the gathered evidence below. " +
                        "Cite URLs and local document titles inline, distinguish verified facts from gaps, and do not invent sources."
                ),
                ChatPayloadMessage(
                    "user",
                    "Task goal: ${goal.trim()}\n\nGathered evidence:\n$evidenceText"
                )
            )
            val synthResult = llmComplete(synthMessages)
            val synthDuration = System.currentTimeMillis() - synthStart
            totalTokens += synthResult.tokensUsed

            if (!synthResult.success) {
                steps[steps.lastIndex] = synthStep.copy(
                    status = AgentStepStatus.FAILED,
                    durationMs = synthDuration,
                    error = synthResult.errorMessage
                )
                val failed = currentRun.copy(
                    status = AgentRunStatus.FAILED,
                    steps = steps.toList(),
                    errorMessage = synthResult.errorMessage ?: "Synthesis failed.",
                    completedAt = System.currentTimeMillis(),
                    totalTokensEstimate = totalTokens
                )
                onProgress(failed)
                return failed
            }

            steps[steps.lastIndex] = synthStep.copy(
                status = AgentStepStatus.COMPLETED,
                observation = "Report generated (${synthResult.text.length} chars).",
                citationCount = collectedSources.size + collectedDocTitles.size,
                durationMs = synthDuration
            )

            val completed = currentRun.copy(
                status = AgentRunStatus.COMPLETED,
                steps = steps.toList(),
                sources = collectedSources.toList(),
                matchedDocTitles = collectedDocTitles.toList(),
                finalReport = synthResult.text.trim(),
                completedAt = System.currentTimeMillis(),
                totalTokensEstimate = totalTokens
            )
            onProgress(completed)
            return completed
        } catch (ce: CancellationException) {
            val cancelled = currentRun.copy(
                status = AgentRunStatus.CANCELLED,
                completedAt = System.currentTimeMillis(),
                errorMessage = "Run cancelled by user.",
                totalTokensEstimate = totalTokens
            )
            onProgress(cancelled)
            throw ce
        } catch (e: Exception) {
            val failed = currentRun.copy(
                status = AgentRunStatus.FAILED,
                errorMessage = e.message ?: "Autonomous task failed.",
                completedAt = System.currentTimeMillis(),
                totalTokensEstimate = totalTokens
            )
            onProgress(failed)
            return failed
        }
    }
}
