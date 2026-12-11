package com.assistant.gemini.backup

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pure AES-256-GCM + PBKDF2-HMAC-SHA256 encryption for Settings & App Config backups.
 * Allows safely storing settings backups (including optional API keys & Telegram hash)
 * on Google Drive, Nextcloud, MEGA, or local storage.
 */
object SettingsBackupCrypto {
    private const val MAGIC_PREFIX = "AA_ENC_V1:"
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val PBKDF2_ITERATIONS = 100_000
    private const val KEY_BITS = 256
    private const val GCM_TAG_BITS = 128

    fun isEncryptedPayload(raw: String): Boolean =
        raw.trimStart().startsWith(MAGIC_PREFIX)

    fun encrypt(plainText: String, passphrase: String): String {
        require(passphrase.length >= 4) { "Passphrase must be at least 4 characters." }
        val rng = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { rng.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { rng.nextBytes(it) }

        val key = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))

        val encoder = Base64.getEncoder()
        return "$MAGIC_PREFIX${encoder.encodeToString(salt)}:${encoder.encodeToString(iv)}:${encoder.encodeToString(ciphertext)}"
    }

    fun decrypt(encryptedPayload: String, passphrase: String): String {
        val trimmed = encryptedPayload.trim()
        require(trimmed.startsWith(MAGIC_PREFIX)) { "Not an encrypted backup file." }
        require(passphrase.isNotEmpty()) { "Enter the passphrase to decrypt this backup." }

        val parts = trimmed.removePrefix(MAGIC_PREFIX).split(":")
        require(parts.size == 3) { "Corrupted encrypted backup format." }

        val decoder = Base64.getDecoder()
        val salt = decoder.decode(parts[0])
        val iv = decoder.decode(parts[1])
        val ciphertext = decoder.decode(parts[2])

        val key = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val plainBytes = try {
            cipher.doFinal(ciphertext)
        } catch (e: Exception) {
            throw IllegalArgumentException("Incorrect passphrase or corrupted backup file.", e)
        }
        return String(plainBytes, Charsets.UTF_8)
    }

    private fun deriveKey(passphrase: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val keyBytes = factory.generateSecret(spec).encoded
        return SecretKeySpec(keyBytes, "AES")
    }
}
