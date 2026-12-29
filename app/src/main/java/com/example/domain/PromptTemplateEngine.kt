package com.example.domain

import com.example.data.local.PromptTemplateEntity

data class TemplateVariable(
    val name: String,
    val defaultValue: String = ""
) {
    val label: String
        get() = name.replace('_', ' ').replace('-', ' ').trim()
            .replaceFirstChar { it.uppercase() }
}

/**
 * Parses and substitutes {{variable}} and {{variable:default value}} placeholders
 * inside customizable prompt templates for fast multi-provider benchmarking.
 */
object PromptTemplateEngine {

    private val variableRegex = Regex("""\{\{\s*([a-zA-Z0-9_\- ]+?)(?:\s*:\s*([^}]*?))?\s*\}\}""")

    val quickInsertTokens: List<Pair<String, String>> = listOf(
        "topic" to "{{topic}}",
        "audience" to "{{audience:General reader}}",
        "constraints" to "{{constraints:Be concise and structured}}",
        "format" to "{{format:Markdown table}}",
        "source_text" to "{{source_text}}",
        "language" to "{{language:Kotlin}}"
    )

    val starterBenchmarkTemplates: List<PromptTemplateEntity> = listOf(
        PromptTemplateEntity(
            id = "tpl_bench_reasoning",
            title = "Multi-Model Reasoning Benchmark",
            category = "Benchmark",
            body = "Solve the following problem clearly. Show your assumptions, step-by-step reasoning, and final answer.\n\nProblem: {{question}}\nConstraints: {{constraints:Keep it under 180 words and highlight edge cases}}",
            version = 1,
            tagsCsv = "benchmark,reasoning,arena"
        ),
        PromptTemplateEntity(
            id = "tpl_bench_code_review",
            title = "Code Review & Refactor",
            category = "Engineering",
            body = "Review this {{language:Kotlin}} snippet for {{focus:bugs, performance, and maintainability}}. Return concrete fixes first.\n\n```{{language:Kotlin}}\n{{code}}\n```",
            version = 1,
            tagsCsv = "benchmark,code,review"
        ),
        PromptTemplateEntity(
            id = "tpl_bench_exec_summary",
            title = "Executive Summary Compare",
            category = "Analysis",
            body = "Summarize the text below for a {{audience:Product Lead}} in at most {{max_words:120}} words using {{format:bullet points with key risks}}.\n\nSource:\n{{source_text}}",
            version = 1,
            tagsCsv = "benchmark,summary,writing"
        ),
        PromptTemplateEntity(
            id = "tpl_bench_tradeoff",
            title = "Decision & Trade-Off Matrix",
            category = "Benchmark",
            body = "Compare {{option_a}} vs {{option_b}} for: {{decision}}.\nBudget/limit: {{budget:Minimize cost and maintenance}}.\nEnd with a single clear recommendation in a Markdown table.",
            version = 1,
            tagsCsv = "benchmark,decision,table"
        )
    )

    fun extractVariables(body: String): List<TemplateVariable> {
        val seen = linkedMapOf<String, TemplateVariable>()
        variableRegex.findAll(body).forEach { match ->
            val rawName = match.groupValues[1].trim()
            val key = normalizeKey(rawName)
            val defaultVal = match.groupValues.getOrNull(2)?.trim().orEmpty()
            if (key.isNotBlank()) {
                val existing = seen[key]
                if (existing == null || (existing.defaultValue.isBlank() && defaultVal.isNotBlank())) {
                    seen[key] = TemplateVariable(name = rawName, defaultValue = defaultVal)
                }
            }
        }
        return seen.values.toList()
    }

    fun initialValuesMap(body: String): Map<String, String> =
        extractVariables(body).associate { normalizeKey(it.name) to it.defaultValue }

    fun renderTemplate(body: String, values: Map<String, String>): String {
        val normalizedValues = values.mapKeys { normalizeKey(it.key) }
        return variableRegex.replace(body) { match ->
            val rawName = match.groupValues[1].trim()
            val key = normalizeKey(rawName)
            val defaultVal = match.groupValues.getOrNull(2)?.trim().orEmpty()
            val provided = normalizedValues[key]?.trim().orEmpty()
            when {
                provided.isNotBlank() -> provided
                defaultVal.isNotBlank() -> defaultVal
                else -> "{{$rawName}}"
            }
        }
    }

    fun findMissingVariables(body: String, values: Map<String, String>): List<String> {
        val normalizedValues = values.mapKeys { normalizeKey(it.key) }
        return extractVariables(body).mapNotNull { v ->
            val key = normalizeKey(v.name)
            val effective = normalizedValues[key]?.trim().orEmpty().ifBlank { v.defaultValue.trim() }
            if (effective.isBlank()) v.name else null
        }
    }

    fun estimateTokens(text: String): Int =
        (text.trim().length / 4).coerceAtLeast(if (text.isBlank()) 0 else 1)

    internal fun normalizeKey(raw: String): String =
        raw.trim().lowercase().replace(Regex("\\s+"), "_")
}
