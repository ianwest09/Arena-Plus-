package com.example.domain

import com.example.data.local.ConversationEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationTaxonomyTest {

    private fun convo(
        id: String,
        title: String,
        category: String = "",
        colorHex: String = "",
        tagsCsv: String = ""
    ) = ConversationEntity(
        id = id,
        title = title,
        projectId = null,
        agentId = null,
        modelId = "gemini-2.5-flash",
        isPrivate = false,
        categoryLabel = category,
        colorLabelHex = colorHex,
        tagsCsv = tagsCsv,
        createdAt = 1L,
        updatedAt = 2L
    )

    @Test
    fun `parseTags trims deduplicates case-insensitively and skips blanks`() {
        val parsed = ConversationTaxonomy.parseTags("  Kotlin , compose, , KOTLIN , Android , Compose  ")
        assertEquals(listOf("Kotlin", "compose", "Android"), parsed)
    }

    @Test
    fun `addTag and removeTag mutate normalized csv safely`() {
        val initial = "alpha,beta"
        val afterAdd = ConversationTaxonomy.addTag(initial, " gamma ")
        assertEquals("alpha,beta,gamma", afterAdd)

        val duplicate = ConversationTaxonomy.addTag(afterAdd, "BETA")
        assertEquals("alpha,beta,gamma", duplicate)

        val withComma = ConversationTaxonomy.addTag(afterAdd, "ui,ux")
        assertEquals("alpha,beta,gamma,ui ux", withComma)

        val afterRemove = ConversationTaxonomy.removeTag(afterAdd, "Beta")
        assertEquals("alpha,gamma", afterRemove)
    }

    @Test
    fun `normalizeTagsCsv caps tag count at 12 and length at 28`() {
        val many = (1..16).map { "tag_$it" }
        val normalized = ConversationTaxonomy.parseTags(ConversationTaxonomy.normalizeTagsCsv(many))
        assertEquals(12, normalized.size)

        val longTag = "a".repeat(50)
        assertEquals(28, ConversationTaxonomy.parseTags(ConversationTaxonomy.normalizeTagsCsv(listOf(longTag))).first().length)
    }

    @Test
    fun `colorLabelForHex resolves presets blanks and custom hex`() {
        assertEquals("none", ConversationTaxonomy.colorLabelForHex("").id)
        assertEquals("cobalt", ConversationTaxonomy.colorLabelForHex("#8ab4f8").id)
        assertEquals("emerald", ConversationTaxonomy.colorLabelForHex(" #6DD58C ").id)

        val custom = ConversationTaxonomy.colorLabelForHex("#112233")
        assertEquals("custom", custom.id)
        assertEquals("#112233", custom.hex)
    }

    @Test
    fun `collectCategories and collectAllTags return sorted deduplicated values`() {
        val list = listOf(
            convo("1", "A", category = "Work", colorHex = "#8AB4F8", tagsCsv = "sprint,kotlin"),
            convo("2", "B", category = "Code", colorHex = "#C58AF9", tagsCsv = "Kotlin,room"),
            convo("3", "C", category = "work", colorHex = "", tagsCsv = "Android")
        )
        assertEquals(listOf("Code", "Work"), ConversationTaxonomy.collectCategories(list))
        assertEquals(listOf("Android", "kotlin", "room", "sprint"), ConversationTaxonomy.collectAllTags(list))
    }

    @Test
    fun `matchesFilter combines query category tag and color filters`() {
        val item = convo(
            id = "c1",
            title = "Jetpack Navigation Audit",
            category = "Code",
            colorHex = "#8AB4F8",
            tagsCsv = "kotlin,compose"
        )

        assertTrue(ConversationTaxonomy.matchesFilter(item, "", null, null, null))
        assertTrue(ConversationTaxonomy.matchesFilter(item, "navigation", "code", "COMPOSE", "#8ab4f8"))
        assertTrue(ConversationTaxonomy.matchesFilter(item, "compose", null, null, null))
        assertTrue(ConversationTaxonomy.matchesFilter(item, "Code", null, null, null))

        assertFalse(ConversationTaxonomy.matchesFilter(item, "python", null, null, null))
        assertFalse(ConversationTaxonomy.matchesFilter(item, "", "Work", null, null))
        assertFalse(ConversationTaxonomy.matchesFilter(item, "", null, "room", null))
        assertFalse(ConversationTaxonomy.matchesFilter(item, "", null, null, "#6DD58C"))
    }
}
