package io.shellify.app.core.recovery

import io.shellify.app.domain.recovery.UnreadableRow

/** The settings files of the app, each with one kind of settings in it. */
enum class SettingsFile(val fileName: String) {
    APPEARANCE("pwa_theme"),
    SECURITY("pwa_password"),
    BACKUP("pwa_backup"),
    LOGINS("pwa_cookie_store"),
}

enum class Cause {
    STORAGE_FULL,
    KEY_LOST,
    DATABASE_DAMAGED,
    DATABASE_NEWER,
    DATABASE_UPDATE_FAILED,
    UNREADABLE_APPS,
    APPEARANCE_SETTINGS,
    SECURITY_SETTINGS,
    BACKUP_SETTINGS,
    SAVED_LOGINS,
    GECKO_INCOMPLETE,
    WEBVIEW_MISSING,
    GECKO_CRASH,
    WEBVIEW_CRASH,
    DATABASE_CRASH,
    SETTINGS_CRASH,
    RESTORED_BACKUP,
    UNKNOWN,
    ;

    /** The repair that touches only what is broken, null when there is none. */
    val fix: Fix?
        get() = when (this) {
            GECKO_INCOMPLETE, GECKO_CRASH -> Fix.REMOVE_GECKO
            UNREADABLE_APPS -> Fix.REPAIR_APPS
            APPEARANCE_SETTINGS -> Fix.RESET_APPEARANCE
            SECURITY_SETTINGS -> Fix.RESET_SECURITY
            BACKUP_SETTINGS -> Fix.RESET_BACKUP_SETTINGS
            SAVED_LOGINS -> Fix.RESET_LOGINS
            else -> null
        }

    /** True for what a health check saw itself, false for what only the crash reports hint at. */
    val isConfirmed: Boolean get() = ordinal < GECKO_CRASH.ordinal

    /** True when website data is what the crash may come from. */
    val isWebsiteDataSuspect: Boolean get() = this == GECKO_CRASH || this == WEBVIEW_CRASH
}

/** @property needsUnlock true when the fix changes what the app lock protects */
enum class Fix(val needsUnlock: Boolean, val file: SettingsFile? = null) {
    REMOVE_GECKO(needsUnlock = false),
    REPAIR_APPS(needsUnlock = true),
    RESET_APPEARANCE(needsUnlock = false, SettingsFile.APPEARANCE),
    RESET_SECURITY(needsUnlock = true, SettingsFile.SECURITY),
    RESET_BACKUP_SETTINGS(needsUnlock = false, SettingsFile.BACKUP),
    RESET_LOGINS(needsUnlock = false, SettingsFile.LOGINS),
}

/**
 * @property causes the most likely one first, never empty
 * @property unreadable the apps and categories behind [Cause.UNREADABLE_APPS]. Their names need the app lock.
 * @property hasCrashed false when a damaged settings file was found before it crashed the app
 * @property details for a bug report: no addresses and no names of apps
 */
data class Diagnosis(
    val causes: List<Cause>,
    val unreadable: List<UnreadableRow> = emptyList(),
    val wasRestoredBefore: Boolean = false,
    val details: String = "",
    val hasCrashed: Boolean = true,
) {
    val cause: Cause get() = causes.first()
}
