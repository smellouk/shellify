package io.shellify.app.e2e

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.shellify.app.core.crypto.CryptoManager
import io.shellify.app.data.local.AppDatabase
import io.shellify.app.data.local.DatabaseDump
import io.shellify.app.data.local.entity.CategoryEntity
import io.shellify.app.data.local.entity.WebAppEntity
import io.shellify.app.data.local.recovery.DatabaseDoctorImpl
import io.shellify.app.domain.recovery.DatabaseHealth
import io.shellify.app.domain.recovery.UnreadableRow
import kotlinx.coroutines.test.runTest
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile

/**
 * Breaks a real encrypted database and checks what the recovery makes of it.
 *
 * Works on its own database with its own key: the one of the app is set aside and stays as it is.
 */
@RunWith(AndroidJUnit4::class)
class DatabaseRecoveryTest {

    private val context = SeparateContext(ApplicationProvider.getApplicationContext())
    private val crypto = CryptoManager(context)
    private val doctor = DatabaseDoctorImpl(context, crypto)
    private val file get() = AppDatabase.file(context)
    private var databaseOfTheApp: Any? = null

    @Before
    fun setUp() = runTest {
        databaseOfTheApp = openDatabase.get(null)
        openDatabase.set(null, null)
        context.clear()
        AppDatabase.getInstance(context, crypto).apply {
            categoryDao().insert(CategoryEntity(id = 1, name = "Work"))
            webAppDao().insert(app(1, "Mail", categoryId = 1))
            webAppDao().insert(app(2, "News"))
        }
        AppDatabase.closeInstance()
    }

    @After
    fun tearDown() {
        AppDatabase.closeInstance()
        context.clear()
        openDatabase.set(null, databaseOfTheApp)
    }

    @Test
    fun intactDatabase_isHealthy_andCompletelySaved() = runTest {
        assertEquals(DatabaseHealth.Healthy, doctor.check())
        val saved = doctor.salvage()
        assertEquals(2, saved.appCount)
        assertEquals(1, saved.categoryCount)
        assertTrue(saved.lost.isEmpty() && saved.changed.isEmpty())
    }

    @Test
    fun damagedHeader_isReported_andTheFileIsKept() = runTest {
        val size = file.length()
        overwrite(at = 0, count = 100)
        assertTrue(doctor.check() is DatabaseHealth.Damaged)
        assertTrue(doctor.salvage().isEmpty)
        assertEquals(size, file.length())
    }

    @Test
    fun otherKey_isReported() = runTest {
        createFile(crypto.databasePassphrase())
        assertEquals(1, doctor.salvage().appCount)
        forgetTheKey()
        assertEquals(DatabaseHealth.KeyLost, doctor.check())
        assertTrue(doctor.salvage().isEmpty)
        crypto.databasePassphrase()
        assertTrue(doctor.check() is DatabaseHealth.Damaged)
    }

    @Test
    fun forgottenDatabaseKey_keepsOtherSecretsReadable() {
        val secret = crypto.encryptString("backup password")
        crypto.forgetDatabaseKey()
        assertEquals("backup password", crypto.decryptString(secret))
    }

    @Test
    fun lostKey_thatTheFileDoesNotNeed_losesNothing() = runTest {
        createFile(ByteArray(KEY_SIZE))
        forgetTheKey()
        assertEquals(DatabaseHealth.Healthy, doctor.check())
        assertEquals(1, doctor.salvage().appCount)
        // The check opened the file like the app does, which upgrades it to a stored key.
        createFile(ByteArray(KEY_SIZE))
        context.getSharedPreferences(CRYPTO_PREFS, Context.MODE_PRIVATE).edit().putString("db_passphrase_enc", "AAAA").commit()
        assertTrue(doctor.check() is DatabaseHealth.UpdateFailed)
        assertEquals(1, doctor.salvage().appCount)
    }

    @Test
    fun unreadableRow_isNamed_andRepaired() = runTest {
        change("UPDATE web_apps SET translateTarget = x'00' WHERE id = 2")
        assertEquals(DatabaseHealth.UnreadableRows(listOf(UnreadableRow(true, 2, "News", true))), doctor.check())
        doctor.repairRows()
        assertEquals(DatabaseHealth.Healthy, doctor.check())
        assertEquals("space2", AppDatabase.getInstance(context, crypto).webAppDao().getById(2)?.isolationId)
    }

    @Test
    fun newerDatabase_isReported_andSaved() = runTest {
        change("PRAGMA user_version = 99")
        assertEquals(99, (doctor.check() as DatabaseHealth.NewerVersion).found)
        assertEquals(2, doctor.salvage().appCount)
    }

    @Test
    fun rowsOutsideADamagedPage_areSaved_andCanBeRestored() = runTest {
        AppDatabase.getInstance(context, crypto).apply {
            (10L..400L).forEach { webAppDao().insert(app(it, "App $it", rules = "x".repeat(300))) }
        }
        AppDatabase.closeInstance()
        overwrite(at = file.length() / 2, count = 100)
        assertTrue(doctor.check() is DatabaseHealth.Damaged)
        val saved = doctor.salvage()
        assertTrue("saved ${saved.appCount}", saved.appCount in 300..393)
        doctor.close()

        context.clear()
        val restored = AppDatabase.getInstance(context, crypto)
        DatabaseDump.restore(restored.openHelper.writableDatabase, saved.sql)
        AppDatabase.closeInstance()
        assertEquals(DatabaseHealth.Healthy, doctor.check())
        assertEquals(saved.appCount, doctor.salvage().appCount)
    }

    @Test
    fun damagedFileOfAnOlderVersion_isKept_andSaved() = runTest {
        createFile(ByteArray(KEY_SIZE), appCount = 400)
        val size = file.length()
        overwrite(at = size / 2, count = 100)
        assertTrue(doctor.check() is DatabaseHealth.Damaged)
        assertEquals(size, file.length())
        val saved = doctor.salvage()
        assertTrue("saved ${saved.appCount}", saved.appCount in 300..399)
    }

    private fun change(sql: String) {
        AppDatabase.getInstance(context, crypto).openHelper.writableDatabase.execSQL(sql)
        AppDatabase.closeInstance()
    }

    private fun forgetTheKey() {
        context.getSharedPreferences(CRYPTO_PREFS, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private suspend fun createFile(key: ByteArray, appCount: Long = 1) {
        context.deleteFiles()
        val room = Room.databaseBuilder(context, AppDatabase::class.java, file.name.removePrefix(PREFIX))
            .openHelperFactory(SupportOpenHelperFactory(key))
            .build()
        (1..appCount).forEach { room.webAppDao().insert(app(it, "App $it", rules = "x".repeat(300))) }
        room.close()
    }

    private fun overwrite(at: Long, count: Int) = RandomAccessFile(file, "rw").use {
        it.seek(at)
        it.write(ByteArray(count) { 0x5A })
    }

    private fun app(id: Long, name: String, categoryId: Long? = null, rules: String = "") = WebAppEntity(
        id = id, name = name, url = "https://example.com/$id", isolationId = "space$id", categoryId = categoryId,
        adBlockCustomRules = rules,
    )

    private class SeparateContext(base: Context) : ContextWrapper(base) {
        override fun getApplicationContext(): Context = this
        override fun getDatabasePath(name: String): File = super.getDatabasePath(PREFIX + name)
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            super.getSharedPreferences(PREFIX + name, mode)

        fun deleteFiles() {
            baseContext.deleteDatabase(PREFIX + AppDatabase.file(baseContext).name)
        }

        fun clear() {
            deleteFiles()
            getSharedPreferences(CRYPTO_PREFS, MODE_PRIVATE).edit().clear().commit()
        }
    }

    private companion object {
        const val PREFIX = "recovery_test_"
        const val CRYPTO_PREFS = "shellify_crypto"
        const val KEY_SIZE = 32

        // Other tests in this process go on with the database that the app has open.
        val openDatabase = AppDatabase::class.java.getDeclaredField("instance").apply { isAccessible = true }
    }
}
