package com.example.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptTemplateEngineTest {

    @Test
    fun extractVariables_deduplicatesAndPreservesDefaultValues() {
        val body = "Write about {{topic}} for {{audience:Product Managers}}. Revisit {{TOPIC}} using {{audience}} and {{format:Markdown}}."
        val vars = PromptTemplateEngine.extractVariables(body)

        assertEquals(3, vars.size)
        assertEquals("topic", vars[0].name)
        assertEquals("", vars[0].defaultValue)
        assertEquals("audience", vars[1].name)
        assertEquals("Product Managers", vars[1].defaultValue)
        assertEquals("format", vars[2].name)
        assertEquals("Markdown", vars[2].defaultValue)
    }

    @Test
    fun extractVariables_keepsDefaultWhenFirstOccurrenceHasNone() {
        val body = "Inspect {{language}} code and produce {{language:Kotlin}} refactor."
        val vars = PromptTemplateEngine.extractVariables(body)
        assertEquals(1, vars.size)
        assertEquals("Kotlin", vars[0].defaultValue)
    }

    @Test
    fun renderTemplate_overridesDefaultsAndLeavesUnfilledRequiredTokens() {
        val body = "Compare {{option_a}} vs {{option_b}} with tone {{tone:Neutral}}."
        val rendered = PromptTemplateEngine.renderTemplate(
            body = body,
            values = mapOf(
                "option_a" to "Gemini",
                "tone" to "   "
            )
        )
        assertEquals("Compare Gemini vs {{option_b}} with tone Neutral.", rendered)
    }

    @Test
    fun findMissingVariables_flagsOnlyRequiredUnfilledTokens() {
        val body = "Task: {{question}}\nConstraints: {{constraints:Be brief}}\nExtra: {{extra}}"
        val missing = PromptTemplateEngine.findMissingVariables(
            body = body,
            values = mapOf("question" to "Why is the sky blue?")
        )
        assertEquals(listOf("extra"), missing)
    }

    @Test
    fun estimateTokens_handlesBlankAndText() {
        assertEquals(0, PromptTemplateEngine.estimateTokens("   "))
        assertEquals(1, PromptTemplateEngine.estimateTokens("Hi"))
        assertEquals(10, PromptTemplateEngine.estimateTokens("a".repeat(40)))
    }

    @Test
    fun starterBenchmarkTemplates_haveUniqueIdsAndParseableVariables() {
        val starters = PromptTemplateEngine.starterBenchmarkTemplates
        assertEquals(4, starters.size)
        assertEquals(starters.size, starters.map { it.id }.toSet().size)
        starters.forEach { tpl ->
            assertTrue(tpl.title.isNotBlank())
            assertTrue(tpl.body.isNotBlank())
            val vars = PromptTemplateEngine.extractVariables(tpl.body)
            assertTrue("Template ${tpl.id} should define variables", vars.isNotEmpty())
        }
    }
}
