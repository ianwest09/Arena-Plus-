package com.example.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AnthropicRoutingTest {

    @Test
    fun buildAnthropicRequestPayload_extractsSystemAndMergesConsecutiveRoles() {
        val messages = listOf(
            ChatPayloadMessage("system", "Be concise."),
            ChatPayloadMessage("system", "Cite sources."),
            ChatPayloadMessage("assistant", "Stale leading reply should be dropped."),
            ChatPayloadMessage("user", "Part 1"),
            ChatPayloadMessage("user", "Part 2"),
            ChatPayloadMessage("assistant", "Okay."),
            ChatPayloadMessage("user", "What is the capital of France?")
        )

        val payload = buildAnthropicRequestPayload(
            modelId = "claude-sonnet-4-20250514",
            messages = messages,
            temperature = 1.6f, // should clamp to 1.0
            maxOutputTokens = 4096,
            streaming = true
        )

        assertEquals("claude-sonnet-4-20250514", payload.getString("model"))
        assertEquals("Be concise.\n\nCite sources.", payload.getString("system"))
        assertEquals(4096, payload.getInt("max_tokens"))
        assertEquals(1.0, payload.getDouble("temperature"), 0.001)
        assertFalse("top_p should be omitted when temperature is sent", payload.has("top_p"))
        assertTrue(payload.getBoolean("stream"))

        val arr = payload.getJSONArray("messages")
        assertEquals(3, arr.length())
        assertEquals("user", arr.getJSONObject(0).getString("role"))
        assertEquals("Part 1\n\nPart 2", arr.getJSONObject(0).getString("content"))
        assertEquals("assistant", arr.getJSONObject(1).getString("role"))
        assertEquals("user", arr.getJSONObject(2).getString("role"))
        assertEquals("What is the capital of France?", arr.getJSONObject(2).getString("content"))
    }

    @Test
    fun parseAnthropicSseLine_parsesStartDeltaUsageStopAndError() {
        val start = parseAnthropicSseLine(
            """{"type":"message_start","message":{"model":"claude-3-5-haiku-latest","usage":{"input_tokens":42}}}"""
        )
        assertTrue(start is AnthropicSseEvent.MessageStart)
        assertEquals("claude-3-5-haiku-latest", (start as AnthropicSseEvent.MessageStart).model)
        assertEquals(42, start.inputTokens)

        val delta = parseAnthropicSseLine(
            """{"type":"content_block_delta","delta":{"type":"text_delta","text":"Paris"}}"""
        )
        assertTrue(delta is AnthropicSseEvent.TextDelta)
        assertEquals("Paris", (delta as AnthropicSseEvent.TextDelta).text)

        val usage = parseAnthropicSseLine(
            """{"type":"message_delta","usage":{"output_tokens":18}}"""
        )
        assertTrue(usage is AnthropicSseEvent.MessageDelta)
        assertEquals(18, (usage as AnthropicSseEvent.MessageDelta).outputTokens)

        val stop = parseAnthropicSseLine("""{"type":"message_stop"}""")
        assertTrue(stop is AnthropicSseEvent.MessageStop)

        val err = parseAnthropicSseLine(
            """{"type":"error","error":{"message":"Overloaded"}}"""
        )
        assertTrue(err is AnthropicSseEvent.Error)
        assertEquals("Overloaded", (err as AnthropicSseEvent.Error).message)
    }

    @Test
    fun parseAnthropicNonStreamingResponse_concatenatesTextBlocks() {
        val raw = """
            {
              "model": "claude-sonnet-4-20250514",
              "content": [
                {"type": "text", "text": "The capital "},
                {"type": "text", "text": "is Paris."}
              ],
              "usage": {"input_tokens": 15, "output_tokens": 6}
            }
        """.trimIndent()

        val parsed = parseAnthropicNonStreamingResponse(raw, "fallback")
        assertNotNull(parsed)
        assertEquals("claude-sonnet-4-20250514", parsed!!.model)
        assertEquals("The capital is Paris.", parsed.text)
        assertEquals(15, parsed.inputTokens)
        assertEquals(6, parsed.outputTokens)
    }
}
