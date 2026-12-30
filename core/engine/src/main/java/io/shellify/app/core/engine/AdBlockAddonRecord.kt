package io.shellify.app.core.engine

import android.content.Context
import androidx.core.content.edit
import java.io.File

/** Remembers the add-ons and the choice, so that Gecko need not be started to know about them. */
internal interface AdBlockAddonRecord {
    /** The ad blocker in use, or null for the built-in one. */
    var choice: AdBlockAddon?

    /** The versions of the add-ons in Gecko's profile. */
    var installed: Map<AdBlockAddon, String>

    /** Set from the start of an installation to its end: Gecko may or may not have this one. */
    var unfinished: AdBlockAddon?

    /** Named by a restored backup, but not installed here. */
    var missing: AdBlockAddon?

    /** The add-ons whose files are in Gecko's profile. Only right while no installation or update runs. */
    fun inProfile(): Set<AdBlockAddon>
}

internal class AdBlockAddonPreferences(private val context: Context) : AdBlockAddonRecord {
    private val prefs = context.getSharedPreferences("ad_block_addons", Context.MODE_PRIVATE)

    override var choice: AdBlockAddon?
        get() = addon(KEY_CHOICE)
        set(value) = put(KEY_CHOICE, value?.name)

    override var installed: Map<AdBlockAddon, String>
        get() = AdBlockAddon.entries.mapNotNull { addon -> prefs.getString(addon.versionKey, null)?.let { addon to it } }.toMap()
        set(value) = prefs.edit { AdBlockAddon.entries.forEach { putString(it.versionKey, value[it]) } }

    // Written at once: it matters exactly when the process dies.
    override var unfinished: AdBlockAddon?
        get() = addon(KEY_UNFINISHED)
        set(value) = prefs.edit(commit = true) { putString(KEY_UNFINISHED, value?.name) }

    override var missing: AdBlockAddon?
        get() = addon(KEY_MISSING)
        set(value) = put(KEY_MISSING, value?.name)

    override fun inProfile(): Set<AdBlockAddon> {
        val profiles = File(context.filesDir, GeckoEngineManager.GECKO_PROFILE_DIR).listFiles().orEmpty()
        return AdBlockAddon.entries.filterTo(mutableSetOf()) { addon ->
            profiles.any { File(it, "extensions/${addon.id}.xpi").exists() }
        }
    }

    private val AdBlockAddon.versionKey get() = "version_$name"

    private fun addon(key: String): AdBlockAddon? =
        prefs.getString(key, null)?.let { name -> AdBlockAddon.entries.firstOrNull { it.name == name } }

    // Written at once: a restore can end the process right after it.
    private fun put(key: String, value: String?) = prefs.edit(commit = true) { putString(key, value) }

    private companion object {
        const val KEY_CHOICE = "choice"
        const val KEY_UNFINISHED = "unfinished"
        const val KEY_MISSING = "missing"
    }
}
