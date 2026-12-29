package io.shellify.app.data.local.recovery

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import io.shellify.app.core.crypto.CryptoManager
import io.shellify.app.core.crypto.DatabaseKeyState
import io.shellify.app.data.local.AppDatabase
import net.zetetic.database.DatabaseErrorHandler
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.io.File

/** The ways [DatabaseDoctorImpl] gets at the database, so that tests can run without SQLCipher. */
internal interface DatabaseAccess {
    val file: File
    fun keyState(): DatabaseKeyState

    /** Opens the file as it is: no migration and no check of the tables. */
    fun openRaw(): SupportSQLiteDatabase

    /** Opens the database like the app does. */
    fun openRoom(): AppDatabase
    fun closeRoom()
    fun openInMemory(): AppDatabase
}

internal class EncryptedDatabaseAccess(
    private val context: Context,
    private val crypto: CryptoManager,
) : DatabaseAccess {

    override val file: File get() = AppDatabase.file(context)

    private var keyOfFile: FileKey? = null

    // Files of versions up to 1.4.3 are encrypted with 32 zero bytes, and a crash can come before they are upgraded.
    // For them the stored passphrase says nothing about whether the data can be read.
    override fun keyState(): DatabaseKeyState {
        val stored = crypto.databaseKeyState()
        val isReadable = stored == DatabaseKeyState.USABLE || runCatching { open(FileKey.EMPTY).close() }.isSuccess
        return if (isReadable) DatabaseKeyState.USABLE else stored
    }

    override fun openRaw(): SupportSQLiteDatabase {
        // Asking for the stored passphrase would create one if there is none.
        val usable = FileKey.entries.filter { it == FileKey.EMPTY || crypto.databaseKeyState() == DatabaseKeyState.USABLE }
        var failure: Throwable? = null
        usable.sortedByDescending { it == keyOfFile }.forEach { key ->
            runCatching { open(key) }
                .onSuccess {
                    keyOfFile = key
                    return it
                }
                .onFailure { failure = it }
        }
        throw checkNotNull(failure)
    }

    private fun open(key: FileKey): SupportSQLiteDatabase {
        System.loadLibrary("sqlcipher")
        val bytes = when (key) {
            FileKey.STORED -> crypto.databasePassphrase()
            FileKey.EMPTY -> ByteArray(KEY_SIZE)
        }
        // The default handler deletes a damaged file, and the rows in it that can still be read.
        val keepFile = DatabaseErrorHandler { _, _ -> }
        return SQLiteDatabase.openDatabase(file.path, bytes, null, SQLiteDatabase.OPEN_READWRITE, keepFile, null)
    }

    override fun openRoom(): AppDatabase = AppDatabase.getInstance(context, crypto)

    override fun closeRoom() = AppDatabase.closeInstance()

    override fun openInMemory(): AppDatabase =
        Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()

    private enum class FileKey { STORED, EMPTY }

    private companion object {
        const val KEY_SIZE = 32
    }
}
