package com.example.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechManagerUtilsTest {

    @Test
    fun stripMarkdownForSpeech_removesFormattingAndCodeBlocks() {
        val raw = """
            # Release Notes
            We shipped **variable speed** and *voice selection*!
            See [Docs](https://example.com/docs) for details.
            ```kotlin
            val secret = 42
            ```
            - First item
            - Second `inline_code` item
        """.trimIndent()

        val clean = stripMarkdownForSpeech(raw)
        assertFalse(clean.contains("**"))
        assertFalse(clean.contains("```"))
        assertFalse(clean.contains("val secret = 42"))
        assertFalse(clean.contains("https://example.com"))
        assertTrue(clean.contains("Release Notes"))
        assertTrue(clean.contains("variable speed"))
        assertTrue(clean.contains("Docs"))
        assertTrue(clean.contains("code block omitted."))
        assertTrue(clean.contains("inline_code"))
    }

    @Test
    fun formatTtsVoiceLabel_formatsOfflineAndOnlineClearly() {
        assertEquals(
            "en-US • Sfg (Offline)",
            formatTtsVoiceLabel("en-us-x-sfg", "en-US", isNetwork = false)
        )
        assertEquals(
            "en-GB • Local (Online)",
            formatTtsVoiceLabel("en-gb-x-rjs#local", "en-GB", isNetwork = true)
        )
    }
}
