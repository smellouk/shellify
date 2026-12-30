package io.shellify.app.core.backup

import java.io.InputStream

/**
 * The ZIP archive of a backup that was decrypted once from start to end, so the password is right and nothing is missing.
 * It is decrypted again each time it is opened, because website data can be too large for the memory.
 */
fun interface BackupContent {
    fun open(): InputStream
}
