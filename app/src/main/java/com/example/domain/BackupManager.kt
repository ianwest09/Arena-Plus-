package com.example.domain

import android.content.Context
import android.net.Uri
import com.example.data.local.*
import com.example.security.KeystoreVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class BackupResult(
    val success: Boolean,
    val message: String,
    val checksum: String = ""
)

/**
 * Portable JSON export & passphrase-encrypted (.arenabak) AES-256-GCM backup/restore.
 * Plaintext JSON exports intentionally omit API keys for security.
 */
class BackupManager(
    private val context: Context,
    private val db: ArenaDatabase,
    private val vault: KeystoreVault
) {

    suspend fun exportToUri(uri: Uri, encryptWithPassphrase: String? = null): BackupResult = withContext(Dispatchers.IO) {
        try {
            val includeKeys = !encryptWithPassphrase.isNullOrBlank()
            val payload = buildBackupJson(includeDecryptedKeys = includeKeys)
            val jsonBytes = payload.toString(2).toByteArray(Charsets.UTF_8)
            val outputBytes = if (!encryptWithPassphrase.isNullOrBlank()) {
                vault.encryptBackupBytes(jsonBytes, encryptWithPassphrase)
            } else {
                jsonBytes
            }
            val checksum = vault.sha256Hex(outputBytes)
            context.contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(outputBytes)
            } ?: return@withContext BackupResult(false, "Unable to open destination file.")

            val label = if (includeKeys) "Encrypted archive exported" else "Portable JSON exported"
            BackupResult(
                success = true,
                message = "$label (${outputBytes.size / 1024} KB). SHA-256: ${checksum.take(12)}…",
                checksum = checksum
            )
        } catch (e: Exception) {
            BackupResult(false, "Export failed: ${e.message ?: "unknown error"}")
        }
    }

    suspend fun exportProjectJsonToString(projectId: String): String = withContext(Dispatchers.IO) {
        val project = db.projectDao().getById(projectId) ?: return@withContext "{}"
        val convos = db.conversationDao().getAll().filter { it.projectId == projectId }
        val convoIds = convos.map { it.id }.toSet()
        val messages = db.messageDao().getAll().filter { it.conversationId in convoIds }
        val memories = db.memoryDao().getAll().filter { it.projectId == projectId }
        val docs = db.documentDao().getAll().filter { it.projectId == projectId }
        val research = db.researchDao().getAll().filter { it.projectId == projectId }
        val tasks = db.taskDao().getAll().filter { it.projectId == projectId }
        val decisions = db.decisionDao().getAll().filter { it.projectId == projectId }

        JSONObject().apply {
            put("app", "Arena Studio")
            put("type", "project_export")
            put("exportedAt", System.currentTimeMillis())
            put("project", JSONObject().apply {
                put("id", project.id)
                put("name", project.name)
                put("description", project.description)
                put("instructions", project.instructions)
                put("category", project.category)
            })
            put("conversationsCount", convos.size)
            put("messagesCount", messages.size)
            put("memoriesCount", memories.size)
            put("documentsCount", docs.size)
            put("researchCount", research.size)
            put("tasksCount", tasks.size)
            put("decisionsCount", decisions.size)
            put("memories", JSONArray(memories.map { JSONObject().put("title", it.title).put("content", it.content).put("classification", it.classification) }))
            put("tasks", JSONArray(tasks.map { JSONObject().put("title", it.title).put("completed", it.isCompleted) }))
            put("decisions", JSONArray(decisions.map { JSONObject().put("title", it.title).put("rationale", it.rationale).put("status", it.status) }))
        }.toString(2)
    }

    suspend fun importFromUri(uri: Uri, passphrase: String? = null): BackupResult = withContext(Dispatchers.IO) {
        try {
            val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return@withContext BackupResult(false, "Unable to open backup file.")

            val isEncrypted = rawBytes.size > 9 &&
                String(rawBytes.copyOfRange(0, 9), Charsets.US_ASCII) == "ARENABAK1"

            val jsonBytes = if (isEncrypted) {
                if (passphrase.isNullOrBlank()) {
                    return@withContext BackupResult(false, "This archive is encrypted. Enter its passphrase to restore.")
                }
                vault.decryptBackupBytes(rawBytes, passphrase)
            } else {
                rawBytes
            }

            val root = JSONObject(String(jsonBytes, Charsets.UTF_8))
            var restored = 0

            root.optJSONArray("projects")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    db.projectDao().upsert(
                        ProjectEntity(
                            id = o.getString("id"),
                            name = o.getString("name"),
                            description = o.optString("description"),
                            instructions = o.optString("instructions"),
                            category = o.optString("category", "General"),
                            deadlineAt = if (o.isNull("deadlineAt")) null else o.optLong("deadlineAt"),
                            colorHex = o.optString("colorHex", "#8AB4F8"),
                            createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                            updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
                        )
                    )
                    restored++
                }
            }

            root.optJSONArray("providers")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val plainKey = o.optString("apiKey", "")
                    val existing = db.providerDao().getById(o.getString("id"))
                    val encKey = when {
                        plainKey.isNotBlank() -> vault.encryptSecret(plainKey)
                        existing != null -> existing.encryptedApiKey
                        else -> ""
                    }
                    db.providerDao().upsert(
                        ProviderEntity(
                            id = o.getString("id"),
                            name = o.getString("name"),
                            providerType = o.optString("providerType", "OPENAI_COMPATIBLE"),
                            baseUrl = o.optString("baseUrl"),
                            encryptedApiKey = encKey,
                            modelId = o.optString("modelId"),
                            availableModelsCsv = o.optString("availableModelsCsv"),
                            contextWindow = o.optInt("contextWindow", 128000),
                            maxOutputTokens = o.optInt("maxOutputTokens", 4096),
                            temperature = o.optDouble("temperature", 0.7).toFloat(),
                            topP = o.optDouble("topP", 0.95).toFloat(),
                            streamingEnabled = o.optBoolean("streamingEnabled", true),
                            isActive = o.optBoolean("isActive", false)
                        )
                    )
                    restored++
                }
            }

            root.optJSONArray("conversations")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    db.conversationDao().upsert(
                        ConversationEntity(
                            id = o.getString("id"),
                            title = o.getString("title"),
                            projectId = o.optString("projectId").ifBlank { null },
                            agentId = o.optString("agentId").ifBlank { null },
                            providerId = o.optString("providerId").ifBlank { null },
                            modelId = o.optString("modelId").ifBlank { null },
                            tagsCsv = o.optString("tagsCsv"),
                            isPinned = o.optBoolean("isPinned"),
                            isArchived = o.optBoolean("isArchived"),
                            isPrivate = o.optBoolean("isPrivate"),
                            createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                            updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
                        )
                    )
                    restored++
                }
            }

            root.optJSONArray("messages")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    db.messageDao().upsert(
                        MessageEntity(
                            id = o.getString("id"),
                            conversationId = o.getString("conversationId"),
                            role = o.getString("role"),
                            content = o.getString("content"),
                            providerName = o.optString("providerName"),
                            modelId = o.optString("modelId"),
                            inputTokens = o.optInt("inputTokens"),
                            outputTokens = o.optInt("outputTokens"),
                            status = o.optString("status", "SENT"),
                            createdAt = o.optLong("createdAt", System.currentTimeMillis())
                        )
                    )
                    restored++
                }
            }

            root.optJSONArray("memories")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    db.memoryDao().upsert(
                        MemoryEntity(
                            id = o.getString("id"),
                            title = o.getString("title"),
                            content = o.getString("content"),
                            category = o.optString("category", "KNOWLEDGE"),
                            classification = o.optString("classification", "CONFIRMED_FACT"),
                            tagsCsv = o.optString("tagsCsv"),
                            projectId = o.optString("projectId").ifBlank { null },
                            sourceLabel = o.optString("sourceLabel", "Restored backup"),
                            status = o.optString("status", "APPROVED"),
                            version = o.optInt("version", 1),
                            createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                            lastAccessedAt = o.optLong("lastAccessedAt", System.currentTimeMillis())
                        )
                    )
                    restored++
                }
            }

            root.optJSONArray("documents")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    db.documentDao().upsert(
                        DocumentEntity(
                            id = o.getString("id"),
                            title = o.getString("title"),
                            mimeType = o.optString("mimeType", "text/plain"),
                            fileExtension = o.optString("fileExtension", "txt"),
                            sizeBytes = o.optLong("sizeBytes"),
                            extractedText = o.optString("extractedText"),
                            extractionNote = o.optString("extractionNote"),
                            summary = o.optString("summary"),
                            detectedDatesCsv = o.optString("detectedDatesCsv"),
                            extractedTablesText = o.optString("extractedTablesText"),
                            projectId = o.optString("projectId").ifBlank { null },
                            createdAt = o.optLong("createdAt", System.currentTimeMillis())
                        )
                    )
                    restored++
                }
            }

            root.optJSONArray("research")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    db.researchDao().upsert(
                        ResearchItemEntity(
                            id = o.getString("id"),
                            query = o.getString("query"),
                            category = o.optString("category", "General"),
                            summary = o.optString("summary"),
                            keyFindings = o.optString("keyFindings"),
                            contradictions = o.optString("contradictions"),
                            sourcesJson = o.optString("sourcesJson"),
                            verificationStatus = o.optString("verificationStatus", "UNVERIFIED"),
                            projectId = o.optString("projectId").ifBlank { null },
                            createdAt = o.optLong("createdAt", System.currentTimeMillis())
                        )
                    )
                    restored++
                }
            }

            root.optJSONArray("agents")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    db.agentDao().upsert(
                        AgentEntity(
                            id = o.getString("id"),
                            name = o.getString("name"),
                            roleTag = o.optString("roleTag", "Custom"),
                            description = o.optString("description"),
                            instructions = o.optString("instructions"),
                            preferredProviderId = o.optString("preferredProviderId").ifBlank { null },
                            preferredModelId = o.optString("preferredModelId"),
                            selectedMemoryIdsCsv = o.optString("selectedMemoryIdsCsv"),
                            projectId = o.optString("projectId").ifBlank { null },
                            toolsCsv = o.optString("toolsCsv"),
                            requireApprovalForActions = o.optBoolean("requireApprovalForActions", true),
                            isCustom = o.optBoolean("isCustom", true)
                        )
                    )
                    restored++
                }
            }

            root.optJSONArray("tasks")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    db.taskDao().upsert(
                        TaskEntity(
                            id = o.getString("id"),
                            projectId = o.optString("projectId").ifBlank { null },
                            title = o.getString("title"),
                            notes = o.optString("notes"),
                            isCompleted = o.optBoolean("isCompleted"),
                            createdAt = o.optLong("createdAt", System.currentTimeMillis())
                        )
                    )
                    restored++
                }
            }

            root.optJSONArray("decisions")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    db.decisionDao().upsert(
                        DecisionEntity(
                            id = o.getString("id"),
                            projectId = o.optString("projectId").ifBlank { null },
                            title = o.getString("title"),
                            rationale = o.optString("rationale"),
                            status = o.optString("status", "ACCEPTED"),
                            createdAt = o.optLong("createdAt", System.currentTimeMillis())
                        )
                    )
                    restored++
                }
            }

            root.optJSONArray("prompts")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    db.promptTemplateDao().upsert(
                        PromptTemplateEntity(
                            id = o.getString("id"),
                            title = o.getString("title"),
                            category = o.optString("category", "General"),
                            body = o.optString("body"),
                            version = o.optInt("version", 1),
                            tagsCsv = o.optString("tagsCsv")
                        )
                    )
                    restored++
                }
            }

            root.optJSONArray("edges")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    db.knowledgeEdgeDao().upsert(
                        KnowledgeEdgeEntity(
                            id = o.getString("id"),
                            sourceType = o.getString("sourceType"),
                            sourceId = o.getString("sourceId"),
                            sourceLabel = o.getString("sourceLabel"),
                            targetType = o.getString("targetType"),
                            targetId = o.getString("targetId"),
                            targetLabel = o.getString("targetLabel"),
                            relation = o.getString("relation")
                        )
                    )
                    restored++
                }
            }

            BackupResult(true, "Restored $restored record(s) into local Room database.")
        } catch (e: Exception) {
            BackupResult(false, "Restore failed: ${e.message ?: "Invalid archive or wrong passphrase."}")
        }
    }

    private suspend fun buildBackupJson(includeDecryptedKeys: Boolean): JSONObject {
        val projects = db.projectDao().getAll()
        val providers = db.providerDao().getAll()
        val conversations = db.conversationDao().getAll()
        val messages = db.messageDao().getAll()
        val memories = db.memoryDao().getAll()
        val documents = db.documentDao().getAll()
        val research = db.researchDao().getAll()
        val agents = db.agentDao().getAll()
        val tasks = db.taskDao().getAll()
        val decisions = db.decisionDao().getAll()
        val prompts = db.promptTemplateDao().getAll()
        val edges = db.knowledgeEdgeDao().getAll()

        return JSONObject().apply {
            put("app", "Arena Studio")
            put("schemaVersion", 1)
            put("exportedAt", System.currentTimeMillis())
            put("keysIncluded", includeDecryptedKeys)
            put("projects", JSONArray(projects.map {
                JSONObject().put("id", it.id).put("name", it.name).put("description", it.description)
                    .put("instructions", it.instructions).put("category", it.category)
                    .put("deadlineAt", it.deadlineAt).put("colorHex", it.colorHex)
                    .put("createdAt", it.createdAt).put("updatedAt", it.updatedAt)
            }))
            put("providers", JSONArray(providers.map {
                JSONObject().put("id", it.id).put("name", it.name).put("providerType", it.providerType)
                    .put("baseUrl", it.baseUrl).put("modelId", it.modelId)
                    .put("availableModelsCsv", it.availableModelsCsv)
                    .put("contextWindow", it.contextWindow).put("maxOutputTokens", it.maxOutputTokens)
                    .put("temperature", it.temperature.toDouble()).put("topP", it.topP.toDouble())
                    .put("streamingEnabled", it.streamingEnabled).put("isActive", it.isActive)
                    .apply { if (includeDecryptedKeys) put("apiKey", vault.decryptSecret(it.encryptedApiKey)) }
            }))
            put("conversations", JSONArray(conversations.map {
                JSONObject().put("id", it.id).put("title", it.title).put("projectId", it.projectId ?: "")
                    .put("agentId", it.agentId ?: "").put("providerId", it.providerId ?: "")
                    .put("modelId", it.modelId ?: "").put("tagsCsv", it.tagsCsv)
                    .put("isPinned", it.isPinned).put("isArchived", it.isArchived)
                    .put("isPrivate", it.isPrivate).put("createdAt", it.createdAt).put("updatedAt", it.updatedAt)
            }))
            put("messages", JSONArray(messages.map {
                JSONObject().put("id", it.id).put("conversationId", it.conversationId).put("role", it.role)
                    .put("content", it.content).put("providerName", it.providerName).put("modelId", it.modelId)
                    .put("inputTokens", it.inputTokens).put("outputTokens", it.outputTokens)
                    .put("status", it.status).put("createdAt", it.createdAt)
            }))
            put("memories", JSONArray(memories.map {
                JSONObject().put("id", it.id).put("title", it.title).put("content", it.content)
                    .put("category", it.category).put("classification", it.classification)
                    .put("tagsCsv", it.tagsCsv).put("projectId", it.projectId ?: "")
                    .put("sourceLabel", it.sourceLabel).put("status", it.status)
                    .put("version", it.version).put("createdAt", it.createdAt).put("lastAccessedAt", it.lastAccessedAt)
            }))
            put("documents", JSONArray(documents.map {
                JSONObject().put("id", it.id).put("title", it.title).put("mimeType", it.mimeType)
                    .put("fileExtension", it.fileExtension).put("sizeBytes", it.sizeBytes)
                    .put("extractedText", it.extractedText).put("extractionNote", it.extractionNote)
                    .put("summary", it.summary).put("detectedDatesCsv", it.detectedDatesCsv)
                    .put("extractedTablesText", it.extractedTablesText).put("projectId", it.projectId ?: "")
                    .put("createdAt", it.createdAt)
            }))
            put("research", JSONArray(research.map {
                JSONObject().put("id", it.id).put("query", it.query).put("category", it.category)
                    .put("summary", it.summary).put("keyFindings", it.keyFindings)
                    .put("contradictions", it.contradictions).put("sourcesJson", it.sourcesJson)
                    .put("verificationStatus", it.verificationStatus).put("projectId", it.projectId ?: "")
                    .put("createdAt", it.createdAt)
            }))
            put("agents", JSONArray(agents.map {
                JSONObject().put("id", it.id).put("name", it.name).put("roleTag", it.roleTag)
                    .put("description", it.description).put("instructions", it.instructions)
                    .put("preferredProviderId", it.preferredProviderId ?: "")
                    .put("preferredModelId", it.preferredModelId).put("selectedMemoryIdsCsv", it.selectedMemoryIdsCsv)
                    .put("projectId", it.projectId ?: "").put("toolsCsv", it.toolsCsv)
                    .put("requireApprovalForActions", it.requireApprovalForActions).put("isCustom", it.isCustom)
            }))
            put("tasks", JSONArray(tasks.map {
                JSONObject().put("id", it.id).put("projectId", it.projectId ?: "").put("title", it.title)
                    .put("notes", it.notes).put("isCompleted", it.isCompleted).put("createdAt", it.createdAt)
            }))
            put("decisions", JSONArray(decisions.map {
                JSONObject().put("id", it.id).put("projectId", it.projectId ?: "").put("title", it.title)
                    .put("rationale", it.rationale).put("status", it.status).put("createdAt", it.createdAt)
            }))
            put("prompts", JSONArray(prompts.map {
                JSONObject().put("id", it.id).put("title", it.title).put("category", it.category)
                    .put("body", it.body).put("version", it.version).put("tagsCsv", it.tagsCsv)
            }))
            put("edges", JSONArray(edges.map {
                JSONObject().put("id", it.id).put("sourceType", it.sourceType).put("sourceId", it.sourceId)
                    .put("sourceLabel", it.sourceLabel).put("targetType", it.targetType)
                    .put("targetId", it.targetId).put("targetLabel", it.targetLabel).put("relation", it.relation)
            }))
        }
    }
}
