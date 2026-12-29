package io.shellify.app

import io.shellify.app.core.backup.AdBlockerSetting
import io.shellify.app.core.engine.AdBlockAddon
import io.shellify.app.core.engine.AdBlockAddonManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Lets backups carry the choice of the ad blocker for GeckoView. */
internal class AdBlockerBackup(private val addons: () -> AdBlockAddonManager) : AdBlockerSetting {

    override val name: String get() = addons().savedChoice?.name ?: BUILT_IN

    // A name from another version of Shellify is not known here. The choice then stays as it is.
    override suspend fun restore(name: String) {
        val addon = AdBlockAddon.entries.firstOrNull { it.name == name }
        if (addon != null || name == BUILT_IN) withContext(Dispatchers.Main) { addons().restore(addon) }
    }

    private companion object {
        const val BUILT_IN = "BUILT_IN"
    }
}
