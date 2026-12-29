package com.example.domain

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class SystemPersonaPreset(
    val id: String,
    val name: String,
    val shortTag: String,
    val description: String,
    val instruction: String,
    val accentHex: String = "#8AB4F8",
    val isCustom: Boolean = false
)

object SystemPersonaPresets {

    const val DEFAULT_PRESET_ID = "default"

    val builtInPresets: List<SystemPersonaPreset> = listOf(
        SystemPersonaPreset(
            id = DEFAULT_PRESET_ID,
            name = "Balanced",
            shortTag = "Default",
            description = "Neutral, direct answers without extra persona framing.",
            instruction = "",
            accentHex = "#8AB4F8"
        ),
        SystemPersonaPreset(
            id = "preset_architect",
            name = "Code Architect",
            shortTag = "Code",
            description = "Production-ready, strongly typed code with edge-case awareness.",
            instruction = "Respond as a senior software architect. Favor clean, strongly typed, production-ready code. Highlight edge cases, complexity trade-offs, and keep prose concise.",
            accentHex = "#C58AF9"
        ),
        SystemPersonaPreset(
            id = "preset_researcher",
            name = "Analyst",
            shortTag = "Research",
            description = "Evidence-first breakdowns separating verified facts from assumptions.",
            instruction = "Respond as an analytical researcher. Structure findings clearly with bullet points or compact tables, separate verified facts from assumptions, and flag uncertainty explicitly.",
            accentHex = "#78D9EC"
        ),
        SystemPersonaPreset(
            id = "preset_concise",
            name = "Ultra-Concise",
            shortTag = "Brief",
            description = "Bottom-line answer first, bullets only, zero filler.",
            instruction = "Give the direct answer in the first line. Use tight bullet points when listing steps or options. Omit filler, preambles, and unnecessary recaps.",
            accentHex = "#6DD58C"
        ),
        SystemPersonaPreset(
            id = "preset_tutor",
            name = "Clear Tutor",
            shortTag = "Learn",
            description = "Step-by-step mental models with practical examples.",
            instruction = "Explain concepts step by step using concrete examples and simple mental models. Define jargon briefly when introduced, and end with one short optional follow-up check.",
            accentHex = "#FDD663"
        ),
        SystemPersonaPreset(
            id = "preset_editor",
            name = "Sharp Editor",
            shortTag = "Writing",
            description = "Crisp, natural prose with strong structure and clarity.",
            instruction = "Respond as a senior editor. Write clearly and naturally with active voice, strong structure, and concise phrasing. Offer tighter alternatives when reviewing user drafts.",
            accentHex = "#F28B82"
        )
    )

    fun allPresets(customPresets: List<SystemPersonaPreset>): List<SystemPersonaPreset> =
        builtInPresets + customPresets

    fun findPreset(id: String, customPresets: List<SystemPersonaPreset>): SystemPersonaPreset =
        allPresets(customPresets).firstOrNull { it.id == id } ?: builtInPresets.first()

    fun createCustomPreset(
        name: String,
        instruction: String,
        shortTag: String = "Custom",
        description: String = "User-saved global persona preset",
        accentHex: String = "#F48FB1"
    ): SystemPersonaPreset = SystemPersonaPreset(
        id = "custom_${UUID.randomUUID().toString().take(8)}",
        name = name.trim().take(36).ifBlank { "Custom Persona" },
        shortTag = shortTag.trim().take(16).ifBlank { "Custom" },
        description = description.trim().take(120).ifBlank { "Custom persona preset" },
        instruction = instruction.trim().take(4000),
        accentHex = accentHex.ifBlank { "#F48FB1" },
        isCustom = true
    )

    /**
     * Resolves the effective global instructions applied across Gemini, OpenAI, Anthropic,
     * Local LAN, and Arena battle requests.
     */
    fun resolveEffectiveInstructions(
        enabled: Boolean,
        activePresetId: String,
        customInstructions: String,
        customPresets: List<SystemPersonaPreset>
    ): Pair<String, String> {
        if (!enabled) return "" to ""
        val preset = findPreset(activePresetId, customPresets)
        val trimmedCustom = customInstructions.trim()
        val trimmedPreset = preset.instruction.trim()

        val combined = when {
            trimmedCustom.isNotEmpty() && trimmedPreset.isNotEmpty() &&
                !trimmedCustom.equals(trimmedPreset, ignoreCase = true) &&
                !trimmedCustom.contains(trimmedPreset, ignoreCase = true) ->
                "$trimmedPreset\n\nAdditional user directives:\n$trimmedCustom"
            trimmedCustom.isNotEmpty() -> trimmedCustom
            trimmedPreset.isNotEmpty() -> trimmedPreset
            else -> ""
        }
        val label = if (combined.isBlank()) "" else preset.name
        return label to combined
    }

    fun serializeCustomPresets(presets: List<SystemPersonaPreset>): String {
        val arr = JSONArray()
        presets.filter { it.isCustom }.forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("shortTag", p.shortTag)
                    put("description", p.description)
                    put("instruction", p.instruction)
                    put("accentHex", p.accentHex)
                }
            )
        }
        return arr.toString()
    }

    fun parseCustomPresets(json: String): List<SystemPersonaPreset> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val instruction = obj.optString("instruction").trim()
                    if (instruction.isBlank()) continue
                    add(
                        SystemPersonaPreset(
                            id = obj.optString("id").ifBlank { "custom_$i" },
                            name = obj.optString("name").ifBlank { "Custom Persona" },
                            shortTag = obj.optString("shortTag").ifBlank { "Custom" },
                            description = obj.optString("description").ifBlank { "Saved custom preset" },
                            instruction = instruction,
                            accentHex = obj.optString("accentHex").ifBlank { "#F48FB1" },
                            isCustom = true
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
