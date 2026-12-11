package com.assistant.gemini.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SettingsBackupCryptoTest {

    @Test
    fun encryptAndDecryptRoundTripPreservesJsonPayload() {
        val original = """{"formatVersion":1,"geminiApiKey":"AIzaSecret123","wakePhrases":"okay friday"}"""
        val encrypted = SettingsBackupCrypto.encrypt(original, "SuperSecretPass99!")

        assertTrue(SettingsBackupCrypto.isEncryptedPayload(encrypted))
        assertFalse(encrypted.contains("AIzaSecret123"))

        val decrypted = SettingsBackupCrypto.decrypt(encrypted, "SuperSecretPass99!")
        assertEquals(original, decrypted)
    }

    @Test
    fun encryptionUsesFreshRandomSaltAndIvEachTime() {
        val plain = """{"theme":"DARK"}"""
        val e1 = SettingsBackupCrypto.encrypt(plain, "passphrase123")
        val e2 = SettingsBackupCrypto.encrypt(plain, "passphrase123")

        assertNotEquals(e1, e2)
        assertEquals(plain, SettingsBackupCrypto.decrypt(e1, "passphrase123"))
        assertEquals(plain, SettingsBackupCrypto.decrypt(e2, "passphrase123"))
    }

    @Test
    fun decryptWithWrongPassphraseThrows() {
        val encrypted = SettingsBackupCrypto.encrypt("""{"ok":true}""", "correct-pass")
        try {
            SettingsBackupCrypto.decrypt(encrypted, "wrong-pass")
            fail("Expected decryption with wrong passphrase to fail")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("Incorrect passphrase"))
        }
    }

    @Test
    fun plainJsonIsNotDetectedAsEncrypted() {
        assertFalse(SettingsBackupCrypto.isEncryptedPayload("""{"formatVersion":1}"""))
    }
}
