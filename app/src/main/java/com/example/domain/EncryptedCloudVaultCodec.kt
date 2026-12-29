package com.example.domain

import com.example.data.local.DocumentEntity
import com.example.data.local.MemoryEntity
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

enum class VaultExportScope(val firestoreValue: String, val label: String) {
    VECTORS("VECTORS", "Vectors"),
    DOCUMENT_INDEX("DOCUMENT_INDEX", "Doc Index"),
    BOTH("BOTH", "Both");

    val includesVectors: Boolean get() = this == VECTORS || this == BOTH
    val includesDocuments: Boolean get() = this == DOCUMENT_INDEX || this == BOTH

    companion object {
        fun fromFirestore(value: String): VaultExportScope =
            entries.firstOrNull { it.firestoreValue == value } ?: BOTH
    }
}

enum class VaultImportMode(val label: String) {
    MERGE("Merge"),
    REPLACE_SCOPE("Replace")
}

data class VaultPayload(
    val scope: VaultExportScope,
    val exportedAtMs: Long,
    val vectorDim: Int,
    val vocabTermsIndexed: Int,
    val memories: List<MemoryEntity>,
    val vectorsBase64: Map<String, String>,
    val documents: List<DocumentEntity>
)

data class EncryptedVaultEnvelope(
    val userId: String,
    val label: String,
    val scope: VaultExportScope,
    val cryptoVersion: String,
    val kdfIterations: Int,
    val saltBase64: String,
    val ivBase64: String,
    val ciphertextSha256: String,
    val aadHashHex: String,
    val chunkCount: Int,
    val encryptedBytesSize: Long,
    val itemCount: Int,
    val vectorDim: Int,
    val hasVectors: Boolean,
    val hasDocumentIndex: Boolean,
    val chunksBase64: List<String>
)

/**
 * Pure-JVM client-side AES-256-GCM + PBKDF2-HMAC-SHA256 + GZIP envelope codec
 * for zero-knowledge export and import of offline vector memories and document
 * search indexes through Firebase Firestore.
 *
 * No plaintext memory titles, contents, vectors, or document excerpts are stored
 * outside the authenticated ciphertext. Passphrases are never persisted or logged.
 */
object EncryptedCloudVaultCodec {

    const val CRYPTO_VERSION = "ARENACLOUD_AES256GCM_V1"
    const val DEFAULT_KDF_ITERATIONS = 100_000
    const val MIN_PASSPHRASE_LENGTH = 8
    const val CHUNK_CHAR_LIMIT = 240_000
    const val MAX_CHUNKS = 60
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val MAX_ENCRYPTED_BYTES = 15_000_000L
    private const val MAX_DECOMPRESSED_BYTES = 64 * 1024 * 1024

    fun buildAad(userId: String, scope: VaultExportScope): ByteArray {
        val canonical = "$CRYPTO_VERSION|user=$userId|scope=${scope.firestoreValue}|ver=1"
        return canonical.toByteArray(Charsets.UTF_8)
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun encryptPayload(
        userId: String,
        label: String,
        passphrase: String,
        payload: VaultPayload,
        kdfIterations: Int = DEFAULT_KDF_ITERATIONS
    ): EncryptedVaultEnvelope {
        require(userId.isNotBlank()) { "Authenticated user ID is required." }
        require(passphrase.length >= MIN_PASSPHRASE_LENGTH) {
            "Passphrase must be at least $MIN_PASSPHRASE_LENGTH characters."
        }
        require(kdfIterations in 50_000..500_000) { "Unsupported KDF iteration count." }
        val hasVectors = payload.scope.includesVectors && payload.memories.isNotEmpty()
        val hasDocs = payload.scope.includesDocuments && payload.documents.isNotEmpty()
        require(hasVectors || hasDocs) {
            "Nothing to export for the selected scope."
        }

        val jsonBytes = serializePayload(payload).toByteArray(Charsets.UTF_8)
        val compressedBytes = gzipCompress(jsonBytes)

        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }
        val aad = buildAad(userId, payload.scope)

        val key = deriveKey(passphrase, salt, kdfIterations)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(aad)
        val ciphertext = cipher.doFinal(compressedBytes)

        require(ciphertext.size.toLong() <= MAX_ENCRYPTED_BYTES) {
            "Encrypted export exceeds the 15 MB cloud vault limit. Export vectors and document index separately."
        }

        val fullBase64 = Base64.getEncoder().encodeToString(ciphertext)
        val chunks = fullBase64.chunked(CHUNK_CHAR_LIMIT)
        require(chunks.size in 1..MAX_CHUNKS) {
            "Encrypted export requires too many chunks (${chunks.size})."
        }

        val safeLabel = label.trim().take(80).ifBlank {
            when (payload.scope) {
                VaultExportScope.VECTORS -> "Vector Memories Snapshot"
                VaultExportScope.DOCUMENT_INDEX -> "Document Index Snapshot"
                VaultExportScope.BOTH -> "Vectors & Doc Index Snapshot"
            }
        }

        val itemCount = (if (hasVectors) payload.memories.size else 0) +
            (if (hasDocs) payload.documents.size else 0)

        return EncryptedVaultEnvelope(
            userId = userId,
            label = safeLabel,
            scope = payload.scope,
            cryptoVersion = CRYPTO_VERSION,
            kdfIterations = kdfIterations,
            saltBase64 = Base64.getEncoder().encodeToString(salt),
            ivBase64 = Base64.getEncoder().encodeToString(iv),
            ciphertextSha256 = sha256Hex(ciphertext),
            aadHashHex = sha256Hex(aad),
            chunkCount = chunks.size,
            encryptedBytesSize = ciphertext.size.toLong(),
            itemCount = itemCount,
            vectorDim = if (hasVectors) payload.vectorDim.coerceIn(1, 4096) else 0,
            hasVectors = hasVectors,
            hasDocumentIndex = hasDocs,
            chunksBase64 = chunks
        )
    }

    fun decryptEnvelope(
        envelope: EncryptedVaultEnvelope,
        expectedUserId: String,
        passphrase: String
    ): VaultPayload {
        require(passphrase.isNotBlank()) { "Enter the snapshot passphrase to decrypt." }
        require(envelope.cryptoVersion == CRYPTO_VERSION) { "Unsupported vault encryption format." }
        require(envelope.userId == expectedUserId) { "Snapshot belongs to a different account." }
        require(envelope.kdfIterations in 50_000..500_000) { "Invalid key derivation parameters." }
        require(envelope.chunkCount in 1..MAX_CHUNKS && envelope.chunksBase64.size == envelope.chunkCount) {
            "Snapshot is incomplete (${envelope.chunksBase64.size}/${envelope.chunkCount} chunks received)."
        }

        val aad = buildAad(expectedUserId, envelope.scope)
        val actualAadHash = sha256Hex(aad)
        require(constantTimeEqualsHex(actualAadHash, envelope.aadHashHex)) {
            "Snapshot security context check failed."
        }

        val ciphertext = Base64.getDecoder().decode(envelope.chunksBase64.joinToString(""))
        require(ciphertext.size.toLong() == envelope.encryptedBytesSize) {
            "Encrypted payload size mismatch. Snapshot may be corrupted."
        }
        val actualSha = sha256Hex(ciphertext)
        require(constantTimeEqualsHex(actualSha, envelope.ciphertextSha256)) {
            "Integrity check failed: encrypted snapshot was modified."
        }

        val salt = Base64.getDecoder().decode(envelope.saltBase64)
        val iv = Base64.getDecoder().decode(envelope.ivBase64)
        val key = deriveKey(passphrase, salt, envelope.kdfIterations)

        val compressedBytes = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(aad)
            cipher.doFinal(ciphertext)
        } catch (_: Exception) {
            throw IllegalArgumentException(
                "Could not decrypt snapshot. Verify your passphrase and try again."
            )
        }

        val jsonBytes = gzipDecompressBounded(compressedBytes)
        return deserializePayload(String(jsonBytes, Charsets.UTF_8))
    }

    internal fun serializePayload(payload: VaultPayload): String {
        val root = JSONObject()
        root.put("format", CRYPTO_VERSION)
        root.put("scope", payload.scope.firestoreValue)
        root.put("exportedAtMs", payload.exportedAtMs)
        root.put("vectorDim", payload.vectorDim)
        root.put("vocabTermsIndexed", payload.vocabTermsIndexed)

        val memArr = JSONArray()
        if (payload.scope.includesVectors) {
            payload.memories.forEach { m ->
                memArr.put(
                    JSONObject()
                        .put("id", m.id)
                        .put("title", m.title)
                        .put("content", m.content)
                        .put("category", m.category)
                        .put("classification", m.classification)
                        .put("tagsCsv", m.tagsCsv)
                        .put("projectId", m.projectId ?: "")
                        .put("sourceConversationId", m.sourceConversationId ?: "")
                        .put("sourceLabel", m.sourceLabel)
                        .put("status", m.status)
                        .put("version", m.version)
                        .put("createdAt", m.createdAt)
                        .put("lastAccessedAt", m.lastAccessedAt)
                )
            }
        }
        root.put("memories", memArr)

        val vecObj = JSONObject()
        if (payload.scope.includesVectors) {
            payload.vectorsBase64.forEach { (id, b64) ->
                if (b64.isNotBlank()) vecObj.put(id, b64)
            }
        }
        root.put("vectors", vecObj)

        val docArr = JSONArray()
        if (payload.scope.includesDocuments) {
            payload.documents.forEach { d ->
                docArr.put(
                    JSONObject()
                        .put("id", d.id)
                        .put("title", d.title)
                        .put("mimeType", d.mimeType)
                        .put("fileExtension", d.fileExtension)
                        .put("sizeBytes", d.sizeBytes)
                        .put("extractedText", d.extractedText)
                        .put("extractionNote", d.extractionNote)
                        .put("summary", d.summary)
                        .put("detectedDatesCsv", d.detectedDatesCsv)
                        .put("extractedTablesText", d.extractedTablesText)
                        .put("projectId", d.projectId ?: "")
                        .put("memorySaved", d.memorySaved)
                        .put("createdAt", d.createdAt)
                        .put("lastAccessedAt", d.lastAccessedAt)
                )
            }
        }
        root.put("documents", docArr)

        return root.toString()
    }

    internal fun deserializePayload(json: String): VaultPayload {
        val root = JSONObject(json)
        val scope = VaultExportScope.fromFirestore(root.optString("scope", "BOTH"))
        val exportedAtMs = root.optLong("exportedAtMs", System.currentTimeMillis())
        val vectorDim = root.optInt("vectorDim", SemanticVectorEngine.EMBEDDING_DIM)
        val vocabTermsIndexed = root.optInt("vocabTermsIndexed", 0)

        val memories = mutableListOf<MemoryEntity>()
        root.optJSONArray("memories")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val id = o.optString("id").trim()
                if (id.isBlank()) continue
                memories.add(
                    MemoryEntity(
                        id = id,
                        title = o.optString("title"),
                        content = o.optString("content"),
                        category = o.optString("category", "KNOWLEDGE"),
                        classification = o.optString("classification", "CONFIRMED_FACT"),
                        tagsCsv = o.optString("tagsCsv"),
                        projectId = o.optString("projectId").ifBlank { null },
                        sourceConversationId = o.optString("sourceConversationId").ifBlank { null },
                        sourceLabel = o.optString("sourceLabel", "Encrypted cloud vault"),
                        status = o.optString("status", "APPROVED"),
                        version = o.optInt("version", 1).coerceAtLeast(1),
                        createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                        lastAccessedAt = o.optLong("lastAccessedAt", System.currentTimeMillis())
                    )
                )
            }
        }

        val vectors = linkedMapOf<String, String>()
        root.optJSONObject("vectors")?.let { obj ->
            obj.keys().forEach { id ->
                val b64 = obj.optString(id)
                if (b64.isNotBlank()) vectors[id] = b64
            }
        }

        val documents = mutableListOf<DocumentEntity>()
        root.optJSONArray("documents")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val id = o.optString("id").trim()
                if (id.isBlank()) continue
                documents.add(
                    DocumentEntity(
                        id = id,
                        title = o.optString("title"),
                        mimeType = o.optString("mimeType", "text/plain"),
                        fileExtension = o.optString("fileExtension", "txt"),
                        sizeBytes = o.optLong("sizeBytes", 0L).coerceAtLeast(0L),
                        extractedText = o.optString("extractedText"),
                        extractionNote = o.optString("extractionNote"),
                        summary = o.optString("summary"),
                        detectedDatesCsv = o.optString("detectedDatesCsv"),
                        extractedTablesText = o.optString("extractedTablesText"),
                        projectId = o.optString("projectId").ifBlank { null },
                        memorySaved = o.optBoolean("memorySaved", false),
                        createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                        lastAccessedAt = o.optLong("lastAccessedAt", System.currentTimeMillis())
                    )
                )
            }
        }

        return VaultPayload(
            scope = scope,
            exportedAtMs = exportedAtMs,
            vectorDim = vectorDim,
            vocabTermsIndexed = vocabTermsIndexed,
            memories = memories,
            vectorsBase64 = vectors,
            documents = documents
        )
    }

    private fun deriveKey(passphrase: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val chars = passphrase.toCharArray()
        return try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            val spec = PBEKeySpec(chars, salt, iterations, 256)
            val keyBytes = factory.generateSecret(spec).encoded
            SecretKeySpec(keyBytes, "AES")
        } finally {
            chars.fill('\u0000')
        }
    }

    private fun gzipCompress(input: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { gz -> gz.write(input) }
        return out.toByteArray()
    }

    private fun gzipDecompressBounded(input: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPInputStream(ByteArrayInputStream(input)).use { gz ->
            val buf = ByteArray(8192)
            var total = 0
            while (true) {
                val read = gz.read(buf)
                if (read <= 0) break
                total += read
                if (total > MAX_DECOMPRESSED_BYTES) {
                    throw IllegalArgumentException("Encrypted snapshot exceeds safe decompression limit.")
                }
                out.write(buf, 0, read)
            }
        }
        return out.toByteArray()
    }

    private fun constantTimeEqualsHex(a: String, b: String): Boolean =
        MessageDigest.isEqual(
            a.lowercase().toByteArray(Charsets.US_ASCII),
            b.lowercase().toByteArray(Charsets.US_ASCII)
        )
}
