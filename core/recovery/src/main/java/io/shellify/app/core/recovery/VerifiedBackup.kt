package io.shellify.app.core.recovery

import android.content.ContentResolver
import android.net.Uri
import java.io.IOException

/**
 * The content of a backup that was read back from the file the user chose. There is no other way to get one, so nothing
 * that asks for it can run before the file is known to be good.
 */
internal class VerifiedBackup private constructor(val content: ByteArray) {

    companion object {

        /** Writes [encrypted] to [target] and reads it again. @param open decrypts, and throws when that is not possible */
        fun write(encrypted: ByteArray, target: BackupFile, open: (ByteArray) -> ByteArray): VerifiedBackup {
            target.write(encrypted)
            val written = target.read()
            if (!written.contentEquals(encrypted)) throw IOException("The backup file is not complete")
            return VerifiedBackup(open(written))
        }

        /** Reads a backup that exists already. */
        fun read(source: BackupFile, open: (ByteArray) -> ByteArray) = VerifiedBackup(open(source.read()))
    }
}

internal interface BackupFile {
    fun write(bytes: ByteArray)
    fun read(): ByteArray
}

internal class DocumentBackupFile(private val resolver: ContentResolver, private val uri: Uri) : BackupFile {

    // "wt": the user can choose a file that exists and is longer.
    override fun write(bytes: ByteArray) =
        (resolver.openOutputStream(uri, "wt") ?: throw IOException("Cannot write the backup file")).use { it.write(bytes) }

    override fun read(): ByteArray =
        (resolver.openInputStream(uri) ?: throw IOException("Cannot read the backup file")).use { it.readBytes() }
}
