package io.shellify.app.data.local.migration

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.shellify.app.data.local.AppDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Instrumented migration test for MIGRATION_11_12: stored apps keep background audio, and look as before. */
@RunWith(AndroidJUnit4::class)
class Migration11To12Test {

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
    fun migrate11To12_addsDisplayAndVideoSettings_unchangedForStoredApps() {
        helper.createDatabase(TEST_DB, 11).use { it.insertApp() }

        helper.runMigrationsAndValidate(TEST_DB, 12, true, MIGRATION_11_12).use { db ->
            val columns = "name, custom_proxy_type, custom_proxy_host, background_audio_enabled, text_size_percent, page_theme, " +
                "picture_in_picture_enabled"
            db.query("SELECT $columns FROM web_apps WHERE id = 1").use { cursor ->
                assertTrue("web_apps row not found after migration 11→12", cursor.moveToFirst())
                assertEquals("Home", cursor.getString(0))
                assertEquals("HTTP", cursor.getString(1))
                assertEquals("proxy.example", cursor.getString(2))
                assertEquals(1, cursor.getInt(3))
                assertEquals(100, cursor.getInt(4))
                assertEquals("AUTO", cursor.getString(5))
                assertEquals(0, cursor.getInt(6))
            }
        }
    }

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
            tracker_blocking_enabled, allow_http, use_tor, preserve_tor_identity,
            custom_proxy_type, custom_proxy_host, custom_proxy_port,
            background_audio_enabled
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
            0, 0, 0, 0,
            'HTTP', 'proxy.example', 8080,
            1
        )"""
    )

    companion object {
        private const val TEST_DB = "migration-11-12-test.db"

        // Fixed passphrase for instrumented tests only, never used in production.
        private val TEST_PASSPHRASE = "shellify-test-passphrase".toByteArray()
    }
}
