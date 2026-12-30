package io.shellify.app.core.recovery

import android.content.ContentResolver
import android.net.Uri
import io.shellify.app.core.backup.BackupContent
import java.io.IOException
import java.io.InputStream

/** Checks a backup, which it can read several times, and throws when it cannot be decrypted. */
internal typealias OpenBackup = (source: () -> InputStream, password: String) -> BackupContent

/**
 * The content of a backup that was read back from the file the user chose. There is no other way to get one, so nothing
 * that asks for it can run before the file is known to be good.
 */
internal class VerifiedBackup private constructor(val content: BackupContent) {

    companion object {

        /** Writes [encrypted] to [target] and reads it again. */
        fun write(encrypted: ByteArray, target: BackupFile, password: String, open: OpenBackup): VerifiedBackup {
            target.write(encrypted)
            val written = target.read().use { it.readBytes() }
            if (!written.contentEquals(encrypted)) throw IOException("The backup file is not complete")
            return VerifiedBackup(open(target::read, password))
        }

        /** Reads a backup that exists already. */
        fun read(source: BackupFile, password: String, open: OpenBackup) = VerifiedBackup(open(source::read, password))
    }
}

internal interface BackupFile {
    fun write(bytes: ByteArray)
    fun read(): InputStream
}

internal class DocumentBackupFile(private val resolver: ContentResolver, private val uri: Uri) : BackupFile {

    // "wt": the user can choose a file that exists and is longer.
    override fun write(bytes: ByteArray) =
        (resolver.openOutputStream(uri, "wt") ?: throw IOException("Cannot write the backup file")).use { it.write(bytes) }

    override fun read(): InputStream = resolver.openInputStream(uri) ?: throw IOException("Cannot read the backup file")
}
