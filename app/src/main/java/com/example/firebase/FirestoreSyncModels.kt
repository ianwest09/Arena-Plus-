package com.example.firebase

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class UserWorkspaceProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val lastSyncNote: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudProject(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val description: String = "",
    val instructions: String = "",
    val category: String = "General",
    val colorHex: String = "#8AB4F8",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toCreateMap(uid: String): Map<String, Any> = mapOf(
        "userId" to uid,
        "name" to name.take(120).ifBlank { "Untitled" },
        "description" to description.take(2000),
        "instructions" to instructions.take(8000),
        "category" to category.take(60).ifBlank { "General" },
        "colorHex" to colorHex.take(16).ifBlank { "#8AB4F8" },
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

@Keep
@IgnoreExtraProperties
data class CloudMemory(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val content: String = "",
    val category: String = "PERSONAL",
    val classification: String = "CONFIRMED_FACT",
    val tagsCsv: String = "",
    val projectId: String? = null,
    val sourceLabel: String = "Manual entry",
    val status: String = "APPROVED",
    val version: Long = 1L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    @Suppress("UNCHECKED_CAST")
    fun toCreateMap(uid: String): Map<String, Any> = mapOf(
        "userId" to uid,
        "title" to title.take(160).ifBlank { "Memory" },
        "content" to content.take(8000).ifBlank { "-" },
        "category" to category,
        "classification" to classification,
        "tagsCsv" to tagsCsv.take(300),
        "projectId" to projectId?.takeIf { it.isNotBlank() && it.matches(Regex("^[a-zA-Z0-9_\\-]+$")) },
        "sourceLabel" to sourceLabel.take(200),
        "status" to status,
        "version" to version.coerceIn(1L, 1000L),
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    ).filterValues { it != null } as Map<String, Any>
}

@Keep
@IgnoreExtraProperties
data class CloudConversation(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val projectId: String? = null,
    val modelId: String = "",
    val tagsCsv: String = "",
    val pinned: Boolean = false,
    val archived: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    @Suppress("UNCHECKED_CAST")
    fun toCreateMap(uid: String): Map<String, Any> = mapOf(
        "userId" to uid,
        "title" to title.take(200).ifBlank { "Conversation" },
        "projectId" to projectId?.takeIf { it.isNotBlank() && it.matches(Regex("^[a-zA-Z0-9_\\-]+$")) },
        "modelId" to modelId.take(120),
        "tagsCsv" to tagsCsv.take(300),
        "pinned" to pinned,
        "archived" to archived,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    ).filterValues { it != null } as Map<String, Any>
}

@Keep
@IgnoreExtraProperties
data class CloudMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val role: String = "user",
    val content: String = "",
    val modelId: String = "",
    val providerName: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toCreateMap(uid: String): Map<String, Any> = mapOf(
        "userId" to uid,
        "role" to role.takeIf { it in setOf("user", "assistant", "system") }.orEmpty().ifBlank { "user" },
        "content" to content.take(64000).ifBlank { " " },
        "modelId" to modelId.take(120),
        "providerName" to providerName.take(120),
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

@Keep
@IgnoreExtraProperties
data class EncryptedVaultManifest(
    @DocumentId val id: String = "",
    val userId: String = "",
    val label: String = "",
    val scope: String = "BOTH",
    val cryptoVersion: String = "ARENACLOUD_AES256GCM_V1",
    val kdfIterations: Long = 100_000L,
    val saltBase64: String = "",
    val ivBase64: String = "",
    val ciphertextSha256: String = "",
    val aadHashHex: String = "",
    val chunkCount: Long = 1L,
    val encryptedBytesSize: Long = 0L,
    val itemCount: Long = 0L,
    val vectorDim: Long = 0L,
    val hasVectors: Boolean = false,
    val hasDocumentIndex: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toCreateMap(uid: String): Map<String, Any> = mapOf(
        "userId" to uid,
        "label" to label.trim().take(80).ifBlank { "Encrypted Snapshot" },
        "scope" to scope.takeIf { it in setOf("VECTORS", "DOCUMENT_INDEX", "BOTH") }.orEmpty().ifBlank { "BOTH" },
        "cryptoVersion" to cryptoVersion,
        "kdfIterations" to kdfIterations.coerceIn(50_000L, 500_000L),
        "saltBase64" to saltBase64,
        "ivBase64" to ivBase64,
        "ciphertextSha256" to ciphertextSha256.lowercase(),
        "aadHashHex" to aadHashHex.lowercase(),
        "chunkCount" to chunkCount.coerceIn(1L, 60L),
        "encryptedBytesSize" to encryptedBytesSize.coerceIn(16L, 15_000_000L),
        "itemCount" to itemCount.coerceIn(0L, 20_000L),
        "vectorDim" to vectorDim.coerceIn(0L, 4096L),
        "hasVectors" to hasVectors,
        "hasDocumentIndex" to hasDocumentIndex,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

@Keep
@IgnoreExtraProperties
data class EncryptedVaultChunk(
    @DocumentId val id: String = "",
    val userId: String = "",
    val chunkIndex: Long = 0L,
    val dataBase64: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    fun toCreateMap(uid: String): Map<String, Any> = mapOf(
        "userId" to uid,
        "chunkIndex" to chunkIndex.coerceIn(0L, 59L),
        "dataBase64" to dataBase64,
        "createdAt" to FieldValue.serverTimestamp()
    )
}
