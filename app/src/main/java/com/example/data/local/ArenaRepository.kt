package com.example.data.local

import android.content.Context
import android.database.Cursor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class UniversalSearchResult(
    val type: String, // "CHAT", "MEMORY", "PROJECT", "DOCUMENT", "RESEARCH", "TASK", "DECISION"
    val id: String,
    val title: String,
    val snippet: String,
    val projectId: String? = null
)

data class StorageMetrics(
    val databaseBytes: Long,
    val documentsBytes: Long,
    val totalAppBytes: Long,
    val deviceFreeBytes: Long
)

class ArenaRepository(
    private val context: Context,
    val db: ArenaDatabase
) {
    val providers: Flow<List<ProviderEntity>> = db.providerDao().observeAll()
    val projects: Flow<List<ProjectEntity>> = db.projectDao().observeAll()
    val conversations: Flow<List<ConversationEntity>> = db.conversationDao().observeAll()
    val queuedMessages: Flow<List<MessageEntity>> = db.messageDao().observeQueued()
    val memories: Flow<List<MemoryEntity>> = db.memoryDao().observeAll()
    val pendingMemories: Flow<List<MemoryEntity>> = db.memoryDao().observePending()
    val documents: Flow<List<DocumentEntity>> = db.documentDao().observeAll()
    val researchItems: Flow<List<ResearchItemEntity>> = db.researchDao().observeAll()
    val agents: Flow<List<AgentEntity>> = db.agentDao().observeAll()
    val tasks: Flow<List<TaskEntity>> = db.taskDao().observeAll()
    val decisions: Flow<List<DecisionEntity>> = db.decisionDao().observeAll()
    val activities: Flow<List<ActivityEntity>> = db.activityDao().observeRecent()
    val promptTemplates: Flow<List<PromptTemplateEntity>> = db.promptTemplateDao().observeAll()
    val knowledgeEdges: Flow<List<KnowledgeEdgeEntity>> = db.knowledgeEdgeDao().observeAll()
    val localModelCatalog: Flow<List<LocalModelCatalogEntity>> = db.localModelCatalogDao().observeAll()
    val conversationStats: Flow<List<ConversationStatsRow>> = db.messageDao().observeConversationStats()

    fun observeMessages(conversationId: String): Flow<List<MessageEntity>> =
        db.messageDao().observeForConversation(conversationId)

    suspend fun ensureDefaultsSeeded() = withContext(Dispatchers.IO) {
        db.providerDao().insertAllIgnore(DefaultCatalogSeeds.defaultProviders)
        db.agentDao().insertAllIgnore(DefaultCatalogSeeds.defaultAgents)
        db.localModelCatalogDao().insertAllIgnore(DefaultCatalogSeeds.defaultLocalModelCatalog)
    }

    suspend fun logActivity(type: String, title: String, detail: String = "", projectId: String? = null) {
        db.activityDao().insert(
            ActivityEntity(
                id = "act_${UUID.randomUUID()}",
                projectId = projectId,
                type = type,
                title = title,
                detail = detail,
                timestamp = System.currentTimeMillis()
            )
        )
    }

    suspend fun addEdge(
        sourceType: String, sourceId: String, sourceLabel: String,
        targetType: String, targetId: String, targetLabel: String,
        relation: String
    ) {
        db.knowledgeEdgeDao().upsert(
            KnowledgeEdgeEntity(
                id = "edge_${sourceId}_${targetId}_${relation.hashCode()}",
                sourceType = sourceType,
                sourceId = sourceId,
                sourceLabel = sourceLabel,
                targetType = targetType,
                targetId = targetId,
                targetLabel = targetLabel,
                relation = relation
            )
        )
    }

    suspend fun runIntegrityCheck(): String = withContext(Dispatchers.IO) {
        var cursor: Cursor? = null
        try {
            cursor = db.openHelper.readableDatabase.query("PRAGMA integrity_check")
            if (cursor.moveToFirst()) {
                val res = cursor.getString(0)
                if (res.equals("ok", ignoreCase = true)) "OK — SQLite integrity verified"
                else "Issue: $res"
            } else {
                "Unknown status"
            }
        } catch (e: Exception) {
            "Error: ${e.message ?: "check failed"}"
        } finally {
            cursor?.close()
        }
    }

    suspend fun computeStorageMetrics(): StorageMetrics = withContext(Dispatchers.IO) {
        val dbFile = context.getDatabasePath("arena_studio.db")
        val dbWal = File(dbFile.path + "-wal")
        val dbShm = File(dbFile.path + "-shm")
        val dbBytes = (if (dbFile.exists()) dbFile.length() else 0L) +
            (if (dbWal.exists()) dbWal.length() else 0L) +
            (if (dbShm.exists()) dbShm.length() else 0L)

        val docsDir = File(context.filesDir, "documents")
        val docBytes = if (docsDir.exists()) {
            docsDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        } else 0L

        StorageMetrics(
            databaseBytes = dbBytes,
            documentsBytes = docBytes,
            totalAppBytes = dbBytes + docBytes,
            deviceFreeBytes = context.filesDir.usableSpace
        )
    }

    suspend fun universalSearch(rawQuery: String): List<UniversalSearchResult> = withContext(Dispatchers.IO) {
        val q = rawQuery.trim().lowercase()
        if (q.length < 2) return@withContext emptyList()
        val results = mutableListOf<UniversalSearchResult>()

        db.conversationDao().getAll().filter {
            it.title.lowercase().contains(q) || it.tagsCsv.lowercase().contains(q)
        }.take(10).forEach {
            results.add(UniversalSearchResult("CHAT", it.id, it.title, it.tagsCsv.ifBlank { "Conversation" }, it.projectId))
        }

        db.messageDao().getRecent(300).filter {
            it.content.lowercase().contains(q)
        }.take(10).forEach { msg ->
            results.add(
                UniversalSearchResult(
                    "CHAT",
                    msg.conversationId,
                    "Message match (${msg.role})",
                    msg.content.replace('\n', ' ').take(120)
                )
            )
        }

        db.memoryDao().getAll().filter {
            it.title.lowercase().contains(q) || it.content.lowercase().contains(q) || it.tagsCsv.lowercase().contains(q)
        }.take(12).forEach {
            results.add(UniversalSearchResult("MEMORY", it.id, it.title, it.content.take(120), it.projectId))
        }

        db.projectDao().getAll().filter {
            it.name.lowercase().contains(q) || it.description.lowercase().contains(q) || it.instructions.lowercase().contains(q)
        }.take(8).forEach {
            results.add(UniversalSearchResult("PROJECT", it.id, it.name, it.description.ifBlank { it.category }, it.id))
        }

        db.documentDao().getAll().filter {
            it.title.lowercase().contains(q) || it.extractedText.lowercase().contains(q)
        }.take(10).forEach {
            val idx = it.extractedText.lowercase().indexOf(q)
            val snippet = if (idx >= 0) {
                val start = (idx - 35).coerceAtLeast(0)
                val end = (idx + 85).coerceAtMost(it.extractedText.length)
                it.extractedText.substring(start, end).replace('\n', ' ')
            } else it.summary.take(120)
            results.add(UniversalSearchResult("DOCUMENT", it.id, it.title, snippet, it.projectId))
        }

        db.researchDao().getAll().filter {
            it.query.lowercase().contains(q) || it.summary.lowercase().contains(q) || it.keyFindings.lowercase().contains(q)
        }.take(8).forEach {
            results.add(UniversalSearchResult("RESEARCH", it.id, it.query, it.summary.take(120), it.projectId))
        }

        db.taskDao().getAll().filter {
            it.title.lowercase().contains(q) || it.notes.lowercase().contains(q)
        }.take(8).forEach {
            results.add(UniversalSearchResult("TASK", it.id, it.title, it.notes.ifBlank { if (it.isCompleted) "Completed" else "Open" }, it.projectId))
        }

        db.decisionDao().getAll().filter {
            it.title.lowercase().contains(q) || it.rationale.lowercase().contains(q)
        }.take(8).forEach {
            results.add(UniversalSearchResult("DECISION", it.id, it.title, it.rationale.take(120), it.projectId))
        }

        results
    }

    suspend fun clearAllUserData() = withContext(Dispatchers.IO) {
        db.messageDao().getAll().forEach { db.messageDao().deleteById(it.id) }
        db.conversationDao().getAll().forEach { db.conversationDao().deleteById(it.id) }
        db.memoryDao().getAll().forEach { db.memoryDao().deleteById(it.id) }
        db.documentDao().getAll().forEach {
            if (it.localPath.isNotBlank()) runCatching { File(it.localPath).delete() }
            db.documentDao().deleteById(it.id)
        }
        db.researchDao().getAll().forEach { db.researchDao().deleteById(it.id) }
        db.taskDao().getAll().forEach { db.taskDao().deleteById(it.id) }
        db.decisionDao().getAll().forEach { db.decisionDao().deleteById(it.id) }
        db.knowledgeEdgeDao().getAll().forEach { db.knowledgeEdgeDao().deleteById(it.id) }
        db.projectDao().getAll().forEach { db.projectDao().deleteById(it.id) }
        db.promptTemplateDao().getAll().forEach { db.promptTemplateDao().deleteById(it.id) }
        db.activityDao().clear()
    }
}
