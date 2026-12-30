package io.shellify.app.presentation.recovery

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.shellify.app.core.backup.BackupSection
import io.shellify.app.core.recovery.Cause
import io.shellify.app.core.recovery.Diagnosis
import io.shellify.app.core.recovery.Fix
import io.shellify.app.core.recovery.RecoveryCenter
import io.shellify.app.core.recovery.RepairResult
import io.shellify.app.core.recovery.RepairResult.Reason
import io.shellify.app.core.recovery.RepairStep
import io.shellify.app.core.recovery.Unlock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class RecoveryViewModel(private val center: RecoveryCenter) : ViewModel() {

    private val _uiState = MutableStateFlow(RecoveryUiState())
    val uiState = _uiState.asStateFlow()

    private val _commands = MutableSharedFlow<RecoveryCommand>(extraBufferCapacity = 1)
    val commands = _commands.asSharedFlow()

    private var afterUnlock: () -> Unit = {}
    private var wrongPasswords = 0
    private var backupPassword: String? = null
    private var backupFile: Uri? = null

    init {
        viewModelScope.launch {
            // A failure in any step must leave a screen with a way out, not crash the last resort.
            runCatching { center.prepare() }
            check()
        }
    }

    fun onScreenShown() = center.onScreenShown()

    private suspend fun check() {
        _uiState.update { it.copy(step = RecoveryStep.CHECKING) }
        val diagnosis = runCatching { center.diagnose() }.getOrElse { Diagnosis(listOf(Cause.UNKNOWN)) }
        val unlock = runCatching { center.unlockNeeded() }.getOrDefault(Unlock.IMPOSSIBLE)
        _uiState.update {
            it.copy(
                step = RecoveryStep.RESULT,
                diagnosis = diagnosis,
                unlock = unlock,
                isUnlocked = it.isUnlocked || unlock == Unlock.NOTHING,
                isClearingWebsites = false,
            )
        }
    }

    // region The ways out

    fun fix() {
        val fix = _uiState.value.fix ?: return
        when {
            !fix.needsUnlock -> run(fix)
            fix == Fix.REPAIR_APPS -> unlocked { show(RecoveryDialog.REMOVE_APPS) }
            else -> unlocked { run(fix) }
        }
    }

    fun confirmRemoveApps() = run(Fix.REPAIR_APPS)

    private fun run(fix: Fix) = busy {
        val remaining = runCatching { center.fix(fix) }.getOrNull()
        val hasLostPassword = _uiState.value.hasLostPassword || (remaining != null && fix == Fix.RESET_SECURITY)
        _uiState.update { it.copy(triedFixes = it.triedFixes + fix, hasLostPassword = hasLostPassword) }
        if (remaining?.isEmpty() == true) {
            center.allowStart()
            _uiState.update { it.copy(step = RecoveryStep.DONE, isFixed = true) }
        } else {
            check()
        }
    }

    fun review() = unlocked {
        busy {
            val preview = runCatching { center.preview() }.getOrNull()
            val hasSavedPassword = runCatching { center.hasSavedPassword() }.getOrDefault(false)
            backupPassword = null
            _uiState.update {
                it.copy(
                    step = RecoveryStep.REVIEW,
                    preview = preview,
                    isClearingWebsites = it.isWebsiteDataSuspect,
                    isUsingSavedPassword = hasSavedPassword,
                )
            }
        }
    }

    fun setClearingWebsites(isClearing: Boolean) = _uiState.update { it.copy(isClearingWebsites = isClearing) }

    /** Asks for a password only when the settings have none. */
    fun choosePlace() {
        if (_uiState.value.isUsingSavedPassword) _commands.tryEmit(RecoveryCommand.ChooseBackupTarget) else chooseBackupPassword()
    }

    fun chooseBackupPassword() = show(RecoveryDialog.BACKUP_PASSWORD)

    fun setBackupPassword(password: String) {
        backupPassword = password
        _uiState.update { it.copy(dialog = null, isUsingSavedPassword = false) }
        _commands.tryEmit(RecoveryCommand.ChooseBackupTarget)
    }

    /** @param target null when the user did not choose a place */
    fun repair(target: Uri?) {
        val state = _uiState.value
        val password = backupPassword
        // Without any password when Android ended this process while the user was choosing. Nothing has changed then.
        if (target == null || (password == null && !state.isUsingSavedPassword)) return
        work(RepairStep.entries) { center.repair(password, target, state.isClearingWebsites, it) }
    }

    fun askToRestoreFile() =
        if (_uiState.value.canSave) unlocked { show(RecoveryDialog.RESTORE_FILE) } else show(RecoveryDialog.RESTORE_FILE)

    fun confirmRestoreFile() {
        closeDialog()
        _commands.tryEmit(RecoveryCommand.ChooseBackupFile)
    }

    fun setBackupFile(source: Uri?) {
        backupFile = source ?: return
        // Whoever could not open the app lock has to know the password.
        if (!_uiState.value.isUnlocked) return show(RecoveryDialog.FILE_PASSWORD)
        busy {
            if (runCatching { center.savedPasswordOpens(source) }.getOrDefault(false)) {
                restoreFile(password = null)
            } else {
                show(RecoveryDialog.FILE_PASSWORD)
            }
        }
    }

    /** @param password null for the one from the settings */
    fun restoreFile(password: String?) {
        val source = backupFile ?: return
        closeDialog()
        work(RepairStep.entries - RepairStep.SAVING) { center.restoreFile(password, source, it) }
    }

    fun askToStartFresh() = show(RecoveryDialog.START_FRESH)

    fun startFresh() {
        closeDialog()
        work(listOf(RepairStep.CLEARING, RepairStep.CHECKING_APP)) { center.startFresh(it) }
    }

    fun tryAgain() {
        center.allowStart()
        _commands.tryEmit(RecoveryCommand.RestartApp)
    }

    // endregion

    /** The button of the failure screen. */
    fun leaveFailure() {
        when (_uiState.value.failure) {
            // Nothing was touched.
            Reason.CANNOT_WRITE_BACKUP, Reason.CANNOT_READ_BACKUP -> back()
            // The app still counts as broken, so this opens the recovery screen again, with fresh eyes on the old data.
            else -> _commands.tryEmit(RecoveryCommand.RestartApp)
        }
    }

    fun back() = _uiState.update { it.copy(step = RecoveryStep.RESULT, preview = null, failure = null, isClearingWebsites = false) }

    // region App lock

    private fun unlocked(action: () -> Unit) {
        val state = _uiState.value
        when {
            state.isUnlocked -> action()
            state.unlock == Unlock.IMPOSSIBLE -> return
            else -> {
                afterUnlock = action
                if (state.unlock == Unlock.APP_PASSWORD) {
                    show(RecoveryDialog.UNLOCK)
                } else {
                    _commands.tryEmit(RecoveryCommand.AskForDeviceLock)
                }
            }
        }
    }

    fun unlock(password: String) {
        if (_uiState.value.unlockProblem == UnlockProblem.TOO_MANY_ATTEMPTS) return
        viewModelScope.launch {
            if (runCatching { center.isAppPassword(password) }.getOrDefault(false)) {
                onUnlocked()
            } else {
                onWrongPassword()
            }
        }
    }

    private suspend fun onWrongPassword() {
        wrongPasswords++
        if (wrongPasswords % MAX_ATTEMPTS != 0) {
            return _uiState.update { it.copy(unlockProblem = UnlockProblem.WRONG_PASSWORD) }
        }
        _uiState.update { it.copy(unlockProblem = UnlockProblem.TOO_MANY_ATTEMPTS) }
        delay(WAIT_MS)
        _uiState.update { it.copy(unlockProblem = null) }
    }

    fun onDeviceUnlocked() = onUnlocked()

    private fun onUnlocked() {
        _uiState.update { it.copy(isUnlocked = true, dialog = null, unlockProblem = null) }
        afterUnlock()
        afterUnlock = {}
    }

    // endregion

    private fun show(dialog: RecoveryDialog) = _uiState.update { it.copy(dialog = dialog) }

    fun closeDialog() = _uiState.update { it.copy(dialog = null) }

    private fun busy(task: suspend () -> Unit) {
        if (_uiState.value.isBusy) return
        _uiState.update { it.copy(isBusy = true, dialog = null) }
        viewModelScope.launch {
            task()
            _uiState.update { it.copy(isBusy = false) }
        }
    }

    private fun work(steps: List<RepairStep>, task: suspend (onStep: (RepairStep) -> Unit) -> RepairResult) {
        if (_uiState.value.step == RecoveryStep.WORKING) return
        _uiState.update { it.copy(step = RecoveryStep.WORKING, steps = steps, currentStep = steps.first()) }
        viewModelScope.launch {
            val result = task { step -> _uiState.update { it.copy(currentStep = step) } }
            backupPassword = null
            if (result is RepairResult.Done) center.allowStart()
            _uiState.update {
                when (result) {
                    is RepairResult.Done -> it.copy(
                        step = RecoveryStep.DONE,
                        restoredApps = result.appCount,
                        hasLostPassword = it.hasLostPassword || BackupSection.SECURITY in it.preview?.missing.orEmpty(),
                    )
                    is RepairResult.Failed -> it.copy(step = RecoveryStep.FAILED, failure = result.reason)
                }
            }
        }
    }

    class Factory(private val center: RecoveryCenter) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = RecoveryViewModel(center) as T
    }

    private companion object {
        const val MAX_ATTEMPTS = 5
        const val WAIT_MS = 30_000L
    }
}
