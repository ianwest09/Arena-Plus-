package com.example.domain

import com.example.network.ResearchSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AutonomousAgentRunnerTest {

    @Test
    fun parseAgentPlanJson_handlesFencedJsonAndRespectsToolPermissions() {
        val fenced = """
            Here is my plan:
            ```json
            {
              "steps": [
                {"action": "doc_search", "input": "cotton GSM", "reason": "Check local specs"},
                {"action": "web_search", "input": "cotton GSM standards", "reason": "Cross-check web"}
              ]
            }
            ```
        """.trimIndent()

        val both = parseAgentPlanJson(fenced, "cotton GSM", allowWeb = true, allowDocs = true, maxSteps = 4)
        assertEquals(2, both.size)
        assertEquals(AgentToolType.DOC_SEARCH, both[0].tool)
        assertEquals(AgentToolType.WEB_SEARCH, both[1].tool)

        val docsOnly = parseAgentPlanJson(fenced, "cotton GSM", allowWeb = false, allowDocs = true, maxSteps = 4)
        assertEquals(1, docsOnly.size)
        assertEquals(AgentToolType.DOC_SEARCH, docsOnly[0].tool)
    }

    @Test
    fun parseAgentPlanJson_fallsBackDeterministicallyOnMalformedText() {
        val fallback = parseAgentPlanJson(
            raw = "Not JSON at all!",
            goal = "Analyze supplier pricing",
            allowWeb = true,
            allowDocs = true,
            maxSteps = 4
        )
        assertEquals(2, fallback.size)
        assertEquals(AgentToolType.DOC_SEARCH, fallback[0].tool)
        assertEquals(AgentToolType.WEB_SEARCH, fallback[1].tool)
    }

    @Test
    fun parseAgentDecisionJson_validatesContinueFlagAndToolAllowed() {
        val stopDecision = parseAgentDecisionJson(
            """{"continue": false, "rationale": "Sufficient evidence"}""",
            allowWeb = true,
            allowDocs = true
        )
        assertFalse(stopDecision.shouldContinue)

        val blockedWeb = parseAgentDecisionJson(
            """{"continue": true, "action": "web_search", "input": "follow up", "rationale": "Need more"}""",
            allowWeb = false,
            allowDocs = true
        )
        assertFalse(blockedWeb.shouldContinue)

        val allowedDoc = parseAgentDecisionJson(
            """{"continue": true, "action": "read_doc", "input": "Spec.pdf", "rationale": "Read exact table"}""",
            allowWeb = false,
            allowDocs = true
        )
        assertTrue(allowedDoc.shouldContinue)
        assertEquals(AgentToolType.READ_DOC, allowedDoc.nextStep?.tool)
        assertEquals("Spec.pdf", allowedDoc.nextStep?.input)
    }

    @Test
    fun runTask_executesMultiStepWebAndDocsWithSynthesisAndCitations() = runBlocking {
        val executedTools = mutableListOf<Pair<AgentToolType, String>>()
        val fakeTools = object : AgentToolExecutor {
            override suspend fun execute(tool: AgentToolType, input: String): AgentToolOutcome {
                executedTools.add(tool to input)
                return when (tool) {
                    AgentToolType.DOC_SEARCH -> AgentToolOutcome(
                        success = true,
                        observation = "Found GSM 180 in supplier_sheet.pdf",
                        matchedDocTitles = listOf("supplier_sheet.pdf")
                    )
                    AgentToolType.WEB_SEARCH -> AgentToolOutcome(
                        success = true,
                        observation = "Standard tee GSM ranges 150-200.",
                        sources = listOf(
                            ResearchSource(
                                title = "Textile GSM Guide",
                                url = "https://example.org/gsm",
                                snippet = "Standard tee GSM ranges 150-200.",
                                publishedDate = "Updated 2026-01-01"
                            )
                        )
                    )
                    else -> AgentToolOutcome(true, "ok")
                }
            }
        }

        var llmCalls = 0
        val runner = AutonomousAgentRunner(fakeTools)
        val result = runner.runTask(
            goal = "Verify cotton GSM spec",
            agentId = "agent_research",
            agentName = "Research Agent",
            agentInstructions = "Cite facts.",
            backendLabel = "Anthropic Claude",
            modelId = "claude-sonnet-4-20250514",
            allowWeb = true,
            allowDocs = true,
            maxSteps = 5,
            requireApproval = false,
            llmComplete = {
                llmCalls++
                when (llmCalls) {
                    1 -> LlmCompletionOutcome(
                        success = true,
                        text = """{"steps":[{"action":"doc_search","input":"GSM","reason":"Local"},{"action":"web_search","input":"cotton GSM","reason":"Web"}]}""",
                        tokensUsed = 60
                    )
                    2 -> LlmCompletionOutcome(
                        success = true,
                        text = """{"continue":false,"rationale":"Both sources collected"}""",
                        tokensUsed = 30
                    )
                    else -> LlmCompletionOutcome(
                        success = true,
                        text = "Report: supplier_sheet.pdf lists 180 GSM, matching Textile GSM Guide (https://example.org/gsm).",
                        tokensUsed = 110
                    )
                }
            },
            onRequestApproval = { true },
            onProgress = {}
        )

        assertEquals(AgentRunStatus.COMPLETED, result.status)
        assertEquals(2, executedTools.size)
        assertEquals(1, result.sources.size)
        assertEquals(listOf("supplier_sheet.pdf"), result.matchedDocTitles)
        assertEquals(200, result.totalTokensEstimate)
        assertTrue(result.finalReport.contains("180 GSM"))
    }

    @Test
    fun runTask_honorsApprovalGateSkipAndPause() = runBlocking {
        var toolExecuted = false
        val fakeTools = object : AgentToolExecutor {
            override suspend fun execute(tool: AgentToolType, input: String): AgentToolOutcome {
                toolExecuted = true
                return AgentToolOutcome(true, "Should not execute when skipped")
            }
        }
        val statesSeen = mutableListOf<AgentRunStatus>()
        var llmCalls = 0
        val runner = AutonomousAgentRunner(fakeTools)

        val result = runner.runTask(
            goal = "Test approval gate",
            agentId = "agent_research",
            agentName = "Research Agent",
            agentInstructions = "Cite facts.",
            backendLabel = "Gemini",
            modelId = "gemini-4-hydrogen",
            allowWeb = true,
            allowDocs = false,
            maxSteps = 3,
            requireApproval = true,
            llmComplete = {
                llmCalls++
                when (llmCalls) {
                    1 -> LlmCompletionOutcome(true, """{"steps":[{"action":"web_search","input":"topic","reason":"Search"}]}""", 20)
                    2 -> LlmCompletionOutcome(true, """{"continue":false,"rationale":"Done"}""", 10)
                    else -> LlmCompletionOutcome(true, "Completed with skipped web step.", 20)
                }
            },
            onRequestApproval = { false }, // user skips step
            onProgress = { statesSeen.add(it.status) }
        )

        assertTrue(AgentRunStatus.PAUSED_APPROVAL in statesSeen)
        assertFalse(toolExecuted)
        assertEquals(AgentRunStatus.COMPLETED, result.status)
        assertEquals(AgentStepStatus.SKIPPED, result.steps.first().status)
    }

    @Test
    fun runTask_marksCancelledWhenCoroutineCancelled() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        var latestStatus = AgentRunStatus.IDLE
        val runner = AutonomousAgentRunner(object : AgentToolExecutor {
            override suspend fun execute(tool: AgentToolType, input: String): AgentToolOutcome {
                return AgentToolOutcome(true, "ok")
            }
        })

        var caughtCancel = false
        val job = launch {
            try {
                runner.runTask(
                    goal = "Cancel me",
                    agentId = "agent_research",
                    agentName = "Research Agent",
                    agentInstructions = "Cite.",
                    backendLabel = "OpenAI",
                    modelId = "gpt-4o-mini",
                    allowWeb = true,
                    allowDocs = false,
                    maxSteps = 3,
                    requireApproval = true,
                    llmComplete = {
                        LlmCompletionOutcome(true, """{"steps":[{"action":"web_search","input":"q","reason":"r"}]}""", 10)
                    },
                    onRequestApproval = {
                        gate.await()
                        true
                    },
                    onProgress = { latestStatus = it.status }
                )
            } catch (_: CancellationException) {
                caughtCancel = true
            }
        }

        // wait until approval pause is hit then cancel
        while (latestStatus != AgentRunStatus.PAUSED_APPROVAL) {
            kotlinx.coroutines.yield()
        }
        job.cancel()
        job.join()

        assertTrue(caughtCancel)
        assertEquals(AgentRunStatus.CANCELLED, latestStatus)
    }
}
