package io.shellify.app.core.backup

import io.shellify.app.domain.model.UserAgentMode

// Older backups hold CHROME_MOBILE also when nobody chose it, because it was the default. A choice therefore has a name
// of its own, like in the database.
private const val CHROME_MOBILE_CHOSEN = "CHROME_MOBILE_CHOSEN"

internal fun UserAgentMode.toBackup(): String = if (this == UserAgentMode.CHROME_MOBILE) CHROME_MOBILE_CHOSEN else name

/** Null if the backup holds no choice. */
internal fun userAgentFromBackup(value: String): UserAgentMode? = when (value) {
    CHROME_MOBILE_CHOSEN -> UserAgentMode.CHROME_MOBILE
    UserAgentMode.CHROME_MOBILE.name -> null
    else -> UserAgentMode.entries.find { it.name == value }
}
