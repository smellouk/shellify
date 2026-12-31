package io.shellify.app.data.local.recovery

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import io.shellify.app.core.crypto.DatabaseKeyState
import io.shellify.app.data.local.AppDatabase
import io.shellify.app.data.local.DatabaseDump
import io.shellify.app.data.local.entity.CategoryEntity
import io.shellify.app.data.local.entity.ClientCertificateEntity
import io.shellify.app.data.local.entity.NotificationEntity
import io.shellify.app.data.local.entity.WebAppEntity
import io.shellify.app.data.local.migration.MIGRATION_10_11
import io.shellify.app.data.local.migration.MIGRATION_11_12
import io.shellify.app.data.local.migration.MIGRATION_7_8
import io.shellify.app.data.local.migration.MIGRATION_8_9
import io.shellify.app.data.local.migration.MIGRATION_9_10
import io.shellify.app.data.mapper.toDomain
import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.recovery.DatabaseHealth
import io.shellify.app.domain.recovery.UnreadableRow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.RandomAccessFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class DatabaseDoctorImplTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val access = PlainDatabaseAccess(context)
    private val doctor = DatabaseDoctorImpl(access)

    @Before
    fun setUp() = runTest {
        access.openRoom().apply {
            categoryDao().insert(CategoryEntity(id = 1, name = "Work"))
            webAppDao().insert(app(1, "Mail", categoryId = 1, rules = "one\ntwo"))
            webAppDao().insert(app(2, "News"))
            webAppDao().insert(app(3, "Chat"))
            notificationDao().insert(NotificationEntity(appId = 2, title = "t", timestamp = 1))
            clientCertificateDao().insert(ClientCertificateEntity(2, "news.example", 443, "work"))
            clientCertificateDao().insert(ClientCertificateEntity(3, "chat.example", 443, "work"))
        }
        access.closeRoom()
    }

    @Test
    fun `an intact database is healthy`() = runTest {
        assertEquals(DatabaseHealth.Healthy, doctor.check())
    }

    @Test
    fun `no file is not a problem`() = runTest {
        context.deleteDatabase(NAME)
        assertEquals(DatabaseHealth.Missing, doctor.check())
        assertTrue(doctor.salvage().isEmpty)
    }

    @Test
    fun `a file without its key is reported and nothing can be saved`() = runTest {
        access.key = DatabaseKeyState.NONE
        assertEquals(DatabaseHealth.KeyLost, doctor.check())
        access.key = DatabaseKeyState.LOST
        assertEquals(DatabaseHealth.KeyLost, doctor.check())
        assertTrue(doctor.salvage().isEmpty)
    }

    @Test
    fun `a damaged header is reported and the file is kept`() = runTest {
        overwrite(at = 0, count = 100)
        assertTrue(doctor.check() is DatabaseHealth.Damaged)
        assertTrue(doctor.salvage().isEmpty)
        assertTrue(access.file.exists())
    }

    @Test
    fun `a newer database is reported and can still be saved`() = runTest {
        val supported = access.openInMemory().openHelper.readableDatabase.version
        change("PRAGMA user_version = 99")
        assertEquals(DatabaseHealth.NewerVersion(99, supported), doctor.check())
        assertEquals(3, doctor.salvage().appCount)
    }

    @Test
    fun `a failed update is reported and can still be saved`() = runTest {
        change("PRAGMA user_version = 1")
        assertTrue(doctor.check() is DatabaseHealth.UpdateFailed)
        assertEquals(3, doctor.salvage().appCount)
    }

    @Test
    fun `an unreadable setting names the app and is repaired in place`() = runTest {
        change("UPDATE web_apps SET translateTarget = x'00' WHERE id = 2")
        assertEquals(DatabaseHealth.UnreadableRows(listOf(UnreadableRow(true, 2, "News", true))), doctor.check())

        assertEquals(1, doctor.repairRows())

        assertEquals(DatabaseHealth.Healthy, doctor.check())
        val room = access.openRoom()
        assertEquals("en", room.webAppDao().getById(2)?.translateTarget)
        assertEquals("space2", room.webAppDao().getById(2)?.isolationId)
        assertEquals(1L, room.webAppDao().getById(1)?.categoryId)
        assertEquals(1, room.notificationDao().getByApp(2).first().size)
        assertEquals("work", room.clientCertificateDao().find(2, "news.example", 443)?.alias)
    }

    @Test
    fun `a database from before the client certificates is saved and updated`() = runTest {
        change("DROP TABLE client_certificates")
        dropColumnsAfterVersion7()
        change("PRAGMA user_version = 7")
        assertEquals(3, doctor.salvage().appCount)
        assertEquals(DatabaseHealth.Healthy, doctor.check())
        assertEquals(3, doctor.salvage().appCount)
    }

    @Test
    fun `the choice of a client certificate is not saved`() = runTest {
        assertFalse("client_certificates" in doctor.salvage().sql)
    }

    @Test
    fun `an app keeps its proxy in a saved copy`() = runTest {
        val proxy = CustomProxy(ProxyType.HTTP, "proxy.example", 8080, "alice", "s3cret")
        setProxy()
        restored(doctor.salvage().sql).use { assertEquals(proxy, it.webAppDao().getById(2)?.toDomain()?.customProxy) }
    }

    @Test
    fun `an app whose proxy cannot be read is repaired with an unusable one`() = runTest {
        listOf("custom_proxy_type", "custom_proxy_host").forEach { column ->
            setProxy()
            change("UPDATE web_apps SET $column = x'00' WHERE id = 2")
            assertEquals(1, doctor.repairRows())
            assertEquals(column, false, access.openRoom().webAppDao().getById(2)?.toDomain()?.customProxy?.isValid)
            access.closeRoom()
        }
    }

    private fun setProxy() = change(
        "UPDATE web_apps SET custom_proxy_type = 'HTTP', custom_proxy_host = 'proxy.example', custom_proxy_port = 8080, " +
            "custom_proxy_username = 'alice', custom_proxy_password = 's3cret' WHERE id = 2",
    )

    @Test
    fun `an unreadable icon source is dropped`() = runTest {
        change("UPDATE web_apps SET icon_source = x'00' WHERE id = 1")
        doctor.repairRows()
        assertEquals(DatabaseHealth.Healthy, doctor.check())
    }

    @Test
    fun `a row without an address is lost and the others are saved`() = runTest {
        change("UPDATE web_apps SET url = x'00' WHERE id = 3")
        val lost = listOf(UnreadableRow(true, 3, "Chat", false))
        assertEquals(DatabaseHealth.UnreadableRows(lost), doctor.check())
        val salvaged = doctor.salvage()
        assertEquals(lost, salvaged.lost)
        assertEquals(2, salvaged.appCount)
        assertEquals(1, salvaged.categoryCount)
        assertFalse(salvaged.isIncomplete)
        doctor.repairRows()
        assertEquals(DatabaseHealth.Healthy, doctor.check())
        val certificates = access.openRoom().clientCertificateDao()
        assertEquals(null, certificates.find(3, "chat.example", 443))
        assertEquals("work", certificates.find(2, "news.example", 443)?.alias)
    }

    @Test
    fun `a missing storage id is replaced by a new one`() = runTest {
        change("UPDATE web_apps SET isolationId = '' WHERE id = 3")
        val salvaged = doctor.salvage()
        assertEquals(listOf(3L), salvaged.changed.map { it.id })
        restored(salvaged.sql).use { assertTrue(it.webAppDao().getById(3)!!.isolationId.length > 10) }
    }

    @Test
    fun `an app loses a category that cannot be saved`() = runTest {
        change("UPDATE categories SET name = x'00'")
        restored(doctor.salvage().sql).use { assertEquals(null, it.webAppDao().getById(1)?.categoryId) }
    }

    @Test
    fun `saved rows restore with their line breaks`() = runTest {
        restored(doctor.salvage().sql).use { db ->
            assertEquals("one\ntwo", db.webAppDao().getById(1)?.adBlockCustomRules)
            assertEquals(1L, db.webAppDao().getById(1)?.categoryId)
        }
    }

    @Test
    fun `rows outside a damaged page are saved`() = runTest {
        access.openRoom().apply {
            (10L..400L).forEach { webAppDao().insert(app(it, "App $it", rules = "x".repeat(300))) }
        }
        access.closeRoom()
        val leaf = pageOf("App 200")
        overwrite(at = leaf, count = PAGE)
        assertTrue(doctor.check() is DatabaseHealth.Damaged)
        val salvaged = doctor.salvage()
        assertTrue(salvaged.isIncomplete)
        assertTrue("saved ${salvaged.appCount}", salvaged.appCount in 370..393)
    }

    private fun pageOf(text: String): Int {
        val content = access.file.readBytes().toString(Charsets.ISO_8859_1)
        return content.indexOf(text) / PAGE * PAGE
    }

    private suspend fun restored(sql: String): TestDatabase {
        val db = access.openInMemory()
        DatabaseDump.restore(db.openHelper.writableDatabase, sql)
        return TestDatabase(db)
    }

    private class TestDatabase(private val db: AppDatabase) {
        fun webAppDao() = db.webAppDao()
        suspend fun use(block: suspend (TestDatabase) -> Unit) = try {
            block(this)
        } finally {
            db.close()
        }
    }

    private fun change(sql: String) =
        SQLiteDatabase.openDatabase(access.file.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.execSQL(sql) }

    // The SQLite of this test cannot drop a column, so the table is built again without it.
    private fun dropColumnsAfterVersion7() = SQLiteDatabase.openDatabase(access.file.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
        val definitions = db.rawQuery("SELECT sql FROM sqlite_master WHERE tbl_name = 'web_apps' ORDER BY type DESC", null).use {
            generateSequence { if (it.moveToNext()) it.getString(0) else null }.toList()
        }
        val newer = Regex(
            "allow_http|custom_proxy_\\w+|background_audio_enabled|picture_in_picture_enabled|text_size_percent|page_theme",
        )
        val columns = db.rawQuery("SELECT * FROM web_apps LIMIT 0", null).use { it.columnNames.toList() }
        val kept = columns.filterNot { it.matches(newer) }.joinToString()
        db.execSQL("CREATE TABLE saved AS SELECT $kept FROM web_apps")
        db.execSQL("DROP TABLE web_apps")
        val older = definitions.map { it.replace(Regex("`($newer)` \\w+( NOT NULL)?, "), "") }
        assertFalse(older.any { newer.containsMatchIn(it) })
        older.forEach(db::execSQL)
        db.execSQL("INSERT INTO web_apps ($kept) SELECT $kept FROM saved")
        db.execSQL("DROP TABLE saved")
    }

    private fun overwrite(at: Int, count: Int) = RandomAccessFile(access.file, "rw").use {
        it.seek(at.toLong())
        it.write(ByteArray(count) { 0x5A })
    }

    private fun app(id: Long, name: String, categoryId: Long? = null, rules: String = "") = WebAppEntity(
        id = id, name = name, url = "https://example.com/$id", isolationId = "space$id", categoryId = categoryId,
        adBlockCustomRules = rules,
    )

    private class PlainDatabaseAccess(private val context: Context) : DatabaseAccess {
        var key = DatabaseKeyState.USABLE
        private var room: AppDatabase? = null

        override val file: File get() = context.getDatabasePath(NAME)
        override fun keyState() = key

        override fun openRaw(): SupportSQLiteDatabase {
            val version = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE, { }).use { it.version }
            val callback = object : SupportSQLiteOpenHelper.Callback(version) {
                override fun onCreate(db: SupportSQLiteDatabase) = Unit
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                override fun onCorruption(db: SupportSQLiteDatabase) = Unit
            }
            val configuration = SupportSQLiteOpenHelper.Configuration.builder(context).name(NAME).callback(callback).build()
            return FrameworkSQLiteOpenHelperFactory().create(configuration).writableDatabase
        }

        override fun openRoom(): AppDatabase = room ?: Room.databaseBuilder(context, AppDatabase::class.java, NAME)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .addMigrations(MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12)
            .build().also { room = it }

        override fun closeRoom() {
            room?.close()
            room = null
        }

        override fun openInMemory(): AppDatabase = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
    }

    private companion object {
        const val NAME = "doctor.db"
        const val PAGE = 4096
    }
}
