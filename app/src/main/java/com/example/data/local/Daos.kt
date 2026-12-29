package com.example.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ProviderDao {
    @Query("SELECT * FROM providers ORDER BY isActive DESC, name ASC")
    fun observeAll(): Flow<List<ProviderEntity>>

    @Query("SELECT * FROM providers")
    suspend fun getAll(): List<ProviderEntity>

    @Query("SELECT * FROM providers WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ProviderEntity?

    @Query("SELECT * FROM providers WHERE isActive = 1 LIMIT 1")
    suspend fun getActive(): ProviderEntity?

    @Upsert
    suspend fun upsert(provider: ProviderEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(providers: List<ProviderEntity>)

    @Query("UPDATE providers SET isActive = CASE WHEN id = :id THEN 1 ELSE 0 END")
    suspend fun setActive(id: String)

    @Delete
    suspend fun delete(provider: ProviderEntity)
}

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects ORDER BY updatedAt DESC")
    suspend fun getAll(): List<ProjectEntity>

    @Query("SELECT * FROM projects WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ProjectEntity?

    @Upsert
    suspend fun upsert(project: ProjectEntity)

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversations ORDER BY isPinned DESC, updatedAt DESC")
    fun observeAll(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE isArchived = 0 ORDER BY isPinned DESC, updatedAt DESC")
    fun observeActive(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations ORDER BY updatedAt DESC")
    suspend fun getAll(): List<ConversationEntity>

    @Query("SELECT * FROM conversations WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ConversationEntity?

    @Upsert
    suspend fun upsert(conversation: ConversationEntity)

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM conversations WHERE isPrivate = 1")
    suspend fun clearPrivateConversations()
}

data class ConversationStatsRow(
    val conversationId: String,
    val messageCount: Int,
    val lastMessageAt: Long
)

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE conversationId = :conversationId AND isActive = 1 ORDER BY createdAt ASC, arenaSlotIndex ASC")
    fun observeForConversation(conversationId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId AND isActive = 1 ORDER BY createdAt ASC, arenaSlotIndex ASC")
    suspend fun getForConversation(conversationId: String): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE arenaGroupId = :groupId ORDER BY arenaSlotIndex ASC, createdAt ASC")
    suspend fun getForArenaGroup(groupId: String): List<MessageEntity>

    @Query("SELECT conversationId, COUNT(*) AS messageCount, MAX(createdAt) AS lastMessageAt FROM messages WHERE isActive = 1 GROUP BY conversationId")
    fun observeConversationStats(): Flow<List<ConversationStatsRow>>

    @Query("SELECT * FROM messages WHERE status = 'QUEUED' ORDER BY createdAt ASC")
    fun observeQueued(): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE status = 'QUEUED' ORDER BY createdAt ASC")
    suspend fun getQueued(): List<MessageEntity>

    @Query("SELECT * FROM messages ORDER BY createdAt DESC LIMIT :limit")
    suspend fun getRecent(limit: Int = 200): List<MessageEntity>

    @Query("SELECT * FROM messages ORDER BY createdAt ASC")
    suspend fun getAll(): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE role = 'assistant' AND status = 'SENT' ORDER BY createdAt DESC LIMIT 1000")
    fun observeAssistantTelemetry(): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MessageEntity?

    @Upsert
    suspend fun upsert(message: MessageEntity)

    @Upsert
    suspend fun upsertAll(messages: List<MessageEntity>)

    @Query("DELETE FROM messages WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM messages WHERE conversationId = :conversationId AND createdAt > :afterTimestamp")
    suspend fun deleteAfter(conversationId: String, afterTimestamp: Long)
}

@Dao
interface MemoryDao {
    @Query("SELECT * FROM memories ORDER BY lastAccessedAt DESC")
    fun observeAll(): Flow<List<MemoryEntity>>

    @Query("SELECT * FROM memories WHERE status = 'PENDING_REVIEW' ORDER BY createdAt DESC")
    fun observePending(): Flow<List<MemoryEntity>>

    @Query("SELECT * FROM memories WHERE status = 'APPROVED'")
    suspend fun getApproved(): List<MemoryEntity>

    @Query("SELECT * FROM memories")
    suspend fun getAll(): List<MemoryEntity>

    @Query("SELECT * FROM memories WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MemoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(memory: MemoryEntity)

    @Query("UPDATE memories SET lastAccessedAt = :timestamp WHERE id IN (:ids)")
    suspend fun markAccessed(ids: List<String>, timestamp: Long)

    @Query("DELETE FROM memories WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM memories")
    suspend fun deleteAll()
}

@Dao
interface DocumentDao {
    @Query("SELECT * FROM documents ORDER BY lastAccessedAt DESC")
    fun observeAll(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents ORDER BY lastAccessedAt DESC")
    suspend fun getAll(): List<DocumentEntity>

    @Query("SELECT * FROM documents WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DocumentEntity?

    @Upsert
    suspend fun upsert(document: DocumentEntity)

    @Query("DELETE FROM documents WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM documents")
    suspend fun deleteAll()
}

@Dao
interface DocumentFtsDao {
    @Insert
    suspend fun insert(entry: DocumentFtsEntity)

    @Insert
    suspend fun insertAll(entries: List<DocumentFtsEntity>)

    @Query("DELETE FROM documents_fts WHERE documentId = :docId")
    suspend fun deleteByDocId(docId: String)

    @Query("DELETE FROM documents_fts")
    suspend fun clearAll()

    @Query("SELECT COUNT(*) FROM documents_fts")
    suspend fun count(): Int

    @Query("SELECT documentId FROM documents_fts WHERE documents_fts MATCH :ftsQuery")
    suspend fun searchDocIds(ftsQuery: String): List<String>
}

@Dao
interface ResearchDao {
    @Query("SELECT * FROM research_items ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<ResearchItemEntity>>

    @Query("SELECT * FROM research_items ORDER BY createdAt DESC")
    suspend fun getAll(): List<ResearchItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ResearchItemEntity)

    @Query("DELETE FROM research_items WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface AgentDao {
    @Query("SELECT * FROM agents ORDER BY isCustom ASC, name ASC")
    fun observeAll(): Flow<List<AgentEntity>>

    @Query("SELECT * FROM agents")
    suspend fun getAll(): List<AgentEntity>

    @Query("SELECT * FROM agents WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): AgentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(agent: AgentEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(agents: List<AgentEntity>)

    @Query("DELETE FROM agents WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks ORDER BY isCompleted ASC, createdAt DESC")
    fun observeAll(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks")
    suspend fun getAll(): List<TaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(task: TaskEntity)

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface DecisionDao {
    @Query("SELECT * FROM decisions ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DecisionEntity>>

    @Query("SELECT * FROM decisions")
    suspend fun getAll(): List<DecisionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(decision: DecisionEntity)

    @Query("DELETE FROM decisions WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface ActivityDao {
    @Query("SELECT * FROM activity_log ORDER BY timestamp DESC LIMIT 120")
    fun observeRecent(): Flow<List<ActivityEntity>>

    @Query("SELECT * FROM activity_log ORDER BY timestamp DESC LIMIT 500")
    suspend fun getAll(): List<ActivityEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(activity: ActivityEntity)

    @Query("DELETE FROM activity_log")
    suspend fun clear()
}

@Dao
interface PromptTemplateDao {
    @Query("SELECT * FROM prompt_templates ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<PromptTemplateEntity>>

    @Query("SELECT * FROM prompt_templates")
    suspend fun getAll(): List<PromptTemplateEntity>

    @Query("SELECT COUNT(*) FROM prompt_templates")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(templates: List<PromptTemplateEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(template: PromptTemplateEntity)

    @Query("DELETE FROM prompt_templates WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface KnowledgeEdgeDao {
    @Query("SELECT * FROM knowledge_edges ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<KnowledgeEdgeEntity>>

    @Query("SELECT * FROM knowledge_edges")
    suspend fun getAll(): List<KnowledgeEdgeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(edge: KnowledgeEdgeEntity)

    @Query("DELETE FROM knowledge_edges WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM knowledge_edges WHERE sourceId = :entityId OR targetId = :entityId")
    suspend fun deleteEdgesForEntity(entityId: String)
}

@Dao
interface LocalModelCatalogDao {
    @Query("SELECT * FROM local_model_catalog ORDER BY minRamGb ASC, fileSizeMb ASC")
    fun observeAll(): Flow<List<LocalModelCatalogEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(items: List<LocalModelCatalogEntity>)
}
