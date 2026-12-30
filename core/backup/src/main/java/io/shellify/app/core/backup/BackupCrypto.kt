package io.shellify.app.core.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypts backups in chunks, because AES-GCM keeps all of its input in memory and website data can be larger than that.
 *
 * Format: `[magic 8][salt 32][nonce prefix 7]`, then chunks of `[ciphertext][tag 16]`. The nonce of a chunk is
 * `[prefix 7][number 4][1 for the last chunk, else 0]`, so chunks cannot be changed, moved, left out or cut off unnoticed.
 *
 * Shellify 1.4.3 and older wrote `[salt 32][nonce 12][ciphertext and tag]` in one piece. That is still read.
 */
object BackupCrypto {

    private const val PBKDF2_ITERATIONS = 100_000
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_LENGTH = 32
    private const val IV_LENGTH = 12
    private const val GCM_TAG_BITS = 128
    private const val ALGORITHM = "AES/GCM/NoPadding"

    private val MAGIC = "SHPWAB\u0000\u0002".toByteArray(Charsets.US_ASCII)
    internal const val CHUNK_LENGTH = 256 * 1024
    internal const val TAG_LENGTH = GCM_TAG_BITS / 8
    internal const val NONCE_PREFIX_LENGTH = 7

    fun encrypt(data: ByteArray, password: String): ByteArray =
        ByteArrayOutputStream().also { out -> encryptTo(out, password).use { it.write(data) } }.toByteArray()

    fun decrypt(data: ByteArray, password: String): ByteArray = open(ByteArrayInputStream(data), password).use { it.readBytes() }

    /** Encrypts everything that is written to the result into [out]. Only complete once the result is closed. */
    fun encryptTo(out: OutputStream, password: String): OutputStream {
        val salt = random(SALT_LENGTH)
        val prefix = random(NONCE_PREFIX_LENGTH)
        out.write(MAGIC + salt + prefix)
        return EncryptingStream(out, ChunkCipher(Cipher.ENCRYPT_MODE, deriveKey(password, salt), prefix))
    }

    /**
     * Decrypts [source]. Reading throws at the first chunk that is damaged or was made with another password. That the end
     * is not missing is only known when everything was read.
     */
    fun open(source: InputStream, password: String): InputStream {
        val start = source.readUpTo(MAGIC.size)
        if (!start.contentEquals(MAGIC)) return ByteArrayInputStream(decryptOldFormat(start + source.readBytes(), password))
        val salt = source.readUpTo(SALT_LENGTH)
        val prefix = source.readUpTo(NONCE_PREFIX_LENGTH)
        require(prefix.size == NONCE_PREFIX_LENGTH) { "Invalid backup file" }
        return DecryptingStream(source, ChunkCipher(Cipher.DECRYPT_MODE, deriveKey(password, salt), prefix))
    }

    private fun decryptOldFormat(data: ByteArray, password: String): ByteArray {
        val start = SALT_LENGTH + IV_LENGTH
        require(data.size > start) { "Invalid backup file" }
        val key = deriveKey(password, data.copyOfRange(0, SALT_LENGTH))
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, data, SALT_LENGTH, IV_LENGTH))
        return cipher.doFinal(data, start, data.size - start)
    }

    private fun random(length: Int) = ByteArray(length).also { SecureRandom().nextBytes(it) }

    private fun deriveKey(password: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_LENGTH_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
    }

    internal class ChunkCipher(private val mode: Int, private val key: SecretKeySpec, private val prefix: ByteArray) {
        private val cipher = Cipher.getInstance(ALGORITHM)
        private var number = 0

        fun next(chunk: ByteArray, length: Int, isLast: Boolean): ByteArray {
            check(number >= 0) { "The backup is too large" }
            val nonce = prefix + ByteArray(Int.SIZE_BYTES) { (number ushr (Byte.SIZE_BITS * it)).toByte() } + (if (isLast) 1 else 0)
            number++
            cipher.init(mode, key, GCMParameterSpec(GCM_TAG_BITS, nonce))
            return cipher.doFinal(chunk, 0, length)
        }
    }
}

private class EncryptingStream(private val out: OutputStream, private val cipher: BackupCrypto.ChunkCipher) : OutputStream() {
    private val chunk = ByteArray(BackupCrypto.CHUNK_LENGTH)
    private var length = 0
    private var isClosed = false

    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

    override fun write(b: ByteArray, off: Int, len: Int) {
        var done = 0
        while (done < len) {
            // Not when the chunk gets full: only here it is certain that another one follows.
            if (length == chunk.size) writeChunk(isLast = false)
            val count = minOf(len - done, chunk.size - length)
            b.copyInto(chunk, length, off + done, off + done + count)
            length += count
            done += count
        }
    }

    private fun writeChunk(isLast: Boolean) {
        out.write(cipher.next(chunk, length, isLast))
        length = 0
    }

    override fun flush() = out.flush()

    override fun close() {
        if (isClosed) return
        isClosed = true
        out.use { writeChunk(isLast = true) }
    }
}

private class DecryptingStream(private val source: InputStream, private val cipher: BackupCrypto.ChunkCipher) : InputStream() {
    private var following = source.readUpTo(ENCRYPTED_LENGTH)
    private var chunk = ByteArray(0)
    private var position = 0
    private var isAtEnd = false

    override fun read(): Int {
        val single = ByteArray(1)
        return if (read(single, 0, 1) < 0) -1 else single[0].toInt() and BYTE_MASK
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        while (position == chunk.size) {
            if (isAtEnd) return -1
            nextChunk()
        }
        val count = minOf(len, chunk.size - position)
        chunk.copyInto(b, off, position, position + count)
        position += count
        return count
    }

    private fun nextChunk() {
        val current = following
        following = if (current.size == ENCRYPTED_LENGTH) source.readUpTo(ENCRYPTED_LENGTH) else ByteArray(0)
        isAtEnd = following.isEmpty()
        chunk = cipher.next(current, current.size, isLast = isAtEnd)
        position = 0
    }

    override fun close() = source.close()

    private companion object {
        const val ENCRYPTED_LENGTH = BackupCrypto.CHUNK_LENGTH + BackupCrypto.TAG_LENGTH
        const val BYTE_MASK = 0xFF
    }
}

/** Less than [length] bytes only at the end of the stream. */
private fun InputStream.readUpTo(length: Int): ByteArray {
    val bytes = ByteArray(length)
    var done = 0
    while (done < length) {
        val count = read(bytes, done, length - done)
        if (count < 0) return bytes.copyOf(done)
        done += count
    }
    return bytes
}
