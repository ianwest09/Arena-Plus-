package com.example.firebase

import android.content.Context
import com.example.R
import com.example.data.local.ArenaDatabase
import com.example.data.local.ConversationEntity
import com.example.data.local.MemoryEntity
import com.example.data.local.MessageEntity
import com.example.data.local.ProjectEntity
import androidx.room.withTransaction
import com.example.data.local.toFtsEntity
import com.example.domain.EncryptedCloudVaultCodec
import com.example.domain.EncryptedVaultEnvelope
import com.example.domain.PersistentVectorStore
import com.example.domain.SemanticVectorEngine
import com.example.domain.VaultExportScope
import com.example.domain.VaultImportMode
import com.example.domain.VaultPayload
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.UUID

data class CloudSyncCounts(
    val projects: Int = 0,
    val memories: Int = 0,
    val conversations: Int = 0,
    val lastSyncNote: String = ""
)

/**
 * Authenticated Firestore synchronization repository using the provisioned custom
 * database ID (`R.string.firestore_database_id`), never `(default)`.
 */
class FirestoreSyncRepository(
    private val db: FirebaseFirestore,
    private val localDb: ArenaDatabase,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context, localDb: ArenaDatabase) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        localDb
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    internal fun sanitizeDocId(raw: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(120)
        return cleaned.ifBlank { "doc_${System.currentTimeMillis()}" }
    }

    fun observeProfile(userId: String): Flow<UserWorkspaceProfile?> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user changed" }
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snap -> snap.toObject(UserWorkspaceProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeCloudProjects(userId: String): Flow<List<CloudProject>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user changed" }
        val path = "users/$uid/projects"
        emitAll(
            db.collection("users").document(uid).collection("projects")
                .snapshots()
                .map { snap -> snap.toObjects(CloudProject::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeCloudMemories(userId: String): Flow<List<CloudMemory>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user changed" }
        val path = "users/$uid/memories"
        emitAll(
            db.collection("users").document(uid).collection("memories")
                .snapshots()
                .map { snap -> snap.toObjects(CloudMemory::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeCloudConversations(userId: String): Flow<List<CloudConversation>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user changed" }
        val path = "users/$uid/conversations"
        emitAll(
            db.collection("users").document(uid).collection("conversations")
                .snapshots()
                .map { snap -> snap.toObjects(CloudConversation::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun ensureUserProfile(displayName: String): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val ref = db.collection("users").document(uid)
            path = ref.path
            val snap = ref.get().await()
            val safeName = displayName.trim().take(100).ifBlank { "Arena User" }
            if (!snap.exists()) {
                ref.set(
                    mapOf(
                        "userId" to uid,
                        "displayName" to safeName,
                        "lastSyncNote" to "Connected",
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun pushLocalWorkspaceToCloud(displayName: String): Result<String> {
        var activePath = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val userDoc = db.collection("users").document(uid)

            val localProjects = localDb.projectDao().getAll()
            val localMemories = localDb.memoryDao().getAll().filter { it.status == "APPROVED" }
            val localConvos = localDb.conversationDao().getAll().filter { !it.isPrivate }

            var syncedCount = 0

            for (p in localProjects) {
                val docId = sanitizeDocId(p.id)
                val ref = userDoc.collection("projects").document(docId)
                activePath = ref.path
                val existingSnap = ref.get().await()
                if (existingSnap.exists()) {
                    ref.update(
                        mapOf(
                            "name" to p.name.take(120).ifBlank { "Project" },
                            "description" to p.description.take(2000),
                            "instructions" to p.instructions.take(8000),
                            "category" to p.category.take(60).ifBlank { "General" },
                            "colorHex" to p.colorHex.take(16).ifBlank { "#8AB4F8" },
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } else {
                    ref.set(
                        CloudProject(
                            userId = uid,
                            name = p.name,
                            description = p.description,
                            instructions = p.instructions,
                            category = p.category,
                            colorHex = p.colorHex
                        ).toCreateMap(uid)
                    ).await()
                }
                syncedCount++
            }

            for (m in localMemories) {
                val docId = sanitizeDocId(m.id)
                val ref = userDoc.collection("memories").document(docId)
                activePath = ref.path
                val existingSnap = ref.get().await()
                if (existingSnap.exists()) {
                    val updateMap = mutableMapOf<String, Any>(
                        "title" to m.title.take(160).ifBlank { "Memory" },
                        "content" to m.content.take(8000).ifBlank { "-" },
                        "category" to m.category,
                        "classification" to m.classification,
                        "tagsCsv" to m.tagsCsv.take(300),
                        "sourceLabel" to m.sourceLabel.take(200),
                        "status" to m.status,
                        "version" to m.version.toLong().coerceIn(1L, 1000L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    m.projectId?.let { sanitizeDocId(it) }?.let { updateMap["projectId"] = it }
                    ref.update(updateMap).await()
                } else {
                    ref.set(
                        CloudMemory(
                            userId = uid,
                            title = m.title,
                            content = m.content,
                            category = m.category,
                            classification = m.classification,
                            tagsCsv = m.tagsCsv,
                            projectId = m.projectId?.let { sanitizeDocId(it) },
                            sourceLabel = m.sourceLabel,
                            status = m.status,
                            version = m.version.toLong()
                        ).toCreateMap(uid)
                    ).await()
                }
                syncedCount++
            }

            for (c in localConvos.take(40)) {
                val convId = sanitizeDocId(c.id)
                val ref = userDoc.collection("conversations").document(convId)
                activePath = ref.path
                val existingSnap = ref.get().await()
                if (existingSnap.exists()) {
                    val updateMap = mutableMapOf<String, Any>(
                        "title" to c.title.take(200).ifBlank { "Conversation" },
                        "modelId" to (c.modelId ?: "").take(120),
                        "tagsCsv" to c.tagsCsv.take(300),
                        "pinned" to c.isPinned,
                        "archived" to c.isArchived,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    c.projectId?.let { sanitizeDocId(it) }?.let { updateMap["projectId"] = it }
                    ref.update(updateMap).await()
                } else {
                    ref.set(
                        CloudConversation(
                            userId = uid,
                            title = c.title,
                            projectId = c.projectId?.let { sanitizeDocId(it) },
                            modelId = c.modelId.orEmpty(),
                            tagsCsv = c.tagsCsv,
                            pinned = c.isPinned,
                            archived = c.isArchived
                        ).toCreateMap(uid)
                    ).await()
                }

                val msgs = localDb.messageDao().getForConversation(c.id)
                    .filter { it.content.isNotBlank() }
                    .takeLast(50)
                for (msg in msgs) {
                    val msgId = sanitizeDocId(msg.id)
                    val msgRef = ref.collection("messages").document(msgId)
                    activePath = msgRef.path
                    val msgSnap = msgRef.get().await()
                    if (!msgSnap.exists()) {
                        msgRef.set(
                            CloudMessage(
                                userId = uid,
                                role = msg.role,
                                content = msg.content,
                                modelId = msg.modelId,
                                providerName = msg.providerName
                            ).toCreateMap(uid)
                        ).await()
                    }
                }
                syncedCount++
            }

            val note = "Pushed $syncedCount record(s) to cloud"
            activePath = userDoc.path
            val profileSnap = userDoc.get().await()
            val safeName = displayName.trim().take(100).ifBlank { "Arena User" }
            if (profileSnap.exists()) {
                userDoc.update(
                    mapOf(
                        "displayName" to safeName,
                        "lastSyncNote" to note,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                userDoc.set(
                    mapOf(
                        "userId" to uid,
                        "displayName" to safeName,
                        "lastSyncNote" to note,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            Result.success(note)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, activePath)
            Result.failure(e)
        }
    }

    suspend fun pullCloudWorkspaceToLocal(): Result<String> {
        var activePath = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val userDoc = db.collection("users").document(uid)
            var pulledCount = 0

            activePath = "users/$uid/projects"
            val cloudProjects = userDoc.collection("projects").get().await()
                .toObjects(CloudProject::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            for (cp in cloudProjects) {
                if (cp.id.isBlank()) continue
                localDb.projectDao().upsert(
                    ProjectEntity(
                        id = cp.id,
                        name = cp.name,
                        description = cp.description,
                        instructions = cp.instructions,
                        category = cp.category,
                        colorHex = cp.colorHex,
                        createdAt = cp.createdAt?.toDate()?.time ?: System.currentTimeMillis(),
                        updatedAt = cp.updatedAt?.toDate()?.time ?: System.currentTimeMillis()
                    )
                )
                pulledCount++
            }

            activePath = "users/$uid/memories"
            val cloudMemories = userDoc.collection("memories").get().await()
                .toObjects(CloudMemory::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            for (cm in cloudMemories) {
                if (cm.id.isBlank()) continue
                localDb.memoryDao().upsert(
                    MemoryEntity(
                        id = cm.id,
                        title = cm.title,
                        content = cm.content,
                        category = cm.category,
                        classification = cm.classification,
                        tagsCsv = cm.tagsCsv,
                        projectId = cm.projectId,
                        sourceLabel = cm.sourceLabel.ifBlank { "Cloud sync" },
                        status = cm.status,
                        version = cm.version.toInt().coerceAtLeast(1),
                        createdAt = cm.createdAt?.toDate()?.time ?: System.currentTimeMillis(),
                        lastAccessedAt = cm.updatedAt?.toDate()?.time ?: System.currentTimeMillis()
                    )
                )
                pulledCount++
            }

            activePath = "users/$uid/conversations"
            val cloudConvos = userDoc.collection("conversations").get().await()
                .toObjects(CloudConversation::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            for (cc in cloudConvos) {
                if (cc.id.isBlank()) continue
                localDb.conversationDao().upsert(
                    ConversationEntity(
                        id = cc.id,
                        title = cc.title,
                        projectId = cc.projectId,
                        modelId = cc.modelId.ifBlank { null },
                        tagsCsv = cc.tagsCsv,
                        isPinned = cc.pinned,
                        isArchived = cc.archived,
                        isPrivate = false,
                        createdAt = cc.createdAt?.toDate()?.time ?: System.currentTimeMillis(),
                        updatedAt = cc.updatedAt?.toDate()?.time ?: System.currentTimeMillis()
                    )
                )
                activePath = "users/$uid/conversations/${cc.id}/messages"
                val cloudMsgs = userDoc.collection("conversations").document(cc.id)
                    .collection("messages").get().await()
                    .toObjects(CloudMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                for (cm in cloudMsgs) {
                    if (cm.id.isBlank()) continue
                    localDb.messageDao().upsert(
                        MessageEntity(
                            id = cm.id,
                            conversationId = cc.id,
                            role = cm.role,
                            content = cm.content,
                            modelId = cm.modelId,
                            providerName = cm.providerName,
                            status = "SENT",
                            createdAt = cm.createdAt?.toDate()?.time ?: System.currentTimeMillis()
                        )
                    )
                }
                pulledCount++
            }

            Result.success("Pulled $pulledCount item(s) from Firestore into local Room DB")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, activePath)
            Result.failure(e)
        }
    }

    suspend fun upsertCloudMemory(memory: MemoryEntity): Result<Unit> {
        var activePath = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val docId = sanitizeDocId(memory.id)
            val ref = db.collection("users").document(uid).collection("memories").document(docId)
            activePath = ref.path

            val safeCategory = memory.category.takeIf {
                it in setOf("PERSONAL", "PROFESSIONAL", "PROJECT", "CONVERSATIONAL", "KNOWLEDGE")
            } ?: "PERSONAL"
            val safeClassification = memory.classification.takeIf {
                it in setOf("CONFIRMED_FACT", "PREFERENCE", "TEMPORARY", "PROJECT_DECISION", "UNVERIFIED", "HISTORICAL")
            } ?: "CONFIRMED_FACT"
            val safeStatus = memory.status.takeIf {
                it in setOf("APPROVED", "PENDING_REVIEW", "ARCHIVED")
            } ?: "APPROVED"
            val safeProjectId = memory.projectId?.let { sanitizeDocId(it) }?.takeIf { it.isNotBlank() }

            val existingSnap = ref.get().await()
            if (existingSnap.exists()) {
                val updateMap = mutableMapOf<String, Any>(
                    "title" to memory.title.take(160).ifBlank { "Memory" },
                    "content" to memory.content.take(8000).ifBlank { "-" },
                    "category" to safeCategory,
                    "classification" to safeClassification,
                    "tagsCsv" to memory.tagsCsv.take(300),
                    "sourceLabel" to memory.sourceLabel.take(200),
                    "status" to safeStatus,
                    "version" to memory.version.toLong().coerceIn(1L, 1000L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (safeProjectId != null) {
                    updateMap["projectId"] = safeProjectId
                } else if (existingSnap.contains("projectId")) {
                    updateMap["projectId"] = FieldValue.delete()
                }
                ref.update(updateMap).await()
            } else {
                ref.set(
                    CloudMemory(
                        userId = uid,
                        title = memory.title,
                        content = memory.content,
                        category = safeCategory,
                        classification = safeClassification,
                        tagsCsv = memory.tagsCsv,
                        projectId = safeProjectId,
                        sourceLabel = memory.sourceLabel,
                        status = safeStatus,
                        version = memory.version.toLong()
                    ).toCreateMap(uid)
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, activePath)
            Result.failure(e)
        }
    }

    suspend fun deleteCloudMemory(memoryId: String): Result<Unit> {
        var activePath = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val docId = sanitizeDocId(memoryId)
            val ref = db.collection("users").document(uid).collection("memories").document(docId)
            activePath = ref.path
            ref.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, activePath)
            Result.failure(e)
        }
    }

    suspend fun syncMemoriesBidirectional(): Result<String> {
        var activePath = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val memCol = db.collection("users").document(uid).collection("memories")
            activePath = memCol.path

            val localApproved = localDb.memoryDao().getAll().filter { it.status == "APPROVED" }
            var pushed = 0
            for (m in localApproved) {
                upsertCloudMemory(m).getOrThrow()
                pushed++
            }

            val cloudMemories = memCol.get().await()
                .toObjects(CloudMemory::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            var pulled = 0
            for (cm in cloudMemories) {
                if (cm.id.isBlank()) continue
                val existingLocal = localDb.memoryDao().getById(cm.id)
                val cloudVersion = cm.version.toInt().coerceAtLeast(1)
                if (existingLocal == null || cloudVersion >= existingLocal.version) {
                    localDb.memoryDao().upsert(
                        MemoryEntity(
                            id = cm.id,
                            title = cm.title,
                            content = cm.content,
                            category = cm.category,
                            classification = cm.classification,
                            tagsCsv = cm.tagsCsv,
                            projectId = cm.projectId,
                            sourceLabel = cm.sourceLabel.ifBlank { "Cloud sync" },
                            status = cm.status,
                            version = cloudVersion,
                            createdAt = cm.createdAt?.toDate()?.time ?: existingLocal?.createdAt ?: System.currentTimeMillis(),
                            lastAccessedAt = cm.updatedAt?.toDate()?.time ?: System.currentTimeMillis()
                        )
                    )
                    pulled++
                }
            }
            Result.success("Synced $pushed local & $pulled cloud memory record(s)")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, activePath)
            Result.failure(e)
        }
    }

    fun observeEncryptedVaults(userId: String): Flow<List<EncryptedVaultManifest>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user changed" }
        val path = "users/$uid/encrypted_vaults"
        emitAll(
            db.collection("users").document(uid).collection("encrypted_vaults")
                .snapshots()
                .map { snap ->
                    snap.toObjects(EncryptedVaultManifest::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt?.toDate()?.time ?: it.createdAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun exportEncryptedVaultToCloud(
        label: String,
        scope: VaultExportScope,
        passphrase: String,
        vectorStore: PersistentVectorStore
    ): Result<String> {
        var activePath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/encrypted_vaults"
        return try {
            val uid = requireUserId()
            val (payload, envelope) = withContext(Dispatchers.Default) {
                val memories = if (scope.includesVectors) {
                    withContext(Dispatchers.IO) { localDb.memoryDao().getAll() }
                } else emptyList()
                val documents = if (scope.includesDocuments) {
                    withContext(Dispatchers.IO) { localDb.documentDao().getAll() }
                } else emptyList()

                val vectorMapB64 = if (scope.includesVectors && memories.isNotEmpty()) {
                    val cached = withContext(Dispatchers.IO) { vectorStore.loadVectors() }
                    val vectors = if (memories.all { it.id in cached.keys }) {
                        cached
                    } else {
                        withContext(Dispatchers.IO) { vectorStore.rebuildAndPersist(memories).first }
                    }
                    memories.mapNotNull { mem ->
                        vectors[mem.id]?.let { vec ->
                            mem.id to SemanticVectorEngine.encodeVectorBase64(vec)
                        }
                    }.toMap()
                } else emptyMap()

                val stats = if (scope.includesVectors) {
                    withContext(Dispatchers.IO) { vectorStore.readStats(memories.size) }
                } else null

                val p = VaultPayload(
                    scope = scope,
                    exportedAtMs = System.currentTimeMillis(),
                    vectorDim = if (scope.includesVectors) SemanticVectorEngine.EMBEDDING_DIM else 0,
                    vocabTermsIndexed = stats?.vocabTermsIndexed ?: 0,
                    memories = memories,
                    vectorsBase64 = vectorMapB64,
                    documents = documents
                )
                val env = EncryptedCloudVaultCodec.encryptPayload(
                    userId = uid,
                    label = label,
                    passphrase = passphrase,
                    payload = p
                )
                p to env
            }

            val vaultId = sanitizeDocId("vault_${UUID.randomUUID().toString().replace("-", "").take(16)}")
            val vaultRef = db.collection("users").document(uid).collection("encrypted_vaults").document(vaultId)
            val uploadedChunkRefs = mutableListOf<com.google.firebase.firestore.DocumentReference>()

            try {
                // Upload immutable ciphertext chunks FIRST so no manifest ever points to missing chunks.
                envelope.chunksBase64.forEachIndexed { idx, chunkData ->
                    val chunkRef = vaultRef.collection("chunks").document("chunk_$idx")
                    activePath = chunkRef.path
                    chunkRef.set(
                        EncryptedVaultChunk(
                            userId = uid,
                            chunkIndex = idx.toLong(),
                            dataBase64 = chunkData
                        ).toCreateMap(uid)
                    ).await()
                    uploadedChunkRefs.add(chunkRef)
                }

                // Write metadata manifest only after every chunk succeeded.
                activePath = vaultRef.path
                vaultRef.set(
                    EncryptedVaultManifest(
                        userId = uid,
                        label = envelope.label,
                        scope = envelope.scope.firestoreValue,
                        cryptoVersion = envelope.cryptoVersion,
                        kdfIterations = envelope.kdfIterations.toLong(),
                        saltBase64 = envelope.saltBase64,
                        ivBase64 = envelope.ivBase64,
                        ciphertextSha256 = envelope.ciphertextSha256,
                        aadHashHex = envelope.aadHashHex,
                        chunkCount = envelope.chunkCount.toLong(),
                        encryptedBytesSize = envelope.encryptedBytesSize,
                        itemCount = envelope.itemCount.toLong(),
                        vectorDim = envelope.vectorDim.toLong(),
                        hasVectors = envelope.hasVectors,
                        hasDocumentIndex = envelope.hasDocumentIndex
                    ).toCreateMap(uid)
                ).await()
            } catch (uploadError: Exception) {
                // Best-effort cleanup of orphaned chunks on partial upload failure.
                for (ref in uploadedChunkRefs) {
                    runCatching { ref.delete().await() }
                }
                throw uploadError
            }

            val kb = (envelope.encryptedBytesSize / 1024.0).coerceAtLeast(0.1)
            val parts = buildList {
                if (envelope.hasVectors) add("${payload.memories.size} vector memor(ies)")
                if (envelope.hasDocumentIndex) add("${payload.documents.size} indexed doc(s)")
            }.joinToString(" & ")
            Result.success(
                "Encrypted & uploaded $parts (${String.format(java.util.Locale.US, "%.1f", kb)} KB, ${envelope.chunkCount} chunk(s))"
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalArgumentException) {
            Result.failure(e)
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, activePath)
            Result.failure(e)
        }
    }

    suspend fun importEncryptedVaultFromCloud(
        vaultId: String,
        passphrase: String,
        mode: VaultImportMode,
        vectorStore: PersistentVectorStore
    ): Result<String> {
        var activePath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/encrypted_vaults"
        return try {
            val uid = requireUserId()
            val safeVaultId = sanitizeDocId(vaultId)
            val vaultRef = db.collection("users").document(uid).collection("encrypted_vaults").document(safeVaultId)
            activePath = vaultRef.path
            val manifestSnap = vaultRef.get().await()
            val manifest = manifestSnap.toObject(EncryptedVaultManifest::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: return Result.failure(IllegalStateException("Encrypted snapshot not found."))

            activePath = "${vaultRef.path}/chunks"
            val chunkSnaps = vaultRef.collection("chunks").get().await()
            val chunks = chunkSnaps.toObjects(EncryptedVaultChunk::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .sortedBy { it.chunkIndex }
            val expectedCount = manifest.chunkCount.toInt()
            if (chunks.size != expectedCount || chunks.mapIndexed { idx, c -> c.chunkIndex.toInt() == idx }.any { !it }) {
                return Result.failure(
                    IllegalStateException("Snapshot chunks are incomplete (${chunks.size}/$expectedCount). Retry when online.")
                )
            }

            val envelope = EncryptedVaultEnvelope(
                userId = manifest.userId,
                label = manifest.label,
                scope = VaultExportScope.fromFirestore(manifest.scope),
                cryptoVersion = manifest.cryptoVersion,
                kdfIterations = manifest.kdfIterations.toInt(),
                saltBase64 = manifest.saltBase64,
                ivBase64 = manifest.ivBase64,
                ciphertextSha256 = manifest.ciphertextSha256,
                aadHashHex = manifest.aadHashHex,
                chunkCount = expectedCount,
                encryptedBytesSize = manifest.encryptedBytesSize,
                itemCount = manifest.itemCount.toInt(),
                vectorDim = manifest.vectorDim.toInt(),
                hasVectors = manifest.hasVectors,
                hasDocumentIndex = manifest.hasDocumentIndex,
                chunksBase64 = chunks.map { it.dataBase64 }
            )

            // Verify AAD, SHA-256, decrypt, decompress, and parse BEFORE modifying local DB or vectors.
            val payload = withContext(Dispatchers.Default) {
                EncryptedCloudVaultCodec.decryptEnvelope(
                    envelope = envelope,
                    expectedUserId = uid,
                    passphrase = passphrase
                )
            }

            var restoredMemories = 0
            var restoredDocs = 0

            withContext(Dispatchers.IO) {
                localDb.withTransaction {
                    if (payload.scope.includesVectors && manifest.hasVectors) {
                        if (mode == VaultImportMode.REPLACE_SCOPE) {
                            localDb.memoryDao().deleteAll()
                        }
                        for (incoming in payload.memories) {
                            val existing = localDb.memoryDao().getById(incoming.id)
                            val shouldWrite = mode == VaultImportMode.REPLACE_SCOPE ||
                                existing == null ||
                                incoming.version > existing.version ||
                                (incoming.version == existing.version && incoming.lastAccessedAt >= existing.lastAccessedAt)
                            if (shouldWrite) {
                                localDb.memoryDao().upsert(incoming)
                                restoredMemories++
                            }
                        }
                    }

                    if (payload.scope.includesDocuments && manifest.hasDocumentIndex) {
                        if (mode == VaultImportMode.REPLACE_SCOPE) {
                            localDb.documentDao().deleteAll()
                            localDb.documentFtsDao().clearAll()
                        }
                        for (incoming in payload.documents) {
                            val existing = localDb.documentDao().getById(incoming.id)
                            val shouldWrite = mode == VaultImportMode.REPLACE_SCOPE ||
                                existing == null ||
                                incoming.lastAccessedAt >= existing.lastAccessedAt
                            if (shouldWrite) {
                                localDb.documentDao().upsert(incoming)
                                localDb.documentFtsDao().deleteByDocId(incoming.id)
                                localDb.documentFtsDao().insert(incoming.toFtsEntity())
                                restoredDocs++
                            }
                        }
                    }
                }

                if (payload.scope.includesVectors && manifest.hasVectors) {
                    val allMems = localDb.memoryDao().getAll()
                    if (mode == VaultImportMode.REPLACE_SCOPE && payload.vectorsBase64.isNotEmpty()) {
                        vectorStore.restoreVectorsAndPersist(
                            memories = allMems,
                            vectorsBase64 = payload.vectorsBase64,
                            vocabTermsIndexed = payload.vocabTermsIndexed
                        )
                    } else {
                        val merged = vectorStore.loadVectors().mapValues { (_, v) ->
                            SemanticVectorEngine.encodeVectorBase64(v)
                        }.toMutableMap()
                        payload.vectorsBase64.forEach { (id, b64) -> merged[id] = b64 }
                        vectorStore.restoreVectorsAndPersist(
                            memories = allMems,
                            vectorsBase64 = merged,
                            vocabTermsIndexed = payload.vocabTermsIndexed
                        )
                    }
                }
            }

            val summary = buildList {
                if (manifest.hasVectors) add("$restoredMemories vector memor(ies)")
                if (manifest.hasDocumentIndex) add("$restoredDocs indexed doc(s)")
            }.joinToString(" & ").ifBlank { "0 newer items (local copies were already up to date)" }

            Result.success("Decrypted & restored $summary (${mode.label.lowercase()})")
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalArgumentException) {
            Result.failure(e)
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, activePath)
            Result.failure(e)
        }
    }

    suspend fun renameEncryptedVault(vaultId: String, newLabel: String): Result<Unit> {
        var activePath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/encrypted_vaults"
        return try {
            val uid = requireUserId()
            val safeLabel = newLabel.trim().take(80)
            require(safeLabel.isNotBlank()) { "Snapshot label cannot be blank." }
            val ref = db.collection("users").document(uid).collection("encrypted_vaults").document(sanitizeDocId(vaultId))
            activePath = ref.path
            ref.update(
                mapOf(
                    "label" to safeLabel,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, activePath)
            Result.failure(e)
        }
    }

    suspend fun deleteEncryptedVault(vaultId: String): Result<Unit> {
        var activePath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/encrypted_vaults"
        return try {
            val uid = requireUserId()
            val ref = db.collection("users").document(uid).collection("encrypted_vaults").document(sanitizeDocId(vaultId))
            activePath = "${ref.path}/chunks"
            val chunks = ref.collection("chunks").get().await()
            for (doc in chunks.documents) {
                doc.reference.delete().await()
            }
            activePath = ref.path
            ref.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, activePath)
            Result.failure(e)
        }
    }
}
