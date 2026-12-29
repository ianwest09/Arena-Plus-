package com.example.domain

import com.example.data.local.MessageEntity
import com.example.data.local.ProviderEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class BackendFamily(val displayName: String) {
    GEMINI("Gemini"),
    OPENAI("OpenAI"),
    ANTHROPIC("Anthropic"),
    OTHER("Other")
}

enum class UsageTimeWindow(val label: String, val days: Int?) {
    TODAY("Today", 1),
    LAST_7_DAYS("7D", 7),
    LAST_30_DAYS("30D", 30),
    ALL_TIME("All", null)
}

data class ModelPricing(
    val inputPerMillionUsd: Double,
    val outputPerMillionUsd: Double,
    val rateLabel: String
)

data class BackendUsageStat(
    val family: BackendFamily,
    val promptTokens: Long,
    val completionTokens: Long,
    val totalTokens: Long,
    val estimatedCostUsd: Double,
    val requestCount: Int,
    val errorCount: Int,
    val avgLatencyMs: Long
)

data class ModelUsageStat(
    val family: BackendFamily,
    val providerName: String,
    val modelId: String,
    val promptTokens: Long,
    val completionTokens: Long,
    val requestCount: Int,
    val estimatedCostUsd: Double,
    val pricing: ModelPricing,
    val avgLatencyMs: Long
)

data class DailyTokenPoint(
    val dayLabel: String,
    val dayKey: Long,
    val promptTokens: Long,
    val completionTokens: Long,
    val estimatedCostUsd: Double
)

data class UsageDashboardSummary(
    val window: UsageTimeWindow,
    val totalPromptTokens: Long,
    val totalCompletionTokens: Long,
    val totalTokens: Long,
    val totalEstimatedCostUsd: Double,
    val totalRequests: Int,
    val totalErrors: Int,
    val avgLatencyMs: Long,
    val backendStats: List<BackendUsageStat>,
    val modelStats: List<ModelUsageStat>,
    val dailyTrend: List<DailyTokenPoint>
)

/**
 * Estimates prompt/completion token usage and USD cost across Gemini, OpenAI,
 * Anthropic, and custom/local backends using local Room message & provider records.
 */
object TokenCostEngine {

    fun classifyBackendFamily(
        providerType: String,
        providerName: String,
        modelId: String
    ): BackendFamily {
        val type = providerType.uppercase(Locale.US)
        val name = providerName.lowercase(Locale.US)
        val model = modelId.lowercase(Locale.US)
        return when {
            type == "FIREBASE_AI_LOGIC" || name.contains("gemini") || model.startsWith("gemini") || model.startsWith("google/") ->
                BackendFamily.GEMINI
            type == "ANTHROPIC" || name.contains("anthropic") || name.contains("claude") || model.contains("claude") ->
                BackendFamily.ANTHROPIC
            name.contains("openai") || model.startsWith("gpt-") || model.startsWith("openai/") ||
                model.startsWith("o1") || model.startsWith("o3") || model.startsWith("o4") ->
                BackendFamily.OPENAI
            else -> BackendFamily.OTHER
        }
    }

    fun pricingForModel(providerType: String, modelId: String): ModelPricing {
        val m = modelId.lowercase(Locale.US)
        val type = providerType.uppercase(Locale.US)
        return when {
            type == "LOCAL_NETWORK" -> ModelPricing(0.0, 0.0, "Local ($0.00)")
            m.contains("flash-lite") -> ModelPricing(0.10, 0.40, "$0.10 / $0.40 per 1M")
            m.contains("gemini-4") || m.contains("gemini-2.5-pro") -> ModelPricing(1.25, 10.00, "$1.25 / $10.00 per 1M")
            m.contains("gemini") -> ModelPricing(0.30, 2.50, "$0.30 / $2.50 per 1M")
            m.contains("claude-3-5-haiku") || m.contains("haiku") -> ModelPricing(0.80, 4.00, "$0.80 / $4.00 per 1M")
            m.contains("claude-3-opus") || m.contains("opus") -> ModelPricing(15.00, 75.00, "$15.00 / $75.00 per 1M")
            m.contains("claude") || type == "ANTHROPIC" -> ModelPricing(3.00, 15.00, "$3.00 / $15.00 per 1M")
            m.contains("gpt-4o-mini") || m.contains("4.1-mini") -> ModelPricing(0.15, 0.60, "$0.15 / $0.60 per 1M")
            m.contains("gpt-4.1-nano") -> ModelPricing(0.10, 0.40, "$0.10 / $0.40 per 1M")
            m.contains("gpt-4o") || m.contains("gpt-4.1") -> ModelPricing(2.50, 10.00, "$2.50 / $10.00 per 1M")
            m.contains("o3-mini") || m.contains("o1-mini") || m.contains("o4-mini") -> ModelPricing(1.10, 4.40, "$1.10 / $4.40 per 1M")
            m.contains("o1") || m.contains("o3") -> ModelPricing(15.00, 60.00, "$15.00 / $60.00 per 1M")
            type == "ARENA_API" -> ModelPricing(0.50, 1.50, "~$0.50 / $1.50 per 1M")
            else -> ModelPricing(0.50, 1.50, "~$0.50 / $1.50 per 1M")
        }
    }

    fun estimateCostUsd(
        providerType: String,
        modelId: String,
        inputTokens: Long,
        outputTokens: Long
    ): Double {
        val pricing = pricingForModel(providerType, modelId)
        val inCost = (inputTokens.coerceAtLeast(0L).toDouble() / 1_000_000.0) * pricing.inputPerMillionUsd
        val outCost = (outputTokens.coerceAtLeast(0L).toDouble() / 1_000_000.0) * pricing.outputPerMillionUsd
        return inCost + outCost
    }

    fun computeUsageSummary(
        providers: List<ProviderEntity>,
        assistantMessages: List<MessageEntity>,
        window: UsageTimeWindow,
        nowMs: Long = System.currentTimeMillis()
    ): UsageDashboardSummary {
        val providerByName = providers.associateBy { it.name.lowercase(Locale.US) }
        val cutoffMs = window.days?.let { days ->
            val cal = Calendar.getInstance().apply {
                timeInMillis = nowMs
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (days > 1) add(Calendar.DAY_OF_YEAR, -(days - 1))
            }
            cal.timeInMillis
        } ?: 0L

        val filteredMsgs = assistantMessages.filter {
            it.role.equals("assistant", true) &&
                it.status.equals("SENT", true) &&
                it.createdAt >= cutoffMs
        }

        // Model-level stats from messages
        val modelAccum = linkedMapOf<String, ModelAccumulator>()
        filteredMsgs.forEach { msg ->
            val matchedProvider = providerByName[msg.providerName.lowercase(Locale.US)]
            val pType = matchedProvider?.providerType ?: inferProviderTypeFromText(msg.providerName, msg.modelId)
            val family = classifyBackendFamily(pType, msg.providerName, msg.modelId)
            val modelKey = "${family.name}::${msg.modelId.ifBlank { "default" }}"
            val acc = modelAccum.getOrPut(modelKey) {
                ModelAccumulator(
                    family = family,
                    providerType = pType,
                    providerName = msg.providerName.ifBlank { family.displayName },
                    modelId = msg.modelId.ifBlank { "default" }
                )
            }
            val inTok = msg.inputTokens.coerceAtLeast(0).toLong()
            val outTok = msg.outputTokens.coerceAtLeast(0).toLong()
            acc.promptTokens += inTok
            acc.completionTokens += outTok
            acc.requestCount += 1
            if (msg.latencyMs > 0L) {
                acc.latencySum += msg.latencyMs
                acc.latencyCount += 1
            }
            acc.costUsd += estimateCostUsd(pType, acc.modelId, inTok, outTok)
        }

        val modelStats = modelAccum.values.map { acc ->
            ModelUsageStat(
                family = acc.family,
                providerName = acc.providerName,
                modelId = acc.modelId,
                promptTokens = acc.promptTokens,
                completionTokens = acc.completionTokens,
                requestCount = acc.requestCount,
                estimatedCostUsd = acc.costUsd,
                pricing = pricingForModel(acc.providerType, acc.modelId),
                avgLatencyMs = if (acc.latencyCount > 0) acc.latencySum / acc.latencyCount else 0L
            )
        }.sortedByDescending { it.promptTokens + it.completionTokens }

        // Backend stats: for ALL_TIME take max(provider cumulative counters, message sums) so telemetry stays accurate
        val backendAccum = mutableMapOf<BackendFamily, BackendAccumulator>()
        BackendFamily.entries.forEach { backendAccum[it] = BackendAccumulator(it) }

        if (window == UsageTimeWindow.ALL_TIME) {
            val providerTotalsByFamily = providers.groupBy { classifyBackendFamily(it.providerType, it.name, it.modelId) }
            val msgTotalsByFamily = modelStats.groupBy { it.family }
            BackendFamily.entries.forEach { fam ->
                val provs = providerTotalsByFamily[fam].orEmpty()
                val msgs = msgTotalsByFamily[fam].orEmpty()
                val provPrompt = provs.sumOf { it.totalInputTokens }
                val provComp = provs.sumOf { it.totalOutputTokens }
                val msgPrompt = msgs.sumOf { it.promptTokens }
                val msgComp = msgs.sumOf { it.completionTokens }
                val provReqs = provs.sumOf { it.requestCount }
                val msgReqs = msgs.sumOf { it.requestCount }
                val provErrors = provs.sumOf { it.errorCount }

                val promptTok = maxOf(provPrompt, msgPrompt)
                val compTok = maxOf(provComp, msgComp)
                val reqCount = maxOf(provReqs, msgReqs)
                val costUsd = if (msgPrompt + msgComp >= provPrompt + provComp && msgs.isNotEmpty()) {
                    msgs.sumOf { it.estimatedCostUsd }
                } else {
                    provs.sumOf { p ->
                        estimateCostUsd(p.providerType, p.modelId, p.totalInputTokens, p.totalOutputTokens)
                    }
                }
                val latencies = provs.map { it.lastLatencyMs }.filter { it > 0L }
                val avgLat = if (msgs.any { it.avgLatencyMs > 0L }) {
                    val active = msgs.filter { it.avgLatencyMs > 0L }
                    active.sumOf { it.avgLatencyMs } / active.size
                } else if (latencies.isNotEmpty()) {
                    latencies.average().toLong()
                } else 0L

                backendAccum[fam] = BackendAccumulator(
                    family = fam,
                    promptTokens = promptTok,
                    completionTokens = compTok,
                    costUsd = costUsd,
                    requestCount = reqCount,
                    errorCount = provErrors,
                    avgLatencyMs = avgLat
                )
            }
        } else {
            modelStats.forEach { ms ->
                val b = backendAccum.getOrPut(ms.family) { BackendAccumulator(ms.family) }
                b.promptTokens += ms.promptTokens
                b.completionTokens += ms.completionTokens
                b.costUsd += ms.estimatedCostUsd
                b.requestCount += ms.requestCount
                if (ms.avgLatencyMs > 0L) {
                    b.latencySum += ms.avgLatencyMs * ms.requestCount
                    b.latencyWeight += ms.requestCount
                }
            }
            backendAccum.values.forEach { b ->
                if (b.latencyWeight > 0) b.avgLatencyMs = b.latencySum / b.latencyWeight
            }
        }

        val backendStats = listOf(
            BackendFamily.GEMINI,
            BackendFamily.OPENAI,
            BackendFamily.ANTHROPIC,
            BackendFamily.OTHER
        ).mapNotNull { fam ->
            val b = backendAccum[fam] ?: return@mapNotNull null
            if (fam == BackendFamily.OTHER && b.promptTokens == 0L && b.completionTokens == 0L && b.requestCount == 0) {
                return@mapNotNull null
            }
            BackendUsageStat(
                family = fam,
                promptTokens = b.promptTokens,
                completionTokens = b.completionTokens,
                totalTokens = b.promptTokens + b.completionTokens,
                estimatedCostUsd = b.costUsd,
                requestCount = b.requestCount,
                errorCount = b.errorCount,
                avgLatencyMs = b.avgLatencyMs
            )
        }

        // Build 7-day trend buckets
        val dayFormatter = SimpleDateFormat("EEE", Locale.US)
        val trendBuckets = linkedMapOf<Long, DailyAccumulator>()
        for (i in 6 downTo 0) {
            val cal = Calendar.getInstance().apply {
                timeInMillis = nowMs
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                add(Calendar.DAY_OF_YEAR, -i)
            }
            val dayStart = cal.timeInMillis
            trendBuckets[dayStart] = DailyAccumulator(dayFormatter.format(Date(dayStart)), dayStart)
        }
        assistantMessages
            .filter { it.role.equals("assistant", true) && it.status.equals("SENT", true) }
            .forEach { msg ->
                val cal = Calendar.getInstance().apply {
                    timeInMillis = msg.createdAt
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                val bucket = trendBuckets[cal.timeInMillis] ?: return@forEach
                val inTok = msg.inputTokens.coerceAtLeast(0).toLong()
                val outTok = msg.outputTokens.coerceAtLeast(0).toLong()
                val matchedProvider = providerByName[msg.providerName.lowercase(Locale.US)]
                val pType = matchedProvider?.providerType ?: inferProviderTypeFromText(msg.providerName, msg.modelId)
                bucket.promptTokens += inTok
                bucket.completionTokens += outTok
                bucket.costUsd += estimateCostUsd(pType, msg.modelId, inTok, outTok)
            }

        val dailyTrend = trendBuckets.values.map {
            DailyTokenPoint(it.dayLabel, it.dayKey, it.promptTokens, it.completionTokens, it.costUsd)
        }

        val totalPrompt = backendStats.sumOf { it.promptTokens }
        val totalComp = backendStats.sumOf { it.completionTokens }
        val totalCost = backendStats.sumOf { it.estimatedCostUsd }
        val totalReq = backendStats.sumOf { it.requestCount }
        val totalErr = backendStats.sumOf { it.errorCount }
        val activeLatencies = backendStats.filter { it.avgLatencyMs > 0L }
        val avgLatency = if (activeLatencies.isNotEmpty()) {
            activeLatencies.sumOf { it.avgLatencyMs } / activeLatencies.size
        } else 0L

        return UsageDashboardSummary(
            window = window,
            totalPromptTokens = totalPrompt,
            totalCompletionTokens = totalComp,
            totalTokens = totalPrompt + totalComp,
            totalEstimatedCostUsd = totalCost,
            totalRequests = totalReq,
            totalErrors = totalErr,
            avgLatencyMs = avgLatency,
            backendStats = backendStats,
            modelStats = modelStats,
            dailyTrend = dailyTrend
        )
    }

    private fun inferProviderTypeFromText(providerName: String, modelId: String): String {
        val n = providerName.lowercase(Locale.US)
        val m = modelId.lowercase(Locale.US)
        return when {
            n.contains("firebase") || n.contains("gemini") || m.startsWith("gemini") -> "FIREBASE_AI_LOGIC"
            n.contains("anthropic") || n.contains("claude") || m.contains("claude") -> "ANTHROPIC"
            n.contains("ollama") || n.contains("local") -> "LOCAL_NETWORK"
            else -> "OPENAI_COMPATIBLE"
        }
    }

    fun formatUsd(amount: Double): String = when {
        amount <= 0.0 -> "$0.00"
        amount < 0.01 -> String.format(Locale.US, "$%.4f", amount)
        else -> String.format(Locale.US, "$%.2f", amount)
    }

    fun formatTokensCompact(tokens: Long): String = when {
        tokens >= 1_000_000L -> String.format(Locale.US, "%.2fM", tokens / 1_000_000.0)
        tokens >= 10_000L -> String.format(Locale.US, "%.1fK", tokens / 1_000.0)
        tokens >= 1_000L -> String.format(Locale.US, "%.2fK", tokens / 1_000.0)
        else -> tokens.toString()
    }

    private data class ModelAccumulator(
        val family: BackendFamily,
        val providerType: String,
        val providerName: String,
        val modelId: String,
        var promptTokens: Long = 0L,
        var completionTokens: Long = 0L,
        var requestCount: Int = 0,
        var costUsd: Double = 0.0,
        var latencySum: Long = 0L,
        var latencyCount: Int = 0
    )

    private data class BackendAccumulator(
        val family: BackendFamily,
        var promptTokens: Long = 0L,
        var completionTokens: Long = 0L,
        var costUsd: Double = 0.0,
        var requestCount: Int = 0,
        var errorCount: Int = 0,
        var avgLatencyMs: Long = 0L,
        var latencySum: Long = 0L,
        var latencyWeight: Int = 0
    )

    private data class DailyAccumulator(
        val dayLabel: String,
        val dayKey: Long,
        var promptTokens: Long = 0L,
        var completionTokens: Long = 0L,
        var costUsd: Double = 0.0
    )
}
