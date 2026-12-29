package com.example.domain

import com.example.data.local.ConversationEntity

data class SessionColorLabel(
    val id: String,
    val name: String,
    val hex: String
)

object ConversationTaxonomy {

    val colorLabels: List<SessionColorLabel> = listOf(
        SessionColorLabel("none", "None", ""),
        SessionColorLabel("cobalt", "Cobalt", "#8AB4F8"),
        SessionColorLabel("emerald", "Emerald", "#6DD58C"),
        SessionColorLabel("amber", "Amber", "#FDD663"),
        SessionColorLabel("coral", "Coral", "#F28B82"),
        SessionColorLabel("cyan", "Cyan", "#78D9EC"),
        SessionColorLabel("violet", "Violet", "#C58AF9"),
        SessionColorLabel("rose", "Rose", "#F48FB1")
    )

    val presetCategories: List<String> = listOf(
        "Work",
        "Research",
        "Code",
        "Creative",
        "Personal",
        "Benchmark",
        "Docs"
    )

    fun colorLabelForHex(hex: String): SessionColorLabel {
        if (hex.isBlank()) return colorLabels.first()
        return colorLabels.firstOrNull { it.hex.equals(hex.trim(), ignoreCase = true) }
            ?: SessionColorLabel("custom", "Custom", hex.trim())
    }

    fun parseTags(tagsCsv: String): List<String> {
        if (tagsCsv.isBlank()) return emptyList()
        val seen = linkedSetOf<String>()
        tagsCsv.split(",").forEach { raw ->
            val cleaned = raw.trim().take(28)
            if (cleaned.isNotEmpty()) {
                val key = cleaned.lowercase()
                if (seen.none { it.lowercase() == key }) {
                    seen.add(cleaned)
                }
            }
        }
        return seen.toList()
    }

    fun normalizeTagsCsv(tags: Iterable<String>): String {
        val seen = linkedSetOf<String>()
        tags.forEach { raw ->
            val cleaned = raw.trim().take(28)
            if (cleaned.isNotEmpty() && seen.none { it.equals(cleaned, ignoreCase = true) }) {
                seen.add(cleaned)
            }
        }
        return seen.take(12).joinToString(",")
    }

    fun addTag(tagsCsv: String, rawTag: String): String {
        val current = parseTags(tagsCsv).toMutableList()
        val cleaned = rawTag.trim().replace(",", " ").trim().take(28)
        if (cleaned.isNotEmpty() && current.none { it.equals(cleaned, ignoreCase = true) }) {
            current.add(cleaned)
        }
        return normalizeTagsCsv(current)
    }

    fun removeTag(tagsCsv: String, tag: String): String {
        val remaining = parseTags(tagsCsv).filterNot { it.equals(tag.trim(), ignoreCase = true) }
        return normalizeTagsCsv(remaining)
    }

    fun collectCategories(conversations: List<ConversationEntity>): List<String> {
        val seen = linkedSetOf<String>()
        conversations.forEach { convo ->
            val cat = convo.categoryLabel.trim()
            if (cat.isNotEmpty() && seen.none { it.equals(cat, ignoreCase = true) }) {
                seen.add(cat)
            }
        }
        return seen.sortedBy { it.lowercase() }
    }

    fun collectAllTags(conversations: List<ConversationEntity>): List<String> {
        val seen = linkedSetOf<String>()
        conversations.forEach { convo ->
            parseTags(convo.tagsCsv).forEach { tag ->
                if (seen.none { it.equals(tag, ignoreCase = true) }) {
                    seen.add(tag)
                }
            }
        }
        return seen.sortedBy { it.lowercase() }
    }

    fun matchesFilter(
        conversation: ConversationEntity,
        query: String,
        selectedCategory: String?,
        selectedTag: String?,
        selectedColorHex: String?
    ): Boolean {
        val q = query.trim().lowercase()
        val matchesQuery = q.isEmpty() ||
            conversation.title.lowercase().contains(q) ||
            conversation.tagsCsv.lowercase().contains(q) ||
            conversation.categoryLabel.lowercase().contains(q)

        val matchesCategory = selectedCategory.isNullOrBlank() ||
            conversation.categoryLabel.equals(selectedCategory, ignoreCase = true)

        val matchesTag = selectedTag.isNullOrBlank() ||
            parseTags(conversation.tagsCsv).any { it.equals(selectedTag, ignoreCase = true) }

        val matchesColor = selectedColorHex.isNullOrBlank() ||
            conversation.colorLabelHex.equals(selectedColorHex, ignoreCase = true)

        return matchesQuery && matchesCategory && matchesTag && matchesColor
    }
}
