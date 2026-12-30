package io.shellify.app.core.recovery

import android.app.KeyguardManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.webkit.WebView
import io.shellify.app.core.backup.BackupManager
import io.shellify.app.core.backup.BackupSection
import io.shellify.app.core.backup.BackupSettings
import io.shellify.app.core.backup.RestoreMarker
import io.shellify.app.core.crypto.CryptoManager
import io.shellify.app.core.engine.GeckoEngineManager
import io.shellify.app.core.isolation.CookieJarManager
import io.shellify.app.core.recovery.RepairResult.Reason
import io.shellify.app.core.security.PasswordManager
import io.shellify.app.core.security.verifyPassword
import io.shellify.app.core.theme.ThemeManager
import io.shellify.app.domain.recovery.DatabaseDoctor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** The parts of the app that a repair works with. */
class RecoveryTools(
    val doctor: DatabaseDoctor,
    val crypto: CryptoManager,
    val backupManager: BackupManager,
    val backupSettings: BackupSettings,
    val themeManager: ThemeManager,
    val passwordManager: PasswordManager,
    val cookieJarManager: CookieJarManager,
    val geckoEngineManager: GeckoEngineManager,
)

class RecoveryCenterImpl(private val context: Context, private val tools: RecoveryTools) : RecoveryCenter {

    private val files = RecoveryFiles(context)
    private val restoreMarker = RestoreMarker(context)
    private val swap = DataSwap(context.dataDir, files.journal, files.aside)
    private val checks = AppHealthChecks(
        context, tools.doctor, tools.themeManager, tools.passwordManager, tools.backupSettings, tools.cookieJarManager,
    )
    private val diagnoser = Diagnoser(
        checks,
        hasCrashed = { LoopRule.isLoop(files.runState.crashes) || !files.isSettingsDamaged },
        crashes = { files.crashRecords + listOfNotNull(NativeCrashes(context).latest()) },
        wasRestoredBefore = { restoreMarker.state != null },
        environment = environment(),
    )
    private val repair = Repair(
        swap = swap,
        store = AppStore(context, tools),
        diagnoser = diagnoser,
        doctor = tools.doctor,
        openBackup = tools.backupManager::openBackup,
    )

    private val savedPassword = SavedPassword(tools.backupSettings::getPassword, tools.backupManager::openBackup)

    override fun onScreenShown() {
        files.failedOpenings = 0
    }

    override suspend fun prepare(): Boolean = onDisk {
        AppProcesses.stopOthers(context)
        swap.rollBack()
    }

    override suspend fun diagnose(): Diagnosis = onDisk { diagnoser.diagnose() }

    override suspend fun unlockNeeded(): Unlock = onDisk {
        val hash = runCatching { tools.passwordManager.passwordHash.first() }
        LockRule.of(
            isPasswordReadable = hash.isSuccess,
            hasPassword = hash.getOrNull() != null,
            hasLockedApps = tools.doctor.salvage().hasLockedApps,
            isDeviceSecure = context.getSystemService(KeyguardManager::class.java).isDeviceSecure,
        )
    }

    override suspend fun isAppPassword(input: String): Boolean = onDisk {
        tools.passwordManager.passwordHash.first()?.let { verifyPassword(input, it) } == true
    }

    override suspend fun fix(fix: Fix): List<Cause> = onDisk {
        when (fix) {
            Fix.REMOVE_GECKO -> tools.geckoEngineManager.uninstall()
            Fix.REPAIR_APPS -> tools.doctor.repairRows()
            else -> fix.file?.let { reset(it) }
        }
        diagnoser.confirmedCauses()
    }

    private suspend fun reset(file: SettingsFile) {
        context.dataDir.resolve(OwnData.settings(file)).delete()
        // Somebody whose app crashed has seen the introduction before.
        if (file == SettingsFile.APPEARANCE) tools.themeManager.setOnboardingDone()
    }

    override suspend fun preview(): RescuePreview = onDisk {
        val database = tools.doctor.salvage()
        val missing = mutableListOf<BackupSection>()
        tools.backupManager.createRescueBackup(PREVIEW_PASSWORD, database.sql, missing::add)
        RescuePreview(database, missing)
    }

    override suspend fun hasSavedPassword(): Boolean = onDisk { savedPassword.read() != null }

    override suspend fun savedPasswordOpens(source: Uri): Boolean = onDisk {
        savedPassword.opens(DocumentBackupFile(context.contentResolver, source))
    }

    override suspend fun repair(
        password: String?,
        target: Uri,
        isClearingWebsites: Boolean,
        onStep: (RepairStep) -> Unit,
    ): RepairResult = onDisk {
        val file = DocumentBackupFile(context.contentResolver, target)
        val key = password ?: savedPassword.read() ?: return@onDisk RepairResult.Failed(Reason.CANNOT_WRITE_BACKUP)
        repair.saveAndRestore(key, file, isClearingWebsites, onStep) { sql ->
            tools.backupManager.createRescueBackup(key, sql) { }
        }.also(::finish)
    }

    override suspend fun restoreFile(password: String?, source: Uri, onStep: (RepairStep) -> Unit): RepairResult = onDisk {
        val key = password ?: savedPassword.read() ?: return@onDisk RepairResult.Failed(Reason.CANNOT_READ_BACKUP)
        repair.restore(key, DocumentBackupFile(context.contentResolver, source), onStep).also(::finish)
    }

    override suspend fun startFresh(onStep: (RepairStep) -> Unit): RepairResult = onDisk {
        repair.startFresh(onStep).also(::finish)
    }

    private fun finish(result: RepairResult) {
        if (result is RepairResult.Done) restoreMarker.clear()
    }

    override fun allowStart() {
        AppProcesses.stopOthers(context)
        files.runState = RunState(crashes = LoopRule.LIMIT - 1)
        files.isSettingsDamaged = false
    }

    // Turning the screen or leaving it must not stop a repair half way.
    private suspend fun <T> onDisk(block: suspend () -> T): T = withContext(Dispatchers.IO + NonCancellable) { block() }

    private fun environment(): String {
        val info = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        val webView = runCatching { WebView.getCurrentWebViewPackage() }.getOrNull()?.versionName
        return "Shellify ${info?.versionName}, Android ${Build.VERSION.RELEASE}, WebView ${webView ?: "missing"}, " +
            "GeckoView ${GeckoEngineManager.GECKO_VERSION}"
    }

    private companion object {
        // The result is thrown away: only what is missing from it counts.
        const val PREVIEW_PASSWORD = "preview"
    }
}
