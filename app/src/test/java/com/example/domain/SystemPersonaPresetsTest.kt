package com.example.domain

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ArenaDatabase
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SystemPersonaPresetsTest {

    private lateinit var db: ArenaDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, ArenaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `resolveEffectiveInstructions handles disabled default built-in custom and combined`() {
        val customPreset = SystemPersonaPresets.createCustomPreset(
            name = "Kotlin Reviewer",
            instruction = "Review diffs for null safety and coroutine cancellation."
        )
        val customs = listOf(customPreset)

        // Disabled returns empty pair
        assertEquals(
            "" to "",
            SystemPersonaPresets.resolveEffectiveInstructions(
                enabled = false,
                activePresetId = "preset_architect",
                customInstructions = "Always use bullet points",
                customPresets = customs
            )
        )

        // Default balanced with no custom text returns empty pair
        assertEquals(
            "" to "",
            SystemPersonaPresets.resolveEffectiveInstructions(
                enabled = true,
                activePresetId = SystemPersonaPresets.DEFAULT_PRESET_ID,
                customInstructions = "   ",
                customPresets = customs
            )
        )

        // Built-in preset only
        val (archLabel, archInstr) = SystemPersonaPresets.resolveEffectiveInstructions(
            enabled = true,
            activePresetId = "preset_architect",
            customInstructions = "",
            customPresets = customs
        )
        assertEquals("Code Architect", archLabel)
        assertTrue(archInstr.contains("senior software architect"))

        // Custom text only on default preset
        val (balLabel, balInstr) = SystemPersonaPresets.resolveEffectiveInstructions(
            enabled = true,
            activePresetId = SystemPersonaPresets.DEFAULT_PRESET_ID,
            customInstructions = "Answer in metric units.",
            customPresets = customs
        )
        assertEquals("Balanced", balLabel)
        assertEquals("Answer in metric units.", balInstr)

        // Combined preset + custom directive
        val (combLabel, combInstr) = SystemPersonaPresets.resolveEffectiveInstructions(
            enabled = true,
            activePresetId = customPreset.id,
            customInstructions = "Include complexity O-notation.",
            customPresets = customs
        )
        assertEquals("Kotlin Reviewer", combLabel)
        assertTrue(combInstr.contains("null safety"))
        assertTrue(combInstr.contains("Additional user directives:"))
        assertTrue(combInstr.contains("Include complexity O-notation."))
    }

    @Test
    fun `custom presets serialize and parse round-trip cleanly`() {
        val created = SystemPersonaPresets.createCustomPreset(
            name = "Security Auditor",
            instruction = "Check every endpoint for auth and input validation.",
            shortTag = "Sec",
            description = "Security-focused review",
            accentHex = "#F28B82"
        )
        val json = SystemPersonaPresets.serializeCustomPresets(
            SystemPersonaPresets.builtInPresets + created
        )
        val parsed = SystemPersonaPresets.parseCustomPresets(json)

        assertEquals(1, parsed.size)
        val restored = parsed.first()
        assertEquals(created.id, restored.id)
        assertEquals("Security Auditor", restored.name)
        assertEquals("Sec", restored.shortTag)
        assertEquals("#F28B82", restored.accentHex)
        assertTrue(restored.isCustom)

        assertTrue(SystemPersonaPresets.parseCustomPresets("not-json").isEmpty())
    }

    @Test
    fun `MemoryEngine injects global persona instructions while preserving neutral base line`() = runTest {
        val engine = MemoryEngine(db)

        val baseline = engine.buildContextPackage(
            userQuery = "What is the capital of France?",
            conversationId = "c_base",
            project = null,
            agent = null,
            includeGlobalMemories = false,
            includeDocuments = false,
            isPrivateMode = true
        )
        assertTrue(
            baseline.systemPrompt.contains(
                "You are Arena Studio, a helpful AI assistant. Answer the user's request directly and concisely."
            )
        )
        assertFalse(baseline.systemPrompt.contains("GLOBAL SYSTEM INSTRUCTIONS"))

        val withPersona = engine.buildContextPackage(
            userQuery = "What is the capital of France?",
            conversationId = "c_persona",
            project = null,
            agent = null,
            includeGlobalMemories = false,
            includeDocuments = false,
            isPrivateMode = true,
            globalSystemInstructions = "Give the answer in one short sentence.",
            activePersonaName = "Ultra-Concise"
        )
        assertTrue(
            withPersona.systemPrompt.contains(
                "You are Arena Studio, a helpful AI assistant. Answer the user's request directly and concisely."
            )
        )
        assertTrue(withPersona.systemPrompt.contains("[GLOBAL SYSTEM INSTRUCTIONS — Ultra-Concise]"))
        assertTrue(withPersona.systemPrompt.contains("Give the answer in one short sentence."))

        val inspected = JSONObject(withPersona.inspectableJson)
        assertEquals("Ultra-Concise", inspected.getString("persona"))
        assertEquals("Give the answer in one short sentence.".length, inspected.getInt("globalInstructionsChars"))
    }
}
