package com.example.firebase

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ArenaDatabase
import com.example.data.local.ConversationEntity
import com.example.data.local.DefaultCatalogSeeds
import com.example.data.local.MessageEntity
import com.example.domain.MemoryEngine
import com.example.network.ChatPayloadMessage
import com.example.ui.assembleChatPayload
import com.google.firebase.ai.type.TextPart
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ChatPromptPipelineTest {

    private lateinit var db: ArenaDatabase
    private lateinit var memoryEngine: MemoryEngine

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, ArenaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        memoryEngine = MemoryEngine(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `updating conversation title or timestamp via upsert preserves all messages in Room`() = runBlocking {
        val convo = ConversationEntity(
            id = "conv_new",
            title = "New conversation",
            providerId = "prov_firebase_ai",
            modelId = "gemini-4-hydrogen"
        )
        db.conversationDao().upsert(convo)

        val userMsg = MessageEntity(
            id = "msg_1",
            conversationId = convo.id,
            role = "user",
            content = "What is the capital of France?",
            status = "SENT",
            createdAt = 1000L
        )
        db.messageDao().upsert(userMsg)

        // Updating parent ConversationEntity (e.g., setting chat title) must NOT cascade-delete child messages
        db.conversationDao().upsert(
            convo.copy(title = "What is the capital of France?", updatedAt = 2000L)
        )

        val stored = db.messageDao().getForConversation(convo.id)
        assertEquals(1, stored.size)
        assertEquals("What is the capital of France?", stored.single().content)
        assertEquals("user", stored.single().role)
    }

    @Test
    fun `new chat prompt for capital of France builds Gemini payload with user prompt as final turn`() = runBlocking {
        val question = "What is the capital of France?"
        val convo = ConversationEntity(
            id = "conv_france_new",
            title = "New conversation",
            providerId = "prov_firebase_ai",
            modelId = "gemini-4-hydrogen"
        )
        db.conversationDao().upsert(convo)

        val userMsg = MessageEntity(
            id = "msg_u1",
            conversationId = convo.id,
            role = "user",
            content = question,
            status = "SENT",
            createdAt = 1000L
        )
        db.conversationDao().upsert(convo.copy(title = question, updatedAt = 1001L))
        db.messageDao().upsert(userMsg)

        val contextPkg = memoryEngine.buildContextPackage(
            userQuery = question,
            conversationId = convo.id,
            project = null,
            agent = null,
            includeGlobalMemories = true,
            includeDocuments = true,
            attachedDocIds = emptySet(),
            isPrivateMode = false
        )

        assertFalse(contextPkg.systemPrompt.contains("How can I help", ignoreCase = true))

        val rawHistory = db.messageDao().getForConversation(convo.id)
            .filter { it.id != userMsg.id && it.status == "SENT" }
            .map { ChatPayloadMessage(it.role, it.content) }

        val chatMessages = assembleChatPayload(contextPkg.systemPrompt, rawHistory, userMsg.content)
        val geminiPayload = buildGeminiRequestPayload(chatMessages)

        assertNotNull(geminiPayload.systemInstruction)
        assertTrue(geminiPayload.systemInstruction!!.contains("Answer the user's request directly"))
        assertEquals(1, geminiPayload.contents.size)
        assertEquals("user", geminiPayload.contents.last().role)
        val textPart = geminiPayload.contents.last().parts.first() as TextPart
        assertEquals(question, textPart.text)
    }

    @Test
    fun `existing chat preserves prior history and ends with latest user question`() = runBlocking {
        val convo = ConversationEntity(
            id = "conv_existing",
            title = "Geography",
            providerId = "prov_firebase_ai",
            modelId = "gemini-3.5-flash-lite"
        )
        db.conversationDao().upsert(convo)
        db.messageDao().upsertAll(
            listOf(
                MessageEntity(id = "m1", conversationId = convo.id, role = "user", content = "Hi, quick question", status = "SENT", createdAt = 100L),
                MessageEntity(id = "m2", conversationId = convo.id, role = "assistant", content = "Sure, go ahead.", status = "SENT", createdAt = 200L)
            )
        )

        val latestQuestion = "What is the capital of France?"
        val latestMsg = MessageEntity(
            id = "m3",
            conversationId = convo.id,
            role = "user",
            content = latestQuestion,
            status = "SENT",
            createdAt = 300L
        )
        db.conversationDao().upsert(convo.copy(updatedAt = 300L))
        db.messageDao().upsert(latestMsg)

        val priorHistory = db.messageDao().getForConversation(convo.id)
            .filter { it.id != latestMsg.id && it.status == "SENT" }
            .map { ChatPayloadMessage(it.role, it.content) }

        val chatMessages = assembleChatPayload("You are Arena Studio, a helpful AI assistant.", priorHistory, latestMsg.content)
        val geminiPayload = buildGeminiRequestPayload(chatMessages)

        assertEquals(3, geminiPayload.contents.size)
        assertEquals(listOf("user", "model", "user"), geminiPayload.contents.map { it.role })
        assertEquals("Hi, quick question", (geminiPayload.contents[0].parts.first() as TextPart).text)
        assertEquals("Sure, go ahead.", (geminiPayload.contents[1].parts.first() as TextPart).text)
        assertEquals(latestQuestion, (geminiPayload.contents[2].parts.first() as TextPart).text)
    }

    @Test
    fun `buildGeminiRequestPayload rejects missing user prompt instead of sending system prompt or Hello`() {
        try {
            buildGeminiRequestPayload(
                listOf(ChatPayloadMessage("system", "You are Arena Studio, a helpful AI assistant."))
            )
            fail("Expected IllegalArgumentException when no user message is present")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("user message"))
        }
    }

    @Test
    fun `firebase ai logic default models remain preserved in catalog`() {
        val firebaseProvider = DefaultCatalogSeeds.defaultProviders.first { it.providerType == "FIREBASE_AI_LOGIC" }
        assertEquals("gemini-4-hydrogen", firebaseProvider.modelId)
        assertTrue(firebaseProvider.availableModelsCsv.contains("gemini-3.5-flash-lite"))
    }
}
