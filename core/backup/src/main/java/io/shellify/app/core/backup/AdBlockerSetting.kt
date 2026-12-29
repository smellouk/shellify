package io.shellify.app.core.backup

/** The ad blocker for GeckoView as a backup keeps it: only the choice, never the add-on itself. */
interface AdBlockerSetting {
    val name: String
    suspend fun restore(name: String)
}
