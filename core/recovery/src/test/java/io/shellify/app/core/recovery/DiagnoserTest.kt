package io.shellify.app.core.recovery

import io.shellify.app.domain.recovery.DatabaseHealth
import io.shellify.app.domain.recovery.UnreadableRow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnoserTest {

    private val checks = FakeChecks()
    private var crashes = emptyList<CrashRecord>()
    private var wasRestored = false

    @Test
    fun `every state of the database has its cause`() = runTest {
        val expected = mapOf(
            DatabaseHealth.KeyLost to Cause.KEY_LOST,
            DatabaseHealth.Damaged("x") to Cause.DATABASE_DAMAGED,
            DatabaseHealth.NewerVersion(9, 7) to Cause.DATABASE_NEWER,
            DatabaseHealth.UpdateFailed("x") to Cause.DATABASE_UPDATE_FAILED,
            DatabaseHealth.UnreadableRows(emptyList()) to Cause.UNREADABLE_APPS,
            DatabaseHealth.Healthy to Cause.UNKNOWN,
            DatabaseHealth.Missing to Cause.UNKNOWN,
        )
        expected.forEach { (health, cause) ->
            checks.database = health
            assertEquals(cause, diagnose().cause)
        }
    }

    @Test
    fun `every settings file has its cause and its own fix`() = runTest {
        val expected = mapOf(
            SettingsFile.APPEARANCE to Cause.APPEARANCE_SETTINGS,
            SettingsFile.SECURITY to Cause.SECURITY_SETTINGS,
            SettingsFile.BACKUP to Cause.BACKUP_SETTINGS,
            SettingsFile.LOGINS to Cause.SAVED_LOGINS,
        )
        expected.forEach { (file, cause) ->
            checks.unreadable = setOf(file)
            assertEquals(listOf(cause), diagnose().causes)
            assertEquals(file, cause.fix?.file)
        }
    }

    @Test
    fun `full storage comes first because it breaks the rest`() = runTest {
        checks.isSpaceFree = false
        checks.database = DatabaseHealth.Damaged("x")
        assertEquals(listOf(Cause.STORAGE_FULL, Cause.DATABASE_DAMAGED), diagnose().causes)
    }

    @Test
    fun `an incomplete GeckoView and a missing WebView are noticed`() = runTest {
        checks.isGeckoComplete = false
        checks.isWebViewThere = false
        assertEquals(listOf(Cause.GECKO_INCOMPLETE, Cause.WEBVIEW_MISSING), diagnose().causes)
    }

    @Test
    fun `the latest crash report decides when everything looks healthy`() = runTest {
        val expected = mapOf(
            "libxul.so" to Cause.GECKO_CRASH,
            CrashGuard.GECKO_LOADING to Cause.GECKO_CRASH,
            "java.lang.Error\n    at android.webkit.WebView.<init>(WebView.java:1)" to Cause.WEBVIEW_CRASH,
            "android.database.sqlite.SQLiteException" to Cause.DATABASE_CRASH,
            "androidx.datastore.core.CorruptionException" to Cause.SETTINGS_CRASH,
            "java.lang.IllegalStateException" to Cause.UNKNOWN,
        )
        expected.forEach { (trace, cause) ->
            crashes = listOf(CrashRecord(2, "1", false, trace), CrashRecord(1, "1", false, "org.mozilla.old"))
            assertEquals(cause, diagnose().cause)
        }
    }

    @Test
    fun `what a check found comes before a crash report`() = runTest {
        checks.database = DatabaseHealth.KeyLost
        crashes = listOf(CrashRecord(2, "1", true, "libxul.so"))
        assertEquals(listOf(Cause.KEY_LOST, Cause.GECKO_CRASH), diagnose().causes)
    }

    @Test
    fun `a restore right before is pointed out`() = runTest {
        wasRestored = true
        assertEquals(Cause.RESTORED_BACKUP, diagnose().cause)
        checks.database = DatabaseHealth.Damaged("x")
        assertEquals(Cause.DATABASE_DAMAGED, diagnose().cause)
        assertTrue(diagnose().wasRestoredBefore)
        assertTrue(diagnose().hasCrashed)
    }

    @Test
    fun `the details name no app`() = runTest {
        checks.database = DatabaseHealth.UnreadableRows(listOf(UnreadableRow(true, 4, "Secret Bank", true)))
        val diagnosis = diagnose()
        assertEquals("Secret Bank", diagnosis.unreadable.single().name)
        assertFalse(diagnosis.details.contains("Secret"))
        assertTrue(diagnosis.details.contains("app 4"))
    }

    private suspend fun diagnose() = Diagnoser(checks, { crashes }, { wasRestored }, "Shellify").diagnose()
}

internal class FakeChecks : HealthChecks {
    var isSpaceFree = true
    var database: DatabaseHealth = DatabaseHealth.Healthy
    var unreadable = emptySet<SettingsFile>()
    var isGeckoComplete = true
    var isWebViewThere = true

    override fun hasFreeSpace() = isSpaceFree
    override suspend fun database() = database
    override suspend fun isReadable(file: SettingsFile) = file !in unreadable
    override fun isGeckoIntact() = isGeckoComplete
    override fun hasWebView() = isWebViewThere
}
