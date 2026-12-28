package com.example.ui.screens

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ArenaDatabase
import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import com.example.ui.components.ArenaBattleGroupView
import com.example.ui.theme.ArenaStudioTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ChatFeedAndArenaDbTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var db: ArenaDatabase

    @Before
    fun setupDb() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, ArenaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDownDb() {
        db.close()
    }

    @Test
    fun `buildChatFeedEntries groups arena siblings by slot and filters by search query`() {
        val messages = listOf(
            MessageEntity(id = "u1", conversationId = "c1", role = "USER", content = "Compare sorting algorithms", createdAt = 100L),
            MessageEntity(id = "a1", conversationId = "c1", role = "ASSISTANT", content = "Quicksort uses O(n log n)", modelId = "gemini-4-hydrogen", arenaGroupId = "grp_1", arenaSlotIndex = 1, createdAt = 101L),
            MessageEntity(id = "a0", conversationId = "c1", role = "ASSISTANT", content = "Mergesort is stable", modelId = "llama-3.3-70b", arenaGroupId = "grp_1", arenaSlotIndex = 0, createdAt = 101L),
            MessageEntity(id = "u2", conversationId = "c1", role = "USER", content = "Thanks!", createdAt = 200L)
        )

        val entries = buildChatFeedEntries(messages, "")
        assertEquals(3, entries.size)
        assertTrue(entries[0] is ChatFeedEntry.Single)
        val group = entries[1] as ChatFeedEntry.ArenaGroup
        assertEquals("grp_1", group.groupId)
        assertEquals(listOf("a0", "a1"), group.contenders.map { it.id })
        assertTrue(entries[2] is ChatFeedEntry.Single)

        val filtered = buildChatFeedEntries(messages, "mergesort")
        assertEquals(1, filtered.size)
        assertEquals("grp_1", (filtered[0] as ChatFeedEntry.ArenaGroup).groupId)
    }

    @Test
    fun `room dao queries arena group contenders and conversation stats accurately`() = runBlocking {
        db.conversationDao().upsert(ConversationEntity(id = "c1", title = "Arena Test"))
        db.messageDao().upsertAll(
            listOf(
                MessageEntity(id = "m1", conversationId = "c1", role = "USER", content = "Prompt", createdAt = 100L),
                MessageEntity(id = "m2", conversationId = "c1", role = "ASSISTANT", content = "Model B", modelId = "model-b", arenaGroupId = "g1", arenaSlotIndex = 1, arenaVote = "", createdAt = 101L),
                MessageEntity(id = "m3", conversationId = "c1", role = "ASSISTANT", content = "Model A", modelId = "model-a", arenaGroupId = "g1", arenaSlotIndex = 0, arenaVote = "WINNER", createdAt = 101L)
            )
        )

        val group = db.messageDao().getForArenaGroup("g1")
        assertEquals(listOf("m3", "m2"), group.map { it.id })

        val stats = db.messageDao().observeConversationStats().first()
        assertEquals(1, stats.size)
        assertEquals("c1", stats[0].conversationId)
        assertEquals(3, stats[0].messageCount)
        assertEquals(101L, stats[0].lastMessageAt)
    }

    @Test
    fun `ArenaBattleGroupView switches tabs and triggers winner vote`() {
        var votedId = ""
        val contenders = listOf(
            MessageEntity(id = "c_0", conversationId = "c1", role = "ASSISTANT", content = "**Alpha** answer", providerName = "Google", modelId = "gemini-4-hydrogen", arenaGroupId = "grp", arenaSlotIndex = 0, status = "SENT"),
            MessageEntity(id = "c_1", conversationId = "c1", role = "ASSISTANT", content = "**Beta** answer", providerName = "OpenRouter", modelId = "gpt-4o", arenaGroupId = "grp", arenaSlotIndex = 1, status = "SENT")
        )

        composeTestRule.setContent {
            ArenaStudioTheme {
                ArenaBattleGroupView(
                    contenders = contenders,
                    onVoteWinner = { votedId = it.id },
                    onCopy = {},
                    onSpeak = {},
                    onSpeechify = {},
                    onShare = {},
                    onBranch = {},
                    onInspectContext = {},
                    onNotify = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Alpha answer", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("arena_tab_1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Beta answer", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("arena_vote_c_1").performClick()
        composeTestRule.waitForIdle()
        assertEquals("c_1", votedId)
    }
}
