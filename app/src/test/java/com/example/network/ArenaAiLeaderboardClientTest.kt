package com.example.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ArenaAiLeaderboardClientTest {

    @Test
    fun `parseLeaderboardJson supports top-level array and computes CI and fallback ranks`() {
        val raw = """
            [
              {
                "model_name": "model-alpha",
                "organization": "Alpha Lab",
                "rating": 1412.5,
                "rating_upper": 1420.5,
                "rating_lower": 1404.5,
                "vote_count": 12400,
                "license": "Proprietary"
              },
              {
                "model": "model-beta",
                "provider": "Beta Open",
                "score": 1430.0,
                "ci": "±6",
                "votes": 9800,
                "access": "Apache-2.0"
              }
            ]
        """.trimIndent()

        val entries = ArenaAiLeaderboardClient.parseLeaderboardJson(raw, "text")
        assertEquals(2, entries.size)
        // Sorted by rating descending when no explicit rank is present
        assertEquals(1, entries[0].rank)
        assertEquals("model-beta", entries[0].modelName)
        assertEquals("Beta Open", entries[0].organization)
        assertEquals("±6", entries[0].confidenceInterval)
        assertEquals(9800L, entries[0].votes)
        assertEquals("Apache-2.0", entries[0].license)

        assertEquals(2, entries[1].rank)
        assertEquals("model-alpha", entries[1].modelName)
        assertEquals("±8", entries[1].confidenceInterval)
        assertEquals(12400L, entries[1].votes)
    }

    @Test
    fun `parseLeaderboardJson supports data wrapper and category-keyed objects`() {
        val wrapped = """
            {
              "data": [
                { "rank": 2, "name": "second-model", "elo": 1350, "battles": 500 },
                { "rank": 1, "name": "first-model", "elo": 1390, "battles": 900 }
              ]
            }
        """.trimIndent()
        val parsedWrapped = ArenaAiLeaderboardClient.parseLeaderboardJson(wrapped, "text")
        assertEquals(listOf("first-model", "second-model"), parsedWrapped.map { it.modelName })

        val categoryKeyed = """
            {
              "text": [{ "name": "text-champ", "rating": 1400 }],
              "coding": [{ "name": "coding-champ", "rating": 1455 }]
            }
        """.trimIndent()
        val parsedCoding = ArenaAiLeaderboardClient.parseLeaderboardJson(categoryKeyed, "coding")
        assertEquals(1, parsedCoding.size)
        assertEquals("coding-champ", parsedCoding.first().modelName)
    }

    @Test
    fun `parseLeaderboardJson returns empty list for blank or malformed JSON`() {
        assertTrue(ArenaAiLeaderboardClient.parseLeaderboardJson("", "text").isEmpty())
        assertTrue(ArenaAiLeaderboardClient.parseLeaderboardJson("   ", "text").isEmpty())
        assertTrue(ArenaAiLeaderboardClient.parseLeaderboardJson("{bad json", "text").isEmpty())
        assertTrue(ArenaAiLeaderboardClient.parseLeaderboardJson("{}", "text").isEmpty())
    }

    @Test
    fun `isAllowedArenaHost strictly enforces Arena and auth allowlist`() {
        assertTrue(ArenaAiLeaderboardClient.isAllowedArenaHost("arena.ai"))
        assertTrue(ArenaAiLeaderboardClient.isAllowedArenaHost("chat.arena.ai"))
        assertTrue(ArenaAiLeaderboardClient.isAllowedArenaHost("lmarena.ai"))
        assertTrue(ArenaAiLeaderboardClient.isAllowedArenaHost("sub.lmarena.ai"))
        assertTrue(ArenaAiLeaderboardClient.isAllowedArenaHost("accounts.google.com"))
        assertTrue(ArenaAiLeaderboardClient.isAllowedArenaHost("challenges.cloudflare.com"))

        assertFalse(ArenaAiLeaderboardClient.isAllowedArenaHost(null))
        assertFalse(ArenaAiLeaderboardClient.isAllowedArenaHost(""))
        assertFalse(ArenaAiLeaderboardClient.isAllowedArenaHost("evil-arena.ai"))
        assertFalse(ArenaAiLeaderboardClient.isAllowedArenaHost("arena.ai.evil.com"))
        assertFalse(ArenaAiLeaderboardClient.isAllowedArenaHost("example.com"))
    }
}
