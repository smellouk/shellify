package io.shellify.app.core.recovery

import android.net.Uri
import io.shellify.app.core.backup.BackupSection
import io.shellify.app.core.security.PasswordManager
import io.shellify.app.core.theme.ThemeManager
import io.shellify.app.domain.recovery.SalvagedDatabase

enum class RepairStep { SAVING, CHECKING_BACKUP, CLEARING, RESTORING, CHECKING_APP }

/**
 * What a backup made now would contain.
 * @property missing the settings that cannot be read
 */
data class RescuePreview(val database: SalvagedDatabase, val missing: List<BackupSection>) {
    val isEmpty: Boolean get() = database.isEmpty
}

sealed interface RepairResult {
    data class Done(val appCount: Int) : RepairResult

    /** Everything is as it was before. */
    data class Failed(val reason: Reason) : RepairResult

    enum class Reason { CANNOT_WRITE_BACKUP, CANNOT_READ_BACKUP, STILL_BROKEN, UNEXPECTED }
}

/** Everything the recovery screen can do. Runs in the process of that screen, while the app itself is stopped. */
interface RecoveryCenter {

    /** Call once the screen is visible: from then on it is known to work. */
    fun onScreenShown()

    /** Stops the app and undoes a repair that was interrupted. Returns true when there was one. */
    suspend fun prepare(): Boolean

    suspend fun diagnose(): Diagnosis
    suspend fun unlockNeeded(): Unlock
    suspend fun isAppPassword(input: String): Boolean

    /** Returns what is still broken afterwards. */
    suspend fun fix(fix: Fix): List<Cause>

    suspend fun preview(): RescuePreview

    /** True when the backup password from the settings can be used. */
    suspend fun hasSavedPassword(): Boolean

    /** True when the backup password from the settings opens [source]. */
    suspend fun savedPasswordOpens(source: Uri): Boolean

    /**
     * Saves everything to [target], clears the app and restores the file. Clears nothing before the file is known to be good.
     * @param password null for the backup password from the settings
     */
    suspend fun repair(password: String?, target: Uri, isClearingWebsites: Boolean, onStep: (RepairStep) -> Unit): RepairResult

    /**
     * Replaces everything with a backup that exists already.
     * @param password null for the backup password from the settings
     */
    suspend fun restoreFile(password: String?, source: Uri, onStep: (RepairStep) -> Unit): RepairResult

    /** Clears everything. */
    suspend fun startFresh(onStep: (RepairStep) -> Unit): RepairResult

    /** Lets the app start again. One more crash brings the recovery screen back. */
    fun allowStart()
}

interface RecoveryServiceProvider {
    val recoveryCenter: RecoveryCenter
    val themeManager: ThemeManager
    val passwordManager: PasswordManager
}
