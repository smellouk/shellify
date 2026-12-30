package io.shellify.app.core.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class BackupCryptoTest {

    private val password = "correct-horse-battery-staple"
    private val plaintext = "Hello, Shellify backup!".toByteArray()

    @Test
    fun `encrypt and decrypt round-trip produces original data`() {
        val encrypted = BackupCrypto.encrypt(plaintext, password)
        val decrypted = BackupCrypto.decrypt(encrypted, password)
        assertArrayEquals(plaintext, decrypted)
    }

    @Test
    fun `encrypt produces output larger than input due to salt, iv, and GCM tag`() {
        val encrypted = BackupCrypto.encrypt(plaintext, password)
        // salt(32) + iv(12) + ciphertext + GCM tag(16) > plaintext
        assertTrue(encrypted.size > plaintext.size + 32 + 12)
    }

    @Test
    fun `encrypt produces different ciphertext each call due to random salt`() {
        val enc1 = BackupCrypto.encrypt(plaintext, password)
        val enc2 = BackupCrypto.encrypt(plaintext, password)
        // Salts are random; ciphertexts must differ
        assertTrue(!enc1.contentEquals(enc2))
    }

    @Test
    fun `decrypt with wrong password throws exception`() {
        val encrypted = BackupCrypto.encrypt(plaintext, password)
        assertThrows(Exception::class.java) {
            BackupCrypto.decrypt(encrypted, "wrong-password")
        }
    }

    @Test
    fun `decrypt with truncated data throws IllegalArgumentException`() {
        val tooShort = ByteArray(10)
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.decrypt(tooShort, password)
        }
    }

    @Test
    fun `decrypt with data exactly at boundary throws IllegalArgumentException`() {
        // Boundary is SALT_LENGTH(32) + IV_LENGTH(12) = 44 bytes; must be strictly greater
        val boundary = ByteArray(44)
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.decrypt(boundary, password)
        }
    }

    @Test
    fun `encrypt and decrypt work with empty plaintext`() {
        val empty = ByteArray(0)
        val encrypted = BackupCrypto.encrypt(empty, password)
        val decrypted = BackupCrypto.decrypt(encrypted, password)
        assertArrayEquals(empty, decrypted)
    }

    @Test
    fun `encrypt and decrypt work with large data`() {
        val large = ByteArray(1024 * 1024) { it.toByte() }
        val encrypted = BackupCrypto.encrypt(large, password)
        val decrypted = BackupCrypto.decrypt(encrypted, password)
        assertArrayEquals(large, decrypted)
    }

    @Test
    fun `encrypt and decrypt work with unicode password`() {
        val unicodePassword = "パスワード123"
        val encrypted = BackupCrypto.encrypt(plaintext, unicodePassword)
        val decrypted = BackupCrypto.decrypt(encrypted, unicodePassword)
        assertArrayEquals(plaintext, decrypted)
    }

    @Test
    fun `sizes around the end of a chunk round-trip`() {
        listOf(-1, 0, 1).map { 2 * BackupCrypto.CHUNK_LENGTH + it }.forEach { size ->
            val data = ByteArray(size) { it.toByte() }
            assertArrayEquals(data, BackupCrypto.decrypt(BackupCrypto.encrypt(data, password), password))
        }
    }

    @Test
    fun `a backup that lost its last chunks is refused`() {
        val encrypted = BackupCrypto.encrypt(ByteArray(3 * BackupCrypto.CHUNK_LENGTH), password)
        assertRefused(encrypted.copyOf(HEADER + CHUNK))
        assertRefused(encrypted.copyOf(HEADER + CHUNK + 5))
        assertRefused(encrypted.copyOf(HEADER))
    }

    @Test
    fun `chunks in another order are refused`() {
        val encrypted = BackupCrypto.encrypt(ByteArray(3 * BackupCrypto.CHUNK_LENGTH), password)
        val swapped = encrypted.copyOf()
        encrypted.copyInto(swapped, HEADER, HEADER + CHUNK, HEADER + 2 * CHUNK)
        encrypted.copyInto(swapped, HEADER + CHUNK, HEADER, HEADER + CHUNK)
        assertRefused(swapped)
    }

    @Test
    fun `a backup from Shellify 1_4_3 can still be opened`() {
        val salt = ByteArray(32) { 1 }
        val nonce = ByteArray(12) { 2 }
        val spec = PBEKeySpec(password.toCharArray(), salt, 100_000, 256)
        val key = SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce)) }
        val file = salt + nonce + cipher.doFinal("old backup".toByteArray())
        assertEquals("old backup", BackupCrypto.decrypt(file, password).decodeToString())
    }

    private fun assertRefused(file: ByteArray) {
        assertTrue(runCatching { BackupCrypto.decrypt(file, password) }.isFailure)
    }

    private companion object {
        const val HEADER = 8 + 32 + BackupCrypto.NONCE_PREFIX_LENGTH
        const val CHUNK = BackupCrypto.CHUNK_LENGTH + BackupCrypto.TAG_LENGTH
    }
}
