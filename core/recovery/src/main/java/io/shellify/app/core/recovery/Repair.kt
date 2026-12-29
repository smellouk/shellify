package io.shellify.app.core.recovery

import io.shellify.app.core.recovery.RepairResult.Reason
import io.shellify.app.domain.recovery.DatabaseDoctor
import kotlinx.coroutines.CancellationException

/** The full repair: save, clear, restore and check, with the old data back in place when a step fails. */
internal class Repair(
    private val swap: DataSwap,
    private val store: ReplaceableStore,
    private val diagnoser: Diagnoser,
    private val doctor: DatabaseDoctor,
    private val openBackup: (ByteArray, String) -> ByteArray,
) {

    suspend fun saveAndRestore(
        password: String,
        target: BackupFile,
        isClearingWebsites: Boolean,
        onStep: (RepairStep) -> Unit,
        createBackup: suspend (sql: String) -> ByteArray,
    ): RepairResult {
        onStep(RepairStep.SAVING)
        val salvaged = doctor.salvage()
        val backup = attempt {
            val encrypted = createBackup(salvaged.sql)
            onStep(RepairStep.CHECKING_BACKUP)
            VerifiedBackup.write(encrypted, target) { openBackup(it, password) }
        } ?: return RepairResult.Failed(Reason.CANNOT_WRITE_BACKUP)
        return replace(backup, isClearingWebsites, minApps = salvaged.appCount, onStep)
    }

    suspend fun restore(password: String, source: BackupFile, onStep: (RepairStep) -> Unit): RepairResult {
        onStep(RepairStep.CHECKING_BACKUP)
        val backup = attempt { VerifiedBackup.read(source) { openBackup(it, password) } }
            ?: return RepairResult.Failed(Reason.CANNOT_READ_BACKUP)
        // Other apps and other logins do not belong together, and a restore in the settings clears the websites too.
        return replace(backup, isClearingWebsites = true, minApps = 0, onStep, typedPassword = password)
    }

    /** Only for a user who confirmed to lose everything. */
    suspend fun startFresh(onStep: (RepairStep) -> Unit): RepairResult =
        replace(backup = null, isClearingWebsites = true, minApps = 0, onStep)

    /**
     * @param backup null to leave the app empty
     * @param typedPassword see [ReplaceableStore.apply]
     */
    private suspend fun replace(
        backup: VerifiedBackup?,
        isClearingWebsites: Boolean,
        minApps: Int,
        onStep: (RepairStep) -> Unit,
        typedPassword: String? = null,
    ): RepairResult {
        val introductions = store.readIntroductions()
        val appCount = attempt {
            onStep(RepairStep.CLEARING)
            doctor.close()
            swap.begin(store.paths(isClearingWebsites))
            store.reset()
            if (backup != null) {
                onStep(RepairStep.RESTORING)
                store.apply(backup.content, typedPassword)
                store.markSeen(introductions)
            }
            onStep(RepairStep.CHECKING_APP)
            doctor.close()
            if (isStillBroken()) NOTHING_WORKS else doctor.salvage().appCount
        }
        return if (appCount == null || appCount < minApps) {
            undo()
            RepairResult.Failed(if (appCount == null) Reason.UNEXPECTED else Reason.STILL_BROKEN)
        } else {
            doctor.close()
            swap.commit()
            RepairResult.Done(appCount)
        }
    }

    // A missing WebView or a broken GeckoView is not in the data that was replaced.
    private suspend fun isStillBroken(): Boolean =
        diagnoser.confirmedCauses().any { it != Cause.GECKO_INCOMPLETE && it != Cause.WEBVIEW_MISSING && it != Cause.STORAGE_FULL }

    // When this fails too, the journal stays and the next start of the recovery screen tries again.
    private suspend fun undo() {
        attempt {
            doctor.close()
            swap.rollBack()
        }
    }

    private suspend fun <T : Any> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val NOTHING_WORKS = -1
    }
}
