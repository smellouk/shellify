package io.shellify.app.data.local.migration

import android.database.sqlite.SQLiteConstraintException
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.shellify.app.data.local.AppDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented migration test for MIGRATION_7_8: the `client_certificates` table is added, stored
 * apps survive, and a certificate choice belongs to a stored app and goes with it.
 */
@RunWith(AndroidJUnit4::class)
class Migration7To8Test {

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        SupportOpenHelperFactory(TEST_PASSPHRASE.copyOf()),
    )

    @Before
    fun loadSqlCipherLibrary() {
        System.loadLibrary("sqlcipher")
    }

    @Test
    fun migrate7To8_addsClientCertificates_andKeepsApps() {
        helper.createDatabase(TEST_DB, 7).use { it.insertApp() }

        helper.runMigrationsAndValidate(TEST_DB, 8, true, MIGRATION_7_8).use { db ->
            db.query("SELECT name FROM web_apps WHERE id = 1").use { cursor ->
                assertTrue("web_apps row not found after migration 7→8", cursor.moveToFirst())
                assertEquals("Home", cursor.getString(0))
            }
            assertEquals(0, db.countCertificates())
        }
    }

    @Test
    fun migratedTable_keepsOneChoicePerSite_andDropsThemWithTheApp() {
        helper.createDatabase(TEST_DB, 7).use { it.insertApp() }

        helper.runMigrationsAndValidate(TEST_DB, 8, true, MIGRATION_7_8).use { db ->
            db.execSQL("PRAGMA foreign_keys = ON")
            db.insertCertificate(appId = 1, port = 443, alias = "old")
            db.insertCertificate(appId = 1, port = 443, alias = "new")
            db.insertCertificate(appId = 1, port = 8443, alias = "other")
            assertEquals(2, db.countCertificates())

            assertThrows(SQLiteConstraintException::class.java) {
                db.insertCertificate(appId = 99, port = 443, alias = "nobody")
            }

            db.execSQL("DELETE FROM web_apps WHERE id = 1")
            assertEquals(0, db.countCertificates())
        }
    }

    private fun SupportSQLiteDatabase.insertCertificate(appId: Long, port: Int, alias: String) = execSQL(
        "INSERT OR REPLACE INTO client_certificates (app_id, host, port, alias) VALUES ($appId, 'home.example', $port, '$alias')"
    )

    private fun SupportSQLiteDatabase.countCertificates(): Int =
        query("SELECT COUNT(*) FROM client_certificates").use { it.moveToFirst(); it.getInt(0) }

    private fun SupportSQLiteDatabase.insertApp() = execSQL(
        """INSERT INTO web_apps (
            id, name, url, isolationId,
            adBlockEnabled, adBlockAllowUserToggle, adBlockCustomRules,
            translateEnabled, translateTarget, translateEngine,
            showTranslateButton, autoTranslateOnLoad,
            libreTranslateUrl, libreTranslateApiKey,
            uaMode, createdAt, updatedAt,
            lockType, engineType, wipeOnFailedAttempts,
            isFullscreen, fullscreenShowStatusBar, fullscreenShowNavBar,
            fullscreenShowTopToolbar, has_launcher_shortcut, show_control_center,
            notification_permission, dnd_start_hour, dnd_end_hour,
            background_notifications_enabled, swipe_to_refresh_enabled,
            stealth_mode, cookie_auto_wipe, always_incognito,
            tracker_blocking_enabled, use_tor, preserve_tor_identity
        ) VALUES (
            1, 'Home', 'https://home.example', 'iso-001',
            1, 0, '',
            0, 'en', 'AUTO',
            1, 0,
            'https://libretranslate.com', '',
            'CHROME_MOBILE', 0, 0,
            'NONE', 'SYSTEM_WEBVIEW', 0,
            0, 0, 0,
            0, 0, 1,
            'NOT_ASKED', -1, -1,
            0, 1,
            0, 0, 0,
            0, 0, 0
        )"""
    )

    companion object {
        private const val TEST_DB = "migration-7-8-test.db"

        // Fixed passphrase for instrumented tests only, never used in production.
        private val TEST_PASSPHRASE = "shellify-test-passphrase".toByteArray()
    }
}
