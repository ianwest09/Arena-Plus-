package com.example.domain

import com.example.data.local.MessageEntity
import com.example.data.local.ProviderEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class TokenCostEngineTest {

    @Test
    fun classifyBackendFamily_detectsGeminiOpenAiAnthropicAndOther() {
        assertEquals(
            BackendFamily.GEMINI,
            TokenCostEngine.classifyBackendFamily("FIREBASE_AI_LOGIC", "Gemini Cloud", "gemini-3.5-flash-lite")
        )
        assertEquals(
            BackendFamily.GEMINI,
            TokenCostEngine.classifyBackendFamily("OPENAI_COMPATIBLE", "OpenRouter", "google/gemini-2.5-pro")
        )
        assertEquals(
            BackendFamily.ANTHROPIC,
            TokenCostEngine.classifyBackendFamily("ANTHROPIC", "Anthropic Claude", "claude-3-5-sonnet")
        )
        assertEquals(
            BackendFamily.OPENAI,
            TokenCostEngine.classifyBackendFamily("OPENAI_COMPATIBLE", "OpenAI API", "gpt-4o-mini")
        )
        assertEquals(
            BackendFamily.OPENAI,
            TokenCostEngine.classifyBackendFamily("OPENAI_COMPATIBLE", "Proxy", "o3-mini")
        )
        assertEquals(
            BackendFamily.OTHER,
            TokenCostEngine.classifyBackendFamily("LOCAL_NETWORK", "Ollama LAN", "llama3.2:8b")
        )
    }

    @Test
    fun estimateCostUsd_appliesPublishedRatesAndZeroForLocal() {
        // gpt-4o-mini: $0.15 / $0.60 per 1M
        val openAiCost = TokenCostEngine.estimateCostUsd(
            providerType = "OPENAI_COMPATIBLE",
            modelId = "gpt-4o-mini",
            inputTokens = 1_000_000L,
            outputTokens = 1_000_000L
        )
        assertEquals(0.75, openAiCost, 1e-6)

        // claude-3-5-haiku: $0.80 / $4.00 per 1M
        val claudeCost = TokenCostEngine.estimateCostUsd(
            providerType = "ANTHROPIC",
            modelId = "claude-3-5-haiku-latest",
            inputTokens = 500_000L,
            outputTokens = 250_000L
        )
        assertEquals(1.40, claudeCost, 1e-6)

        // gemini-3.5-flash-lite: $0.10 / $0.40 per 1M
        val geminiCost = TokenCostEngine.estimateCostUsd(
            providerType = "FIREBASE_AI_LOGIC",
            modelId = "gemini-3.5-flash-lite",
            inputTokens = 1_000_000L,
            outputTokens = 500_000L
        )
        assertEquals(0.30, geminiCost, 1e-6)

        // Local LAN is always $0.00
        val localCost = TokenCostEngine.estimateCostUsd(
            providerType = "LOCAL_NETWORK",
            modelId = "qwen2.5:7b",
            inputTokens = 2_000_000L,
            outputTokens = 2_000_000L
        )
        assertEquals(0.0, localCost, 1e-9)
    }

    @Test
    fun computeUsageSummary_allTimeUsesMaxOfProvidersAndMessages() {
        val now = fixedTimestamp(daysAgo = 0, hour = 14)
        val providers = listOf(
            ProviderEntity(
                id = "prov_gemini",
                name = "Firebase Gemini",
                providerType = "FIREBASE_AI_LOGIC",
                baseUrl = "",
                modelId = "gemini-3.5-flash-lite",
                totalInputTokens = 10_000L,
                totalOutputTokens = 5_000L,
                requestCount = 12,
                errorCount = 1,
                lastLatencyMs = 420L
            ),
            ProviderEntity(
                id = "prov_openai",
                name = "OpenAI",
                providerType = "OPENAI_COMPATIBLE",
                baseUrl = "https://api.openai.com/v1",
                modelId = "gpt-4o-mini",
                totalInputTokens = 2_000L,
                totalOutputTokens = 1_000L,
                requestCount = 2,
                errorCount = 0,
                lastLatencyMs = 600L
            )
        )
        val messages = listOf(
            MessageEntity(
                id = "m1",
                conversationId = "c1",
                role = "assistant",
                content = "hi",
                providerName = "Firebase Gemini",
                modelId = "gemini-3.5-flash-lite",
                inputTokens = 1_000,
                outputTokens = 500,
                latencyMs = 400L,
                status = "SENT",
                createdAt = now
            ),
            MessageEntity(
                id = "m2",
                conversationId = "c1",
                role = "assistant",
                content = "hello",
                providerName = "OpenAI",
                modelId = "gpt-4o-mini",
                inputTokens = 4_000,
                outputTokens = 2_000,
                latencyMs = 550L,
                status = "SENT",
                createdAt = now
            ),
            MessageEntity(
                id = "m3",
                conversationId = "c1",
                role = "assistant",
                content = "failed",
                providerName = "OpenAI",
                modelId = "gpt-4o-mini",
                inputTokens = 9_999,
                outputTokens = 9_999,
                status = "ERROR",
                createdAt = now
            )
        )

        val summary = TokenCostEngine.computeUsageSummary(
            providers = providers,
            assistantMessages = messages,
            window = UsageTimeWindow.ALL_TIME,
            nowMs = now
        )

        // Gemini takes provider totals (10K/5K, 12 req); OpenAI takes message totals (4K/2K, 2 req)
        val gemini = summary.backendStats.first { it.family == BackendFamily.GEMINI }
        assertEquals(10_000L, gemini.promptTokens)
        assertEquals(5_000L, gemini.completionTokens)
        assertEquals(12, gemini.requestCount)
        assertEquals(1, gemini.errorCount)

        val openai = summary.backendStats.first { it.family == BackendFamily.OPENAI }
        assertEquals(4_000L, openai.promptTokens)
        assertEquals(2_000L, openai.completionTokens)
        assertEquals(2, openai.requestCount)

        assertEquals(14_000L, summary.totalPromptTokens)
        assertEquals(7_000L, summary.totalCompletionTokens)
        assertEquals(21_000L, summary.totalTokens)
        assertEquals(14, summary.totalRequests)
        assertTrue(summary.totalEstimatedCostUsd > 0.0)
    }

    @Test
    fun computeUsageSummary_windowFiltersAndBuildsSevenDayTrend() {
        val now = fixedTimestamp(daysAgo = 0, hour = 15)
        val threeDaysAgo = fixedTimestamp(daysAgo = 3, hour = 12)
        val tenDaysAgo = fixedTimestamp(daysAgo = 10, hour = 12)

        val messages = listOf(
            MessageEntity(
                id = "today_msg",
                conversationId = "c1",
                role = "assistant",
                content = "today",
                providerName = "Anthropic",
                modelId = "claude-3-5-haiku",
                inputTokens = 1_000,
                outputTokens = 500,
                latencyMs = 300L,
                status = "SENT",
                createdAt = now
            ),
            MessageEntity(
                id = "day3_msg",
                conversationId = "c1",
                role = "assistant",
                content = "3 days ago",
                providerName = "Anthropic",
                modelId = "claude-3-5-haiku",
                inputTokens = 2_000,
                outputTokens = 1_000,
                latencyMs = 500L,
                status = "SENT",
                createdAt = threeDaysAgo
            ),
            MessageEntity(
                id = "day10_msg",
                conversationId = "c1",
                role = "assistant",
                content = "10 days ago",
                providerName = "Anthropic",
                modelId = "claude-3-5-haiku",
                inputTokens = 5_000,
                outputTokens = 5_000,
                latencyMs = 700L,
                status = "SENT",
                createdAt = tenDaysAgo
            )
        )

        val todaySummary = TokenCostEngine.computeUsageSummary(emptyList(), messages, UsageTimeWindow.TODAY, now)
        assertEquals(1_000L, todaySummary.totalPromptTokens)
        assertEquals(500L, todaySummary.totalCompletionTokens)
        assertEquals(1, todaySummary.totalRequests)
        assertEquals(7, todaySummary.dailyTrend.size)
        assertEquals(1_500L, todaySummary.dailyTrend.last().promptTokens + todaySummary.dailyTrend.last().completionTokens)

        val weekSummary = TokenCostEngine.computeUsageSummary(emptyList(), messages, UsageTimeWindow.LAST_7_DAYS, now)
        assertEquals(3_000L, weekSummary.totalPromptTokens)
        assertEquals(1_500L, weekSummary.totalCompletionTokens)
        assertEquals(2, weekSummary.totalRequests)
        assertEquals(4_500L, weekSummary.dailyTrend.sumOf { it.promptTokens + it.completionTokens })

        val monthSummary = TokenCostEngine.computeUsageSummary(emptyList(), messages, UsageTimeWindow.LAST_30_DAYS, now)
        assertEquals(8_000L, monthSummary.totalPromptTokens)
        assertEquals(6_500L, monthSummary.totalCompletionTokens)
        assertEquals(3, monthSummary.totalRequests)
    }

    @Test
    fun formatHelpers_produceExpectedCompactStrings() {
        assertEquals("$0.00", TokenCostEngine.formatUsd(0.0))
        assertEquals("$0.0025", TokenCostEngine.formatUsd(0.0025))
        assertEquals("$1.25", TokenCostEngine.formatUsd(1.25))

        assertEquals("850", TokenCostEngine.formatTokensCompact(850L))
        assertEquals("1.50K", TokenCostEngine.formatTokensCompact(1_500L))
        assertEquals("24.3K", TokenCostEngine.formatTokensCompact(24_300L))
        assertEquals("1.25M", TokenCostEngine.formatTokensCompact(1_250_000L))
    }

    private fun fixedTimestamp(daysAgo: Int, hour: Int): Long {
        return Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 29, hour, 0, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, -daysAgo)
        }.timeInMillis
    }
}
