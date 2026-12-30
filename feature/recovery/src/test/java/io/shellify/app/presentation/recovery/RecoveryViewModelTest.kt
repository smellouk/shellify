package io.shellify.app.presentation.recovery

import android.net.Uri
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.verify
import io.shellify.app.core.backup.BackupSection
import io.shellify.app.core.recovery.Cause
import io.shellify.app.core.recovery.Diagnosis
import io.shellify.app.core.recovery.Fix
import io.shellify.app.core.recovery.RecoveryCenter
import io.shellify.app.core.recovery.RepairResult
import io.shellify.app.core.recovery.RepairResult.Reason
import io.shellify.app.core.recovery.RescuePreview
import io.shellify.app.core.recovery.Unlock
import io.shellify.app.domain.recovery.SalvagedDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class RecoveryViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val center = mockk<RecoveryCenter>(relaxed = true)
    private val file = mockk<Uri>()
    private val commands = mutableListOf<RecoveryCommand>()

    private val preview = RescuePreview(SalvagedDatabase(sql = "", appCount = 2, categoryCount = 1), emptyList())

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        found(Cause.DATABASE_DAMAGED)
        locked(Unlock.NOTHING)
        coEvery { center.preview() } returns preview
        coEvery { center.repair(any(), any(), any(), any()) } returns RepairResult.Done(2)
        coEvery { center.hasSavedPassword() } returns false
        coEvery { center.savedPasswordOpens(any()) } returns false
        coEvery { center.isAppPassword(any()) } answers { firstArg<String>() == "right" }
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun found(vararg causes: Cause) = coEvery { center.diagnose() } returns Diagnosis(causes.toList())

    private fun locked(unlock: Unlock) = coEvery { center.unlockNeeded() } returns unlock

    private fun test(block: suspend TestScope.(RecoveryViewModel) -> Unit) = runTest(dispatcher) {
        val viewModel = RecoveryViewModel(center)
        backgroundScope.launch { viewModel.commands.collect(commands::add) }
        block(viewModel)
    }

    @Test
    fun `it shows what is wrong`() = test {
        assertEquals(RecoveryStep.RESULT, it.uiState.value.step)
        assertEquals(Recommendation.REPAIR, it.uiState.value.recommendation)
    }

    @Test
    fun `a check that fails still leaves a way out`() {
        coEvery { center.prepare() } throws IOException()
        coEvery { center.diagnose() } throws IOException()
        coEvery { center.unlockNeeded() } throws IOException()
        test {
            assertEquals(RecoveryStep.RESULT, it.uiState.value.step)
            assertEquals(Cause.UNKNOWN, it.uiState.value.diagnosis?.cause)
            assertFalse(it.uiState.value.canSave)
            assertEquals(Recommendation.TRY_AGAIN, it.uiState.value.recommendation)
        }
    }

    @Test
    fun `a small fix is offered first and lets the app start when it was enough`() {
        found(Cause.GECKO_CRASH)
        coEvery { center.fix(Fix.REMOVE_GECKO) } returns emptyList()
        test {
            assertEquals(Recommendation.FIX, it.uiState.value.recommendation)
            it.fix()
            assertEquals(RecoveryStep.DONE, it.uiState.value.step)
            verify { center.allowStart() }
        }
    }

    @Test
    fun `a fix that did not help is not offered again`() {
        found(Cause.APPEARANCE_SETTINGS)
        coEvery { center.fix(any()) } returns listOf(Cause.APPEARANCE_SETTINGS)
        test {
            it.fix()
            assertEquals(RecoveryStep.RESULT, it.uiState.value.step)
            assertEquals(Recommendation.REPAIR, it.uiState.value.recommendation)
        }
    }

    @Test
    fun `an older backup is the advice when the apps cannot be read any more`() {
        assertEquals(Recommendation.RESTORE, RecoveryUiState(diagnosis = Diagnosis(listOf(Cause.KEY_LOST))).recommendation)
    }

    @Test
    fun `replacing the data is not the advice for what is not in the data`() =
        listOf(Cause.STORAGE_FULL, Cause.WEBVIEW_MISSING, Cause.DATABASE_NEWER).forEach { cause ->
            assertEquals(Recommendation.TRY_AGAIN, RecoveryUiState(diagnosis = Diagnosis(listOf(cause))).recommendation)
        }

    @Test
    fun `apps are removed only after the names were confirmed`() {
        found(Cause.UNREADABLE_APPS)
        test {
            it.fix()
            assertEquals(RecoveryDialog.REMOVE_APPS, it.uiState.value.dialog)
            coVerify(exactly = 0) { center.fix(any()) }
            it.confirmRemoveApps()
            coVerify { center.fix(Fix.REPAIR_APPS) }
        }
    }

    @Test
    fun `the full repair goes from the review over the password and the place to the end`() = test {
        it.review()
        assertEquals(preview, it.uiState.value.preview)
        assertEquals(RecoveryStep.REVIEW, it.uiState.value.step)
        it.choosePlace()
        assertEquals(RecoveryDialog.BACKUP_PASSWORD, it.uiState.value.dialog)
        it.setBackupPassword("1234")
        assertEquals(listOf<RecoveryCommand>(RecoveryCommand.ChooseBackupTarget), commands)
        coVerify(exactly = 0) { center.repair(any(), any(), any(), any()) }
        it.repair(file)
        coVerify { center.repair("1234", file, false, any()) }
        assertEquals(RecoveryStep.DONE, it.uiState.value.step)
        assertEquals(2, it.uiState.value.restoredApps)
        verify { center.allowStart() }
    }

    @Test
    fun `the saved backup password is used without asking`() {
        coEvery { center.hasSavedPassword() } returns true
        test {
            it.review()
            assertTrue(it.uiState.value.isUsingSavedPassword)
            it.choosePlace()
            assertNull(it.uiState.value.dialog)
            assertEquals(listOf<RecoveryCommand>(RecoveryCommand.ChooseBackupTarget), commands)
            it.repair(file)
            coVerify { center.repair(null, file, false, any()) }
        }
    }

    @Test
    fun `another password replaces the saved one`() {
        coEvery { center.hasSavedPassword() } returns true
        test {
            it.review()
            it.chooseBackupPassword()
            it.setBackupPassword("1234")
            assertFalse(it.uiState.value.isUsingSavedPassword)
            it.repair(file)
            coVerify { center.repair("1234", file, false, any()) }
        }
    }

    @Test
    fun `a place without any password changes nothing`() = test {
        it.repair(file)
        coVerify(exactly = 0) { center.repair(any(), any(), any(), any()) }
    }

    @Test
    fun `nothing happens when no place was chosen`() = test {
        it.review()
        it.setBackupPassword("1234")
        it.repair(null)
        assertEquals(RecoveryStep.REVIEW, it.uiState.value.step)
        coVerify(exactly = 0) { center.repair(any(), any(), any(), any()) }
    }

    @Test
    fun `website data is cleared by default only when it is suspected`() {
        found(Cause.WEBVIEW_CRASH)
        test {
            it.review()
            assertTrue(it.uiState.value.isClearingWebsites)
            it.setClearingWebsites(false)
            it.setBackupPassword("1234")
            it.repair(file)
            coVerify { center.repair("1234", file, false, any()) }
        }
    }

    @Test
    fun `a lost app password is mentioned at the end`() {
        coEvery { center.preview() } returns preview.copy(missing = listOf(BackupSection.SECURITY))
        test {
            it.review()
            it.setBackupPassword("1234")
            it.repair(file)
            assertTrue(it.uiState.value.hasLostPassword)
        }
    }

    @Test
    fun `without the app password nothing is read, saved or restored`() {
        locked(Unlock.APP_PASSWORD)
        test {
            listOf(it::review, it::askToRestoreFile).forEach { action ->
                action()
                assertEquals(RecoveryDialog.UNLOCK, it.uiState.value.dialog)
                it.closeDialog()
            }
            it.unlock("wrong")
            assertEquals(UnlockProblem.WRONG_PASSWORD, it.uiState.value.unlockProblem)
            coVerify(exactly = 0) { center.preview() }
        }
    }

    @Test
    fun `the app password leads to what was asked for`() {
        locked(Unlock.APP_PASSWORD)
        test {
            it.review()
            it.unlock("right")
            assertEquals(RecoveryStep.REVIEW, it.uiState.value.step)
            assertNull(it.uiState.value.dialog)
        }
    }

    @Test
    fun `after five wrong passwords even the right one has to wait`() {
        locked(Unlock.APP_PASSWORD)
        test { viewModel ->
            viewModel.review()
            repeat(5) { viewModel.unlock("wrong") }
            assertEquals(UnlockProblem.TOO_MANY_ATTEMPTS, viewModel.uiState.value.unlockProblem)
            viewModel.unlock("right")
            assertFalse(viewModel.uiState.value.isUnlocked)
            advanceTimeBy(30_001)
            viewModel.unlock("right")
            assertTrue(viewModel.uiState.value.isUnlocked)
        }
    }

    @Test
    fun `the lock of the device is asked for when the app password cannot be read`() {
        locked(Unlock.DEVICE_LOCK)
        test {
            it.review()
            assertEquals(listOf<RecoveryCommand>(RecoveryCommand.AskForDeviceLock), commands)
            coVerify(exactly = 0) { center.preview() }
            it.onDeviceUnlocked()
            assertEquals(RecoveryStep.REVIEW, it.uiState.value.step)
        }
    }

    @Test
    fun `without any lock to check only a file and a fresh start are left`() {
        locked(Unlock.IMPOSSIBLE)
        found(Cause.SECURITY_SETTINGS)
        test {
            assertNull(it.uiState.value.fix)
            it.review()
            coVerify(exactly = 0) { center.preview() }
            it.askToRestoreFile()
            assertEquals(RecoveryDialog.RESTORE_FILE, it.uiState.value.dialog)
        }
    }

    @Test
    fun `a file is restored after a confirmation and its password`() {
        coEvery { center.restoreFile(any(), any(), any()) } returns RepairResult.Failed(Reason.CANNOT_READ_BACKUP)
        test {
            it.askToRestoreFile()
            it.confirmRestoreFile()
            it.setBackupFile(file)
            it.restoreFile("1234")
            coVerify { center.restoreFile("1234", file, any()) }
            assertEquals(RecoveryStep.FAILED, it.uiState.value.step)
            verify(exactly = 0) { center.allowStart() }
            it.leaveFailure()
            assertEquals(RecoveryStep.RESULT, it.uiState.value.step)
        }
    }

    @Test
    fun `a file that the saved password opens is restored without asking`() {
        coEvery { center.savedPasswordOpens(file) } returns true
        coEvery { center.restoreFile(any(), any(), any()) } returns RepairResult.Done(2)
        test {
            it.askToRestoreFile()
            it.confirmRestoreFile()
            it.setBackupFile(file)
            coVerify { center.restoreFile(null, file, any()) }
            assertEquals(RecoveryStep.DONE, it.uiState.value.step)
            assertFalse(it.uiState.value.isBusy)
        }
    }

    @Test
    fun `a file that the saved password does not open asks for its password`() = test {
        it.setBackupFile(file)
        assertEquals(RecoveryDialog.FILE_PASSWORD, it.uiState.value.dialog)
        coVerify(exactly = 0) { center.restoreFile(any(), any(), any()) }
    }

    @Test
    fun `the saved password is not used when the app lock could not be checked`() {
        locked(Unlock.IMPOSSIBLE)
        coEvery { center.savedPasswordOpens(any()) } returns true
        test {
            it.setBackupFile(file)
            assertEquals(RecoveryDialog.FILE_PASSWORD, it.uiState.value.dialog)
            coVerify(exactly = 0) { center.savedPasswordOpens(any()) }
        }
    }

    @Test
    fun `everything is deleted only after a confirmation`() {
        coEvery { center.startFresh(any()) } returns RepairResult.Done(0)
        test {
            it.askToStartFresh()
            coVerify(exactly = 0) { center.startFresh(any()) }
            it.startFresh()
            assertEquals(RecoveryStep.DONE, it.uiState.value.step)
        }
    }

    @Test
    fun `after data was put back the process starts again`() {
        coEvery { center.repair(any(), any(), any(), any()) } returns RepairResult.Failed(Reason.STILL_BROKEN)
        test {
            it.review()
            it.setBackupPassword("1234")
            it.repair(file)
            commands.clear()
            it.leaveFailure()
            assertEquals(listOf<RecoveryCommand>(RecoveryCommand.RestartApp), commands)
            verify(exactly = 0) { center.allowStart() }
        }
    }
}
