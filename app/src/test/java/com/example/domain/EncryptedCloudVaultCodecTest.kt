package com.example.domain

import com.example.data.local.DocumentEntity
import com.example.data.local.MemoryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EncryptedCloudVaultCodecTest {

    private fun sampleMemories() = listOf(
        MemoryEntity(
            id = "mem_1",
            title = "Fabric Spec",
            content = "Use 280 GSM combed cotton for winter hoodies.",
            category = "PROJECT",
            classification = "PROJECT_DECISION",
            tagsCsv = "cotton,gsm",
            projectId = "proj_1",
            sourceLabel = "Manual entry",
            status = "APPROVED",
            version = 2,
            createdAt = 1000L,
            lastAccessedAt = 2000L
        ),
        MemoryEntity(
            id = "mem_2",
            title = "Tone Preference",
            content = "Always reply with concise bullet points.",
            category = "PERSONAL",
            classification = "PREFERENCE",
            tagsCsv = "style",
            status = "APPROVED",
            version = 1,
            createdAt = 1500L,
            lastAccessedAt = 2500L
        )
    )

    private fun sampleDocuments() = listOf(
        DocumentEntity(
            id = "doc_1",
            title = "Q4 Supplier Spec.pdf",
            mimeType = "application/pdf",
            fileExtension = "pdf",
            sizeBytes = 4096L,
            extractedText = "MOQ is 500 units per colorway. Lead time is 35 days.",
            summary = "Supplier MOQ and lead time terms",
            detectedDatesCsv = "2026-12-15",
            extractedTablesText = "Color | MOQ\nBlack | 500",
            projectId = "proj_1",
            createdAt = 3000L,
            lastAccessedAt = 4000L
        )
    )

    @Test
    fun roundTrip_encryptsAndDecryptsVectorsAndDocumentIndex() {
        val memories = sampleMemories()
        val docs = sampleDocuments()
        val vectors = memories.associate { m ->
            m.id to SemanticVectorEngine.encodeVectorBase64(SemanticVectorEngine.embed(m.content))
        }
        val payload = VaultPayload(
            scope = VaultExportScope.BOTH,
            exportedAtMs = 5000L,
            vectorDim = SemanticVectorEngine.EMBEDDING_DIM,
            vocabTermsIndexed = 18,
            memories = memories,
            vectorsBase64 = vectors,
            documents = docs
        )

        val envelope = EncryptedCloudVaultCodec.encryptPayload(
            userId = "user_alice",
            label = "Weekly Secure Snapshot",
            passphrase = "Strong!Passphrase#2026",
            payload = payload,
            kdfIterations = 50_000
        )

        assertEquals(EncryptedCloudVaultCodec.CRYPTO_VERSION, envelope.cryptoVersion)
        assertTrue(envelope.hasVectors)
        assertTrue(envelope.hasDocumentIndex)
        assertEquals(3, envelope.itemCount)
        assertEquals(64, envelope.ciphertextSha256.length)
        assertEquals(64, envelope.aadHashHex.length)
        // Ensure zero plaintext leakage in encrypted chunks
        val joined = envelope.chunksBase64.joinToString("")
        assertFalse(joined.contains("combed cotton"))
        assertFalse(joined.contains("Supplier Spec"))

        val decrypted = EncryptedCloudVaultCodec.decryptEnvelope(
            envelope = envelope,
            expectedUserId = "user_alice",
            passphrase = "Strong!Passphrase#2026"
        )

        assertEquals(VaultExportScope.BOTH, decrypted.scope)
        assertEquals(2, decrypted.memories.size)
        assertEquals("Fabric Spec", decrypted.memories.first().title)
        assertEquals(2, decrypted.vectorsBase64.size)
        assertEquals(vectors["mem_1"], decrypted.vectorsBase64["mem_1"])
        assertEquals(1, decrypted.documents.size)
        assertEquals("Q4 Supplier Spec.pdf", decrypted.documents.first().title)
        assertTrue(decrypted.documents.first().extractedText.contains("500 units"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun decrypt_rejectsWrongPassphrase() {
        val payload = VaultPayload(
            scope = VaultExportScope.VECTORS,
            exportedAtMs = 100L,
            vectorDim = SemanticVectorEngine.EMBEDDING_DIM,
            vocabTermsIndexed = 5,
            memories = sampleMemories(),
            vectorsBase64 = emptyMap(),
            documents = emptyList()
        )
        val env = EncryptedCloudVaultCodec.encryptPayload(
            userId = "user_alice",
            label = "Test",
            passphrase = "CorrectPassphrase123",
            payload = payload,
            kdfIterations = 50_000
        )
        EncryptedCloudVaultCodec.decryptEnvelope(env, "user_alice", "WrongPassphrase999")
    }

    @Test(expected = IllegalArgumentException::class)
    fun decrypt_rejectsCrossUserAccountMismatch() {
        val payload = VaultPayload(
            scope = VaultExportScope.DOCUMENT_INDEX,
            exportedAtMs = 100L,
            vectorDim = 0,
            vocabTermsIndexed = 0,
            memories = emptyList(),
            vectorsBase64 = emptyMap(),
            documents = sampleDocuments()
        )
        val env = EncryptedCloudVaultCodec.encryptPayload(
            userId = "user_alice",
            label = "Alice Docs",
            passphrase = "CorrectPassphrase123",
            payload = payload,
            kdfIterations = 50_000
        )
        // Trying to decrypt Alice's ciphertext envelope as Bob must fail closed
        EncryptedCloudVaultCodec.decryptEnvelope(env, "user_bob", "CorrectPassphrase123")
    }

    @Test(expected = IllegalArgumentException::class)
    fun decrypt_rejectsTamperedCiphertextChunk() {
        val payload = VaultPayload(
            scope = VaultExportScope.VECTORS,
            exportedAtMs = 100L,
            vectorDim = SemanticVectorEngine.EMBEDDING_DIM,
            vocabTermsIndexed = 5,
            memories = sampleMemories(),
            vectorsBase64 = emptyMap(),
            documents = emptyList()
        )
        val env = EncryptedCloudVaultCodec.encryptPayload(
            userId = "user_alice",
            label = "Tamper Test",
            passphrase = "CorrectPassphrase123",
            payload = payload,
            kdfIterations = 50_000
        )
        val raw = Base64.getDecoder().decode(env.chunksBase64.joinToString(""))
        raw[0] = (raw[0].toInt() xor 0xFF).toByte()
        val tamperedChunk = Base64.getEncoder().encodeToString(raw)
        val tamperedEnv = env.copy(chunksBase64 = listOf(tamperedChunk))

        EncryptedCloudVaultCodec.decryptEnvelope(tamperedEnv, "user_alice", "CorrectPassphrase123")
    }

    @Test(expected = IllegalArgumentException::class)
    fun encrypt_enforcesMinimumPassphraseLength() {
        val payload = VaultPayload(
            scope = VaultExportScope.VECTORS,
            exportedAtMs = 100L,
            vectorDim = SemanticVectorEngine.EMBEDDING_DIM,
            vocabTermsIndexed = 1,
            memories = sampleMemories(),
            vectorsBase64 = emptyMap(),
            documents = emptyList()
        )
        EncryptedCloudVaultCodec.encryptPayload(
            userId = "user_alice",
            label = "Weak",
            passphrase = "short",
            payload = payload,
            kdfIterations = 50_000
        )
    }

    @Test
    fun encrypt_largeDocumentIndexChunksUnderFirestoreLimit() {
        val pseudoRandomText = buildString {
            val rng = java.util.Random(42L)
            val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789 "
            repeat(260_000) { append(alphabet[rng.nextInt(alphabet.length)]) }
        }
        val docs = listOf(
            DocumentEntity(
                id = "doc_big",
                title = "Big High-Entropy Corpus.txt",
                mimeType = "text/plain",
                fileExtension = "txt",
                sizeBytes = pseudoRandomText.length.toLong(),
                extractedText = pseudoRandomText
            )
        )
        val payload = VaultPayload(
            scope = VaultExportScope.DOCUMENT_INDEX,
            exportedAtMs = 999L,
            vectorDim = 0,
            vocabTermsIndexed = 0,
            memories = emptyList(),
            vectorsBase64 = emptyMap(),
            documents = docs
        )
        val env = EncryptedCloudVaultCodec.encryptPayload(
            userId = "user_alice",
            label = "Chunked Doc Test",
            passphrase = "ChunkedPassphrase123!",
            payload = payload,
            kdfIterations = 50_000
        )
        assertTrue(env.chunksBase64.all { it.length <= EncryptedCloudVaultCodec.CHUNK_CHAR_LIMIT })
        assertEquals(env.chunkCount, env.chunksBase64.size)

        val restored = EncryptedCloudVaultCodec.decryptEnvelope(env, "user_alice", "ChunkedPassphrase123!")
        assertEquals(pseudoRandomText.length, restored.documents.first().extractedText.length)
    }
}
