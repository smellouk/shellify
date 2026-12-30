package io.shellify.app.core.backup

import org.junit.Assert.assertEquals
import org.junit.Test

class BackupSettingsTest {

    private fun active(isEnabled: Boolean = true, hasFolder: Boolean = true, hasPassword: Boolean = true) =
        BackupSettings.activeSchedule(isEnabled, BackupSchedule.WEEKLY, hasFolder, hasPassword)

    @Test
    fun `follows the chosen schedule when everything is set`() = assertEquals(BackupSchedule.WEEKLY, active())

    @Test
    fun `has no schedule while backups are off`() = assertEquals(BackupSchedule.NONE, active(isEnabled = false))

    @Test
    fun `has no schedule without a folder`() = assertEquals(BackupSchedule.NONE, active(hasFolder = false))

    @Test
    fun `has no schedule without a readable password`() = assertEquals(BackupSchedule.NONE, active(hasPassword = false))
}
