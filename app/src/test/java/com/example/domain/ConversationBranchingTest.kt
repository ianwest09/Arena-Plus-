package com.example.domain

import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ConversationBranchingTest {

    @Test
    fun testConversationForkPreservesHistoryAndAssignsParentage() {
        val rootConvo = ConversationEntity(
            id = "conv_root",
            title = "Architecture Exploration",
            modelId = "gemini-2.5-flash",
            createdAt = 1000L,
            updatedAt = 1000L
        )

        val messages = listOf(
            MessageEntity(id = "m1", conversationId = "conv_root", role = "user", content = "Question 1", createdAt = 1100L),
            MessageEntity(id = "m2", conversationId = "conv_root", role = "assistant", content = "Answer 1", createdAt = 1200L),
            MessageEntity(id = "m3", conversationId = "conv_root", role = "user", content = "Question 2 (to edit)", createdAt = 1300L),
            MessageEntity(id = "m4", conversationId = "conv_root", role = "assistant", content = "Answer 2", createdAt = 1400L)
        )

        // Fork from m3 with edited content
        val forkMessage = messages.first { it.id == "m3" }
        val priorMessages = messages.filter { it.createdAt < forkMessage.createdAt }
        assertEquals(2, priorMessages.size)

        val newConvoId = "conv_${UUID.randomUUID()}"
        val forkedConvo = rootConvo.copy(
            id = newConvoId,
            title = "${rootConvo.title} (fork)",
            parentConversationId = rootConvo.id,
            branchedFromMessageId = forkMessage.id,
            createdAt = 1500L,
            updatedAt = 1500L
        )

        assertEquals(rootConvo.id, forkedConvo.parentConversationId)
        assertEquals(forkMessage.id, forkedConvo.branchedFromMessageId)
        assertTrue(forkedConvo.title.contains("(fork)"))
        assertNotEquals(rootConvo.id, forkedConvo.id)

        // Clone prior messages to new convo
        val clonedPrior = priorMessages.map { it.copy(id = "msg_${UUID.randomUUID()}", conversationId = newConvoId) }
        assertEquals(2, clonedPrior.size)
        assertTrue(clonedPrior.all { it.conversationId == newConvoId })

        // New edited message in fork
        val editedPrompt = "Alternate Question 2"
        val newForkMsg = MessageEntity(
            id = "msg_fork_new",
            conversationId = newConvoId,
            role = "user",
            content = editedPrompt,
            createdAt = 1510L
        )
        assertEquals("Alternate Question 2", newForkMsg.content)
        assertEquals(newConvoId, newForkMsg.conversationId)
    }

    @Test
    fun testAlternateAssistantForkBranchesFromPrecedingUserPrompt() {
        val rootConvo = ConversationEntity(
            id = "conv_parent",
            title = "Creative Writing",
            modelId = "claude-3-7-sonnet"
        )

        val msgs = listOf(
            MessageEntity(id = "m1", conversationId = "conv_parent", role = "user", content = "Write a haiku", createdAt = 2000L),
            MessageEntity(id = "m2", conversationId = "conv_parent", role = "assistant", content = "First haiku answer", createdAt = 2100L)
        )

        val targetAssistant = msgs.first { it.id == "m2" }
        val precedingUser = msgs.filter { it.role == "user" && it.createdAt <= targetAssistant.createdAt }
            .maxByOrNull { it.createdAt }

        assertNotNull(precedingUser)
        assertEquals("Write a haiku", precedingUser?.content)

        val alternateConvoId = "conv_alt_123"
        val alternateConvo = rootConvo.copy(
            id = alternateConvoId,
            title = "${rootConvo.title} (alternate)",
            parentConversationId = rootConvo.id,
            branchedFromMessageId = targetAssistant.id,
            modelId = "gpt-4o"
        )

        assertEquals("conv_parent", alternateConvo.parentConversationId)
        assertEquals("m2", alternateConvo.branchedFromMessageId)
        assertEquals("gpt-4o", alternateConvo.modelId)
    }
}
