package io.shellify.app.core.recovery

import android.content.Context
import androidx.datastore.core.CorruptionException
import io.mockk.mockk
import io.shellify.app.core.backup.BackupSettings
import io.shellify.app.core.security.PasswordManager
import io.shellify.app.core.theme.ThemeManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppHealthChecksTest {

    private val context: Context = RuntimeEnvironment.getApplication()

    // One test only: the settings files stay open for the rest of the process.
    @Test
    fun `a damaged settings file is found and works again once it is deleted`() = runBlocking {
        val backupSettings = BackupSettings(context, mockk())
        val checks = AppHealthChecks(
            context, mockk(), ThemeManager(context), PasswordManager(context), backupSettings, mockk(),
        )
        val damaged = listOf(SettingsFile.APPEARANCE, SettingsFile.BACKUP).map { context.dataDir.resolve(OwnData.settings(it)) }
        damaged.forEach {
            it.parentFile!!.mkdirs()
            it.writeBytes(ByteArray(64) { 0x5A })
        }

        assertFalse(checks.isReadable(SettingsFile.APPEARANCE))
        assertTrue(checks.isReadable(SettingsFile.SECURITY))
        assertFalse(checks.isReadable(SettingsFile.BACKUP))
        // What the backup scheduler tells apart from a passing read error.
        assertTrue(runCatching { backupSettings.activeSchedule.first() }.exceptionOrNull() is CorruptionException)

        damaged.forEach { it.delete() }
        assertTrue(checks.isReadable(SettingsFile.BACKUP))
        assertTrue(checks.isReadable(SettingsFile.APPEARANCE))
    }
}
