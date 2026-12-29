package com.example.data.local

import android.content.Context
import android.database.Cursor
import androidx.room.withTransaction
import com.example.domain.DocumentSearchResult
import com.example.domain.DocumentSearchUtils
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
    val assistantTelemetry: Flow<List<MessageEntity>> = db.messageDao().observeAssistantTelemetry()

    fun observeMessages(conversationId: String): Flow<List<MessageEntity>> =
        db.messageDao().observeForConversation(conversationId)

    suspend fun ensureDefaultsSeeded() = withContext(Dispatchers.IO) {
        db.providerDao().insertAllIgnore(DefaultCatalogSeeds.defaultProviders)
        db.agentDao().insertAllIgnore(DefaultCatalogSeeds.defaultAgents)
        db.localModelCatalogDao().insertAllIgnore(DefaultCatalogSeeds.defaultLocalModelCatalog)
        if (db.promptTemplateDao().count() == 0) {
            db.promptTemplateDao().insertAllIgnore(com.example.domain.PromptTemplateEngine.starterBenchmarkTemplates)
        }
        ensureDocumentFtsSynced()
    }

    suspend fun restoreStarterTemplates() = withContext(Dispatchers.IO) {
        db.promptTemplateDao().insertAllIgnore(com.example.domain.PromptTemplateEngine.starterBenchmarkTemplates)
    }

    suspend fun resetProviderTelemetry() = withContext(Dispatchers.IO) {
        val all = db.providerDao().getAll()
        all.forEach { p ->
            db.providerDao().upsert(
                p.copy(
                    totalInputTokens = 0L,
                    totalOutputTokens = 0L,
                    requestCount = 0,
                    errorCount = 0,
                    lastLatencyMs = 0L
                )
            )
        }
    }

    suspend fun upsertDocumentAndIndex(doc: DocumentEntity) = withContext(Dispatchers.IO) {
        db.withTransaction {
            db.documentDao().upsert(doc)
            db.documentFtsDao().deleteByDocId(doc.id)
            db.documentFtsDao().insert(doc.toFtsEntity())
        }
    }

    suspend fun deleteDocumentAndIndex(docId: String) = withContext(Dispatchers.IO) {
        db.withTransaction {
            db.documentDao().deleteById(docId)
            db.documentFtsDao().deleteByDocId(docId)
        }
    }

    suspend fun rebuildDocumentFtsIndex(): Int = withContext(Dispatchers.IO) {
        val docs = db.documentDao().getAll()
        db.withTransaction {
            db.documentFtsDao().clearAll()
            if (docs.isNotEmpty()) {
                db.documentFtsDao().insertAll(docs.map { it.toFtsEntity() })
            }
        }
        docs.size
    }

    suspend fun ensureDocumentFtsSynced(): Int = withContext(Dispatchers.IO) {
        val docCount = db.documentDao().getAll().size
        val ftsCount = runCatching { db.documentFtsDao().count() }.getOrDefault(-1)
        if (ftsCount != docCount) {
            rebuildDocumentFtsIndex()
        } else {
            ftsCount
        }
    }

    suspend fun getDocumentFtsCount(): Int = withContext(Dispatchers.IO) {
        runCatching { db.documentFtsDao().count() }.getOrDefault(0)
    }

    suspend fun searchDocumentsOffline(
        rawQuery: String,
        projectFilter: String = "ALL",
        formatFilter: String = "ALL"
    ): List<DocumentSearchResult> = withContext(Dispatchers.IO) {
        val trimmed = rawQuery.trim()
        val allDocs = db.documentDao().getAll().filter { doc ->
            val projectMatch = when (projectFilter) {
                "ALL" -> true
                "UNASSIGNED" -> doc.projectId == null
                else -> doc.projectId == projectFilter
            }
            val ext = doc.fileExtension.lowercase()
            val formatMatch = when (formatFilter.uppercase()) {
                "ALL" -> true
                "PDF" -> ext == "pdf"
                "TXT" -> ext == "txt"
                "MD" -> ext == "md" || ext == "markdown"
                "OTHER" -> ext !in setOf("pdf", "txt", "md", "markdown")
                else -> ext == formatFilter.lowercase()
            }
            projectMatch && formatMatch
        }

        if (trimmed.isEmpty()) {
            return@withContext allDocs.map { doc ->
                DocumentSearchResult(
                    document = doc,
                    snippet = doc.summary.ifBlank { doc.extractedText.take(180) }.replace(Regex("\\s+"), " ").trim(),
                    matchedField = "",
                    matchCount = 0,
                    score = 0.0
                )
            }
        }

        val tokens = DocumentSearchUtils.extractSearchTokens(trimmed)
        val ftsQuery = DocumentSearchUtils.buildFtsQuery(trimmed)
        val byId = allDocs.associateBy { it.id }

        val ftsIds: Set<String>? = if (ftsQuery.isNotEmpty()) {
            runCatching { db.documentFtsDao().searchDocIds(ftsQuery).toSet() }.getOrNull()
        } else null

        val lowerQuery = trimmed.lowercase()
        val matchedDocs: List<DocumentEntity> = when {
            ftsIds != null && ftsIds.isNotEmpty() -> {
                ftsIds.mapNotNull { byId[it] }
            }
            ftsIds != null && ftsIds.isEmpty() -> {
                // Fallback substring match for symbols, hyphenated terms, or mid-word substrings
                allDocs.filter { doc -> docMatchesSubstring(doc, lowerQuery, tokens) }
            }
            else -> {
                allDocs.filter { doc -> docMatchesSubstring(doc, lowerQuery, tokens) }
            }
        }

        matchedDocs
            .map { doc -> DocumentSearchUtils.scoreDocument(doc, trimmed, tokens) }
            .sortedWith(compareByDescending<DocumentSearchResult> { it.score }.thenByDescending { it.document.lastAccessedAt })
    }

    private fun docMatchesSubstring(doc: DocumentEntity, lowerQuery: String, tokens: List<String>): Boolean {
        val haystack = "${doc.title}\n${doc.extractedText}\n${doc.summary}\n${doc.detectedDatesCsv}\n${doc.extractedTablesText}".lowercase()
        return haystack.contains(lowerQuery) || (tokens.isNotEmpty() && tokens.all { haystack.contains(it) })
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

        searchDocumentsOffline(rawQuery, projectFilter = "ALL", formatFilter = "ALL")
            .take(10)
            .forEach { result ->
                val doc = result.document
                val snippet = result.snippet.ifBlank { doc.summary.take(120) }
                results.add(UniversalSearchResult("DOCUMENT", doc.id, doc.title, snippet, doc.projectId))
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
        db.documentFtsDao().clearAll()
        db.researchDao().getAll().forEach { db.researchDao().deleteById(it.id) }
        db.taskDao().getAll().forEach { db.taskDao().deleteById(it.id) }
        db.decisionDao().getAll().forEach { db.decisionDao().deleteById(it.id) }
        db.knowledgeEdgeDao().getAll().forEach { db.knowledgeEdgeDao().deleteById(it.id) }
        db.projectDao().getAll().forEach { db.projectDao().deleteById(it.id) }
        db.promptTemplateDao().getAll().forEach { db.promptTemplateDao().deleteById(it.id) }
        db.activityDao().clear()
    }
}
