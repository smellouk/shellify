package io.shellify.app.core.backup

interface BackupServiceProvider {
    val backupSettings: BackupSettings
    val backupManager: BackupManager

    /** False while the app waits for a repair. */
    val canBackUp: Boolean
}
