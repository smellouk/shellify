package io.shellify.app.data.local

import android.content.Context
import android.system.Os
import android.system.OsConstants
import android.util.Base64
import android.util.Log
import io.shellify.app.core.crypto.CryptoManager
import net.zetetic.database.DatabaseErrorHandler
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SQLiteNotADatabaseException
import java.io.File
import java.io.RandomAccessFile

/**
 * Finds the key that opens a database file, and moves files of older versions to the stored passphrase.
 *
 * Up to 1.4.3 the passphrase was cleared before SQLCipher read it, so those files are encrypted with
 * 32 zero bytes. Their data is re-encrypted in a copy that then replaces the file in one step: whenever
 * the upgrade stops, one complete file is left. If it fails, the old key stays in use until the next start.
 */
internal class DatabaseKey(private val context: Context, private val crypto: CryptoManager) {

    private val prefs by lazy { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }

    /** Slow for a file that is not known yet (key derivation and maybe a copy): not for the main thread. */
    fun forFile(file: File): ByteArray {
        val stored = crypto.databasePassphrase()
        val isNew = !file.exists() || file.length() == 0L
        if (isNew || isKnownToUseStoredKey(file)) return stored
        if (canOpen(file, stored)) {
            rememberStoredKey(file)
            return stored
        }
        val zeros = ByteArray(stored.size)
        // With neither key the file is damaged: opening it reports that.
        if (!canOpen(file, zeros)) return stored
        return try {
            encryptWithStoredKey(file, zeros, stored)
            rememberStoredKey(file)
            stored
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            Log.e(TAG, "The database keeps its old key until the next start", e)
            zeros
        }
    }

    private fun encryptWithStoredKey(file: File, zeros: ByteArray, stored: ByteArray) {
        val copy = File(context.noBackupFilesDir, file.name + COPY_SUFFIX)
        SQLiteDatabase.deleteDatabase(copy)
        try {
            // The copy only has what is in the main file, so the write-ahead log has to be merged first.
            val version = open(file, zeros).use { db ->
                check(db.firstLong("PRAGMA wal_checkpoint(TRUNCATE)") == 0L) { "The database is in use" }
                db.version
            }
            check(File(file.path + WAL_SUFFIX).length() == 0L) { "The write-ahead log is not empty" }
            file.copyTo(copy, overwrite = true)

            open(copy, zeros).use { db ->
                db.firstString("PRAGMA journal_mode = DELETE")
                db.changePassword(stored)
            }
            open(copy, stored).use { db ->
                check(db.version == version) { "The copy has another version" }
                check(db.firstString("PRAGMA integrity_check") == "ok") { "The copy is damaged" }
            }
            RandomAccessFile(copy, "rw").use { it.fd.sync() }

            // Leftovers of the old file would be applied to the new one.
            File(file.path + WAL_SUFFIX).delete()
            File(file.path + SHM_SUFFIX).delete()
            Os.rename(copy.path, file.path)
            syncFolder(checkNotNull(file.parentFile))
        } finally {
            SQLiteDatabase.deleteDatabase(copy)
        }
    }

    private fun canOpen(file: File, key: ByteArray): Boolean =
        try {
            open(file, key).close()
            true
        } catch (_: SQLiteNotADatabaseException) {
            false
        }

    private fun open(file: File, key: ByteArray): SQLiteDatabase {
        // The default handler deletes a damaged file.
        val keepFile = DatabaseErrorHandler { _, e -> throw e }
        // SQLCipher may keep the array, so it gets its own.
        return SQLiteDatabase.openDatabase(file.path, key.copyOf(), null, SQLiteDatabase.OPEN_READWRITE, keepFile, null)
    }

    private fun SQLiteDatabase.firstLong(sql: String): Long =
        rawQuery(sql, emptyArray<String>()).use { check(it.moveToFirst()); it.getLong(0) }

    private fun SQLiteDatabase.firstString(sql: String): String =
        rawQuery(sql, emptyArray<String>()).use { check(it.moveToFirst()); it.getString(0) }

    // Without this a power cut could bring the old file back after it was remembered as upgraded.
    private fun syncFolder(folder: File) {
        val fd = Os.open(folder.path, OsConstants.O_RDONLY, 0)
        try {
            Os.fsync(fd)
        } finally {
            Os.close(fd)
        }
    }

    // The salt at the start of the file is not secret and identifies it, so a replaced file is checked again.
    private fun isKnownToUseStoredKey(file: File): Boolean = prefs.getString(file.name, null) == salt(file)

    private fun rememberStoredKey(file: File) = prefs.edit().putString(file.name, salt(file)).apply()

    private fun salt(file: File): String {
        val salt = ByteArray(SALT_SIZE)
        RandomAccessFile(file, "r").use { it.readFully(salt) }
        return Base64.encodeToString(salt, Base64.NO_WRAP)
    }

    private companion object {
        const val TAG = "DatabaseKey"
        const val PREFS_NAME = "shellify_database"
        const val COPY_SUFFIX = "-rekey"
        const val WAL_SUFFIX = "-wal"
        const val SHM_SUFFIX = "-shm"
        const val SALT_SIZE = 16
    }
}
