package io.shellify.app.core.recovery

import android.content.Context
import io.shellify.app.core.backup.BackupContent
import io.shellify.app.core.crypto.DatabaseKeyState
import kotlinx.coroutines.flow.first

/** The data of the app that has to follow when its files are replaced. */
internal interface ReplaceableStore {

    /** The paths to take away, relative to the data folder. */
    fun paths(isClearingWebsites: Boolean): List<String>

    /** Forgets what is still in memory. Called once the files are gone. */
    suspend fun reset()

    /** @param typedPassword the password of a file the user chose, null for a backup that the repair made itself */
    suspend fun apply(content: BackupContent, typedPassword: String?)
    suspend fun readIntroductions(): Introductions
    suspend fun markSeen(introductions: Introductions)
}

/** What the user has seen or agreed to. A backup does not contain it, since it may be for another device. */
internal data class Introductions(val isOnboardingDone: Boolean, val consentVersion: Int, val whatsNewVersion: Int)

internal class AppStore(private val context: Context, private val tools: RecoveryTools) : ReplaceableStore {

    override fun paths(isClearingWebsites: Boolean): List<String> =
        OwnData.paths() + if (isClearingWebsites) OwnData.websiteData(context.dataDir) else emptyList()

    override suspend fun reset() {
        tools.themeManager.clearAll()
        tools.passwordManager.clearAll()
        tools.backupSettings.clearAll()
        tools.cookieJarManager.importAll(emptyMap())
        // Kept while it works, so that the old database can come back when the repair fails.
        if (tools.crypto.databaseKeyState() == DatabaseKeyState.LOST) tools.crypto.forgetDatabaseKey()
    }

    override suspend fun apply(content: BackupContent, typedPassword: String?) =
        tools.backupManager.applyRescueBackup(content, typedPassword)

    // Unreadable values count as not seen, except for the introduction to the app: whoever repairs it knows it.
    override suspend fun readIntroductions() = Introductions(
        isOnboardingDone = runCatching { tools.themeManager.onboardingDone.first() }.getOrDefault(true),
        consentVersion = runCatching { tools.themeManager.consentVersion.first() }.getOrDefault(0),
        whatsNewVersion = runCatching { tools.themeManager.whatsNewVersion.first() }.getOrDefault(0),
    )

    override suspend fun markSeen(introductions: Introductions) {
        if (introductions.isOnboardingDone) tools.themeManager.setOnboardingDone()
        if (introductions.consentVersion > 0) tools.themeManager.setConsentVersion(introductions.consentVersion)
        if (introductions.whatsNewVersion > 0) tools.themeManager.setWhatsNewVersion(introductions.whatsNewVersion)
    }
}
