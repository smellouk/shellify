package io.shellify.app.data.local

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import io.shellify.app.core.crypto.CryptoManager
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

/**
 * Opens Room's database with the stored passphrase. The key is looked up on first use, because Room
 * creates the helper on the main thread and a file of an older version is re-encrypted first.
 */
class EncryptedOpenHelperFactory(context: Context, crypto: CryptoManager) : SupportSQLiteOpenHelper.Factory {

    private val key = DatabaseKey(context.applicationContext, crypto)

    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper =
        LazyOpenHelper(configuration)

    private inner class LazyOpenHelper(
        private val configuration: SupportSQLiteOpenHelper.Configuration,
    ) : SupportSQLiteOpenHelper {

        private var isWriteAheadLoggingEnabled = false
        private var helper: SupportSQLiteOpenHelper? = null

        override val databaseName: String? get() = configuration.name
        override val writableDatabase: SupportSQLiteDatabase get() = openHelper().writableDatabase
        override val readableDatabase: SupportSQLiteDatabase get() = openHelper().readableDatabase

        @Synchronized
        private fun openHelper(): SupportSQLiteOpenHelper = helper ?: createHelper().also { helper = it }

        private fun createHelper(): SupportSQLiteOpenHelper {
            System.loadLibrary("sqlcipher")
            val file = configuration.context.getDatabasePath(checkNotNull(configuration.name))
            // The factory keeps this array until the database is opened: clearing it here would change the key.
            return SupportOpenHelperFactory(key.forFile(file)).create(configuration)
                .also { it.setWriteAheadLoggingEnabled(isWriteAheadLoggingEnabled) }
        }

        @Synchronized
        override fun setWriteAheadLoggingEnabled(enabled: Boolean) {
            isWriteAheadLoggingEnabled = enabled
            helper?.setWriteAheadLoggingEnabled(enabled)
        }

        @Synchronized
        override fun close() {
            helper?.close()
        }
    }
}
