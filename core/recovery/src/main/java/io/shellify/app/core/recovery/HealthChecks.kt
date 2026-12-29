package io.shellify.app.core.recovery

import android.content.Context
import android.webkit.WebView
import io.shellify.app.core.backup.BackupSettings
import io.shellify.app.core.engine.GeckoInstallCheck
import io.shellify.app.core.isolation.CookieJarManager
import io.shellify.app.core.security.PasswordManager
import io.shellify.app.core.theme.ThemeManager
import io.shellify.app.domain.recovery.DatabaseDoctor
import io.shellify.app.domain.recovery.DatabaseHealth
import kotlinx.coroutines.flow.first

internal interface HealthChecks {
    fun hasFreeSpace(): Boolean
    suspend fun database(): DatabaseHealth
    suspend fun isReadable(file: SettingsFile): Boolean
    fun isGeckoIntact(): Boolean
    fun hasWebView(): Boolean
}

internal class AppHealthChecks(
    private val context: Context,
    private val doctor: DatabaseDoctor,
    private val themeManager: ThemeManager,
    private val passwordManager: PasswordManager,
    private val backupSettings: BackupSettings,
    private val cookieJarManager: CookieJarManager,
) : HealthChecks {

    override fun hasFreeSpace(): Boolean = context.filesDir.usableSpace > MIN_FREE_BYTES

    override suspend fun database(): DatabaseHealth = doctor.check()

    override suspend fun isReadable(file: SettingsFile): Boolean = runCatching {
        when (file) {
            SettingsFile.APPEARANCE -> themeManager.onboardingDone.first()
            SettingsFile.SECURITY -> passwordManager.passwordHash.first()
            SettingsFile.BACKUP -> backupSettings.enabled.first()
            SettingsFile.LOGINS -> cookieJarManager.exportAll()
        }
    }.isSuccess

    override fun isGeckoIntact(): Boolean = GeckoInstallCheck.isIntact(context)

    // Asks for the package only: loading the WebView could crash this process too.
    override fun hasWebView(): Boolean = runCatching { WebView.getCurrentWebViewPackage() }.getOrNull() != null

    private companion object {
        const val MIN_FREE_BYTES = 20L * 1024 * 1024
    }
}
