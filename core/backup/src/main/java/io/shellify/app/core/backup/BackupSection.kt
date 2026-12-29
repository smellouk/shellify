package io.shellify.app.core.backup

/** The parts of a backup that can fail on their own. */
enum class BackupSection { APPEARANCE, SECURITY, BACKUP_SETTINGS, LOGINS }
