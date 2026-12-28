package com.example.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Hardware-backed Android Keystore vault for encrypting provider API keys at rest
 * and passphrase-based AES-256-GCM encryption for portable backup archives.
 * Never logs plaintext secrets.
 */
class KeystoreVault {

    private val keyAlias = "arena_studio_master_key_v1"
    private val gcmTagBits = 128
    private val ivLengthBytes = 12
    private val prefix = "enc_v1:"

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = keyStore.getKey(keyAlias, null)
        if (existing is SecretKey) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    fun encryptSecret(plaintext: String): String {
        if (plaintext.isBlank()) return ""
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val cipherText = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(iv.size + cipherText.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(cipherText, 0, combined, iv.size, cipherText.size)
            prefix + Base64.encodeToString(combined, Base64.NO_WRAP)
        } catch (_: Exception) {
            ""
        }
    }

    fun decryptSecret(stored: String): String {
        if (stored.isBlank()) return ""
        if (!stored.startsWith(prefix)) return ""
        return try {
            val raw = Base64.decode(stored.removePrefix(prefix), Base64.NO_WRAP)
            if (raw.size <= ivLengthBytes) return ""
            val iv = raw.copyOfRange(0, ivLengthBytes)
            val cipherText = raw.copyOfRange(ivLengthBytes, raw.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(gcmTagBits, iv))
            String(cipher.doFinal(cipherText), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    fun maskKey(plaintext: String): String {
        if (plaintext.isBlank()) return "Not configured"
        if (plaintext.length <= 8) return "••••••••"
        return "${plaintext.take(4)}••••${plaintext.takeLast(4)}"
    }

    fun encryptBackupBytes(plaintext: ByteArray, passphrase: String): ByteArray {
        val random = SecureRandom()
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val iv = ByteArray(ivLengthBytes).also { random.nextBytes(it) }
        val key = derivePassphraseKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(gcmTagBits, iv))
        val ciphertext = cipher.doFinal(plaintext)

        val header = "ARENABAK1".toByteArray(Charsets.US_ASCII) // 9 bytes
        return ByteArray(header.size + salt.size + iv.size + ciphertext.size).apply {
            var pos = 0
            System.arraycopy(header, 0, this, pos, header.size); pos += header.size
            System.arraycopy(salt, 0, this, pos, salt.size); pos += salt.size
            System.arraycopy(iv, 0, this, pos, iv.size); pos += iv.size
            System.arraycopy(ciphertext, 0, this, pos, ciphertext.size)
        }
    }

    fun decryptBackupBytes(archive: ByteArray, passphrase: String): ByteArray {
        val header = "ARENABAK1".toByteArray(Charsets.US_ASCII)
        require(archive.size > header.size + 16 + ivLengthBytes) { "Invalid backup archive format." }
        val actualHeader = archive.copyOfRange(0, header.size)
        require(actualHeader.contentEquals(header)) { "Unrecognized Arena Studio backup header." }
        val saltStart = header.size
        val ivStart = saltStart + 16
        val dataStart = ivStart + ivLengthBytes
        val salt = archive.copyOfRange(saltStart, ivStart)
        val iv = archive.copyOfRange(ivStart, dataStart)
        val ciphertext = archive.copyOfRange(dataStart, archive.size)
        val key = derivePassphraseKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(gcmTagBits, iv))
        return cipher.doFinal(ciphertext)
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun derivePassphraseKey(passphrase: String, salt: ByteArray): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, 65536, 256)
        val keyBytes = factory.generateSecret(spec).encoded
        return SecretKeySpec(keyBytes, "AES")
    }
}
