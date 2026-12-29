package io.shellify.app.e2e

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.shellify.app.core.crypto.CryptoManager
import io.shellify.app.data.local.AppDatabase
import io.shellify.app.data.local.EncryptedOpenHelperFactory
import io.shellify.app.data.local.entity.WebAppEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SQLiteNotADatabaseException
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Verifies that the SQLCipher-encrypted Room database is actually encrypted on disk,
 * that data survives close/reopen cycles with the correct passphrase, and that a wrong
 * passphrase throws on the first query.
 *
 * Uses a dedicated test DB name to avoid touching the app's production singleton.
 */
@RunWith(AndroidJUnit4::class)
class EncryptedDatabaseTest {

    private lateinit var context: Context
    private lateinit var crypto: CryptoManager
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        System.loadLibrary("sqlcipher")
        context = ApplicationProvider.getApplicationContext()
        crypto = CryptoManager(context)
        context.deleteDatabase(TEST_DB)
        db = buildDb()
    }

    @After
    fun tearDown() {
        if (db.isOpen) db.close()
        context.deleteDatabase(TEST_DB)
    }

    @Test
    fun database_opensSuccessfully_withCryptoManagerPassphrase() = runTest {
        assertEquals(0, db.webAppDao().getAll().first().size)
    }

    @Test
    fun database_writtenData_isRetrievableAfterReopen() = runTest {
        db.webAppDao().insert(entity("Persist Test", "https://persist.test"))
        db.close()
        val db2 = buildDb()
        try {
            val apps = db2.webAppDao().getAll().first()
            assertEquals(1, apps.size)
            assertEquals("Persist Test", apps.first().name)
        } finally {
            db2.close()
        }
    }

    @Test
    fun databaseFile_doesNotContainInsertedStringAsPlaintext() = runTest {
        val canary = "SHELLIFY_SECRET_CANARY_XYZ_987"
        db.webAppDao().insert(entity(canary, "https://secret.test"))
        db.close()
        val raw = context.getDatabasePath(TEST_DB).readBytes().toString(Charsets.ISO_8859_1)
        assertTrue("Database file must exist", context.getDatabasePath(TEST_DB).exists())
        assertFalse("Database file must not contain inserted data as plaintext", raw.contains(canary))
    }

    @Test
    fun wrongPassphrase_throwsOnFirstQuery() = runTest {
        db.webAppDao().insert(entity("App", "https://example.com"))
        db.close()
        val wrongDb = buildDb(SupportOpenHelperFactory(ByteArray(32) { 0x42 }))
        val threw = runCatching { wrongDb.webAppDao().getAll().first() }.isFailure
        wrongDb.close()
        assertTrue("Wrong passphrase must throw on first query", threw)
    }

    @Test
    fun database_supportsMultipleInserts_andFlowEmitsAll() = runTest {
        repeat(5) { i -> db.webAppDao().insert(entity("App $i", "https://app$i.test")) }
        assertEquals(5, db.webAppDao().getAll().first().size)
    }

    @Test
    fun newFile_isEncryptedWithTheStoredPassphrase() = runTest {
        db.webAppDao().insert(entity("App", "https://example.com"))
        db.close()
        assertTrue("The stored passphrase must open the file", opensWith(crypto.databasePassphrase()))
        assertFalse("Zero bytes must not open the file", opensWith(ByteArray(KEY_SIZE)))
    }

    @Test
    fun fileOfOlderVersion_keepsItsData_andGetsTheStoredPassphrase() = runTest {
        createFileOfOlderVersion("Old App")
        assertTrue("The old file must open with zero bytes", opensWith(ByteArray(KEY_SIZE)))

        // The second round opens the file that was already upgraded.
        repeat(2) {
            db = buildDb()
            assertEquals(listOf("Old App"), db.webAppDao().getAll().first().map { it.name })
            db.close()
            assertFalse("Zero bytes must not open the file any more", opensWith(ByteArray(KEY_SIZE)))
            assertTrue("The stored passphrase must open the file", opensWith(crypto.databasePassphrase()))
        }
        assertFalse("The copy must be gone", copy().exists())
    }

    @Test
    fun fileOfOlderVersion_withWritesOnlyInTheLog_keepsThem() = runTest {
        createFileOfOlderVersion("Old App", isKilled = true)
        db = buildDb()
        assertEquals(listOf("Old App"), db.webAppDao().getAll().first().map { it.name })
    }

    @Test
    fun leftoverOfAnInterruptedUpgrade_isIgnored() = runTest {
        createFileOfOlderVersion("Old App")
        copy().writeText("half a copy")
        db = buildDb()
        assertEquals(listOf("Old App"), db.webAppDao().getAll().first().map { it.name })
        assertFalse("The copy must be gone", copy().exists())
    }

    @Test
    fun failedUpgrade_keepsTheOldKeyAndTheData_untilTheNextStart() = runTest {
        createFileOfOlderVersion("Old App")
        // A folder with content in place of the copy cannot be overwritten.
        File(copy(), "blocker").apply { parentFile?.mkdirs() }.writeText("x")
        try {
            db = buildDb()
            assertEquals(listOf("Old App"), db.webAppDao().getAll().first().map { it.name })
            db.close()
            assertTrue("The old key must stay in use", opensWith(ByteArray(KEY_SIZE)))
        } finally {
            copy().deleteRecursively()
        }
        db = buildDb()
        assertEquals(listOf("Old App"), db.webAppDao().getAll().first().map { it.name })
        db.close()
        assertTrue("The next start must upgrade the file", opensWith(crypto.databasePassphrase()))
    }

    /** With [isKilled] the file is left as if the process died: the writes are only in the write-ahead log. */
    private suspend fun createFileOfOlderVersion(name: String, isKilled: Boolean = false) {
        db.close()
        context.deleteDatabase(TEST_DB)
        val old = buildDb(SupportOpenHelperFactory(ByteArray(KEY_SIZE)))
        old.webAppDao().insert(entity(name, "https://old.test"))
        if (!isKilled) {
            old.close()
            return
        }
        val file = context.getDatabasePath(TEST_DB)
        val files = listOf(file, File(file.path + "-wal")).associateWith { it.readBytes() }
        assertTrue("The log must have writes", files.values.last().isNotEmpty())
        old.close()
        context.deleteDatabase(TEST_DB)
        files.forEach { (target, content) -> target.writeBytes(content) }
    }

    private fun copy() = File(context.noBackupFilesDir, "$TEST_DB-rekey")

    private fun opensWith(key: ByteArray): Boolean =
        try {
            SQLiteDatabase.openDatabase(
                context.getDatabasePath(TEST_DB).path, key, null, SQLiteDatabase.OPEN_READWRITE, null, null,
            ).close()
            true
        } catch (_: SQLiteNotADatabaseException) {
            false
        }

    private fun buildDb(factory: SupportSQLiteOpenHelper.Factory = EncryptedOpenHelperFactory(context, crypto)) =
        Room.databaseBuilder(context, AppDatabase::class.java, TEST_DB)
            .openHelperFactory(factory)
            .allowMainThreadQueries()
            .build()

    private fun entity(name: String, url: String) =
        WebAppEntity(name = name, url = url, isolationId = "test-iso")

    companion object {
        private const val TEST_DB = "test_shellify_encrypted.db"
        private const val KEY_SIZE = 32
    }
}
