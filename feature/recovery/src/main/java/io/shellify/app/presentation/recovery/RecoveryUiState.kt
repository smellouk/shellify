package io.shellify.app.presentation.recovery

import io.shellify.app.core.recovery.Cause
import io.shellify.app.core.recovery.Diagnosis
import io.shellify.app.core.recovery.Fix
import io.shellify.app.core.recovery.RepairResult
import io.shellify.app.core.recovery.RepairStep
import io.shellify.app.core.recovery.RescuePreview
import io.shellify.app.core.recovery.Unlock

enum class RecoveryStep { CHECKING, RESULT, REVIEW, WORKING, DONE, FAILED }

enum class RecoveryDialog { UNLOCK, REMOVE_APPS, BACKUP_PASSWORD, RESTORE_FILE, FILE_PASSWORD, START_FRESH }

/** The button that is offered first. */
enum class Recommendation { FIX, REPAIR, RESTORE, TRY_AGAIN }

enum class UnlockProblem { WRONG_PASSWORD, TOO_MANY_ATTEMPTS }

/**
 * @property isUnlocked true when apps may be named, saved and changed
 * @property isBusy true during a short task on a screen that stays
 * @property triedFixes the fixes that ran already. What they did not solve needs the full repair.
 * @property isUsingSavedPassword true when the new backup gets the backup password from the settings
 * @property isFixed true when a small fix was enough, false after a full repair
 */
data class RecoveryUiState(
    val step: RecoveryStep = RecoveryStep.CHECKING,
    val diagnosis: Diagnosis? = null,
    val unlock: Unlock = Unlock.NOTHING,
    val isUnlocked: Boolean = false,
    val isBusy: Boolean = false,
    val triedFixes: Set<Fix> = emptySet(),
    val dialog: RecoveryDialog? = null,
    val unlockProblem: UnlockProblem? = null,
    val preview: RescuePreview? = null,
    val isClearingWebsites: Boolean = false,
    val isUsingSavedPassword: Boolean = false,
    val steps: List<RepairStep> = emptyList(),
    val currentStep: RepairStep? = null,
    val isFixed: Boolean = false,
    val hasLostPassword: Boolean = false,
    val restoredApps: Int = 0,
    val failure: RepairResult.Reason? = null,
) {
    val canSave: Boolean get() = unlock != Unlock.IMPOSSIBLE

    val fix: Fix?
        get() = diagnosis?.causes.orEmpty().mapNotNull { it.fix }.firstOrNull { it !in triedFixes && (canSave || !it.needsUnlock) }

    val recommendation: Recommendation
        get() = when {
            // What replacing the data cannot change.
            diagnosis?.cause in OUTSIDE_THE_DATA -> Recommendation.TRY_AGAIN
            fix != null -> Recommendation.FIX
            // The apps cannot be saved any more, so only an older backup brings them back.
            diagnosis?.cause == Cause.KEY_LOST -> Recommendation.RESTORE
            canSave -> Recommendation.REPAIR
            else -> Recommendation.TRY_AGAIN
        }

    val isWebsiteDataSuspect: Boolean get() = diagnosis?.causes.orEmpty().any { it.isWebsiteDataSuspect }

    private companion object {
        val OUTSIDE_THE_DATA = setOf(Cause.STORAGE_FULL, Cause.WEBVIEW_MISSING, Cause.DATABASE_NEWER)
    }
}
