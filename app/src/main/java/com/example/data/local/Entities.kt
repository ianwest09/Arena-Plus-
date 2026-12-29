package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "providers")
data class ProviderEntity(
    @PrimaryKey val id: String,
    val name: String,
    val providerType: String, // "ARENA_API", "OPENAI_COMPATIBLE", "LOCAL_NETWORK"
    val baseUrl: String,
    val encryptedApiKey: String = "",
    val modelId: String,
    val availableModelsCsv: String = "",
    val contextWindow: Int = 128000,
    val maxOutputTokens: Int = 4096,
    val temperature: Float = 0.7f,
    val topP: Float = 0.95f,
    val streamingEnabled: Boolean = true,
    val isActive: Boolean = false,
    val lastStatus: String = "Untested",
    val lastLatencyMs: Long = 0L,
    val totalInputTokens: Long = 0L,
    val totalOutputTokens: Long = 0L,
    val requestCount: Int = 0,
    val errorCount: Int = 0,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String = "",
    val instructions: String = "",
    val category: String = "General",
    val deadlineAt: Long? = null,
    val colorHex: String = "#8AB4F8",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "conversations",
    indices = [Index("projectId"), Index("agentId"), Index("updatedAt")]
)
data class ConversationEntity(
    @PrimaryKey val id: String,
    val title: String,
    val projectId: String? = null,
    val agentId: String? = null,
    val providerId: String? = null,
    val modelId: String? = null,
    val tagsCsv: String = "",
    val categoryLabel: String = "",
    val colorLabelHex: String = "",
    val isPinned: Boolean = false,
    val isArchived: Boolean = false,
    val isPrivate: Boolean = false,
    val parentConversationId: String? = null,
    val branchedFromMessageId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversationId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("conversationId"), Index("status"), Index("createdAt")]
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val role: String, // "user", "assistant", "system"
    val content: String,
    val attachmentsSummary: String = "",
    val contextSnapshotJson: String = "",
    val providerName: String = "",
    val modelId: String = "",
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val latencyMs: Long = 0L,
    val status: String = "SENT", // "SENT", "QUEUED", "STREAMING", "ERROR", "DRAFT"
    val errorMessage: String = "",
    val version: Int = 1,
    val isActive: Boolean = true,
    val arenaGroupId: String? = null,
    val arenaSlotIndex: Int = 0,
    val arenaVote: String = "", // "", "WINNER", "RUNNER_UP"
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "memories",
    indices = [Index("category"), Index("projectId"), Index("status"), Index("lastAccessedAt")]
)
data class MemoryEntity(
    @PrimaryKey val id: String,
    val title: String,
    val content: String,
    val category: String, // "PERSONAL", "PROFESSIONAL", "PROJECT", "CONVERSATIONAL", "KNOWLEDGE"
    val classification: String, // "CONFIRMED_FACT", "PREFERENCE", "TEMPORARY", "PROJECT_DECISION", "UNVERIFIED", "HISTORICAL"
    val tagsCsv: String = "",
    val projectId: String? = null,
    val sourceConversationId: String? = null,
    val sourceLabel: String = "Manual entry",
    val status: String = "APPROVED", // "APPROVED", "PENDING_REVIEW", "ARCHIVED"
    val version: Int = 1,
    val parentMemoryId: String? = null,
    val conflictWithId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val lastAccessedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "documents",
    indices = [Index("projectId"), Index("lastAccessedAt")]
)
data class DocumentEntity(
    @PrimaryKey val id: String,
    val title: String,
    val mimeType: String,
    val fileExtension: String,
    val sourceUri: String = "",
    val localPath: String = "",
    val sizeBytes: Long = 0L,
    val extractedText: String = "",
    val extractionNote: String = "",
    val summary: String = "",
    val detectedDatesCsv: String = "",
    val extractedTablesText: String = "",
    val projectId: String? = null,
    val memorySaved: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val lastAccessedAt: Long = System.currentTimeMillis()
)

@Fts4
@Entity(tableName = "documents_fts")
data class DocumentFtsEntity(
    val documentId: String,
    val title: String,
    val fileExtension: String,
    val extractedText: String,
    val summary: String,
    val detectedDatesCsv: String,
    val extractedTablesText: String
)

fun DocumentEntity.toFtsEntity(): DocumentFtsEntity = DocumentFtsEntity(
    documentId = id,
    title = title,
    fileExtension = fileExtension,
    extractedText = extractedText,
    summary = summary,
    detectedDatesCsv = detectedDatesCsv,
    extractedTablesText = extractedTablesText
)

@Entity(
    tableName = "research_items",
    indices = [Index("projectId"), Index("category"), Index("createdAt")]
)
data class ResearchItemEntity(
    @PrimaryKey val id: String,
    val query: String,
    val category: String = "Technology",
    val summary: String = "",
    val keyFindings: String = "",
    val contradictions: String = "",
    val sourcesJson: String = "", // JSON array of {title, url, snippet, publishedDate, retrievedAt}
    val verificationStatus: String = "UNVERIFIED", // "VERIFIED", "MIXED", "ASSUMPTION", "UNVERIFIED"
    val projectId: String? = null,
    val savedToMemory: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val retrievedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "agents")
data class AgentEntity(
    @PrimaryKey val id: String,
    val name: String,
    val roleTag: String,
    val description: String,
    val instructions: String,
    val preferredProviderId: String? = null,
    val preferredModelId: String = "",
    val selectedMemoryIdsCsv: String = "",
    val projectId: String? = null,
    val toolsCsv: String = "memory_search,document_qa,web_research",
    val requireApprovalForActions: Boolean = true,
    val isCustom: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "tasks",
    indices = [Index("projectId"), Index("isCompleted")]
)
data class TaskEntity(
    @PrimaryKey val id: String,
    val projectId: String? = null,
    val title: String,
    val notes: String = "",
    val isCompleted: Boolean = false,
    val dueAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "decisions",
    indices = [Index("projectId"), Index("createdAt")]
)
data class DecisionEntity(
    @PrimaryKey val id: String,
    val projectId: String? = null,
    val title: String,
    val rationale: String,
    val status: String = "ACCEPTED", // "PROPOSED", "ACCEPTED", "SUPERSEDED"
    val relatedConversationId: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "activity_log",
    indices = [Index("projectId"), Index("timestamp")]
)
data class ActivityEntity(
    @PrimaryKey val id: String,
    val projectId: String? = null,
    val type: String, // "CHAT", "MEMORY", "PROJECT", "DOCUMENT", "RESEARCH", "PROVIDER", "BACKUP", "AGENT"
    val title: String,
    val detail: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "prompt_templates")
data class PromptTemplateEntity(
    @PrimaryKey val id: String,
    val title: String,
    val category: String = "General",
    val body: String,
    val version: Int = 1,
    val tagsCsv: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "knowledge_edges",
    indices = [Index("sourceId"), Index("targetId")]
)
data class KnowledgeEdgeEntity(
    @PrimaryKey val id: String,
    val sourceType: String, // "PROJECT", "CONVERSATION", "MEMORY", "DOCUMENT", "RESEARCH", "DECISION", "TASK"
    val sourceId: String,
    val sourceLabel: String,
    val targetType: String,
    val targetId: String,
    val targetLabel: String,
    val relation: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "local_model_catalog")
data class LocalModelCatalogEntity(
    @PrimaryKey val id: String,
    val name: String,
    val runtime: String, // "LiteRT-LM / MediaPipe", "llama.cpp (CPU)"
    val parameterSize: String,
    val quantization: String,
    val fileSizeMb: Int,
    val minRamGb: Int,
    val compatibilityStatus: String, // "RECOMMENDED_8GB", "USABLE_6GB", "TOO_LARGE"
    val notes: String
)
