package com.example.firebase

import android.content.Context
import com.example.R
import com.example.data.local.ArenaDatabase
import com.example.data.local.ConversationEntity
import com.example.data.local.MemoryEntity
import com.example.data.local.MessageEntity
import com.example.data.local.ProjectEntity
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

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
}
