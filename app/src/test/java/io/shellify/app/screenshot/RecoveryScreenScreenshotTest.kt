package io.shellify.app.screenshot

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.shellify.app.core.backup.BackupSection
import io.shellify.app.core.recovery.Cause
import io.shellify.app.core.recovery.Diagnosis
import io.shellify.app.core.recovery.RepairResult.Reason
import io.shellify.app.core.recovery.RepairStep
import io.shellify.app.core.recovery.RescuePreview
import io.shellify.app.core.recovery.Unlock
import io.shellify.app.core.theme.ThemeMode
import io.shellify.app.domain.recovery.SalvagedDatabase
import io.shellify.app.domain.recovery.UnreadableRow
import io.shellify.app.presentation.recovery.RecoveryActions
import io.shellify.app.presentation.recovery.RecoveryDialog
import io.shellify.app.presentation.recovery.RecoveryScreen
import io.shellify.app.presentation.recovery.RecoveryStep
import io.shellify.app.presentation.recovery.RecoveryUiState
import io.shellify.app.presentation.recovery.UnlockProblem
import io.shellify.app.presentation.theme.ShellifyTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RecoveryScreenScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val news = UnreadableRow(isWebApp = true, id = 7, name = "News", isRepairable = true)
    private val chat = UnreadableRow(isWebApp = true, id = 8, name = "Chat", isRepairable = false)

    private val preview = RescuePreview(
        SalvagedDatabase(sql = "", appCount = 12, categoryCount = 3, changed = listOf(news), lost = listOf(chat)),
        missing = listOf(BackupSection.SECURITY),
    )

    private fun result(vararg causes: Cause) = RecoveryUiState(
        step = RecoveryStep.RESULT,
        diagnosis = Diagnosis(causes.toList(), listOf(news, chat), details = DETAILS),
        isUnlocked = true,
    )

    private fun show(state: RecoveryUiState, themeMode: ThemeMode = ThemeMode.LIGHT) = composeRule.setContent {
        ShellifyTheme(themeMode = themeMode, dynamicColor = false) { RecoveryScreen(state, RecoveryActions()) }
    }

    private fun capture(state: RecoveryUiState, themeMode: ThemeMode = ThemeMode.LIGHT) {
        show(state, themeMode)
        composeRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun checking() = capture(RecoveryUiState())

    @Test
    fun result_damagedDatabase() = capture(result(Cause.DATABASE_DAMAGED))

    @Test
    fun result_damagedDatabase_dark() = capture(result(Cause.DATABASE_DAMAGED), ThemeMode.DARK)

    @Test
    @Config(qualifiers = "+ar-ldrtl")
    fun result_damagedDatabase_arabic() = capture(result(Cause.DATABASE_DAMAGED))

    @Test
    @Config(qualifiers = "+fr")
    fun result_keyLost_french() = capture(result(Cause.KEY_LOST))

    @Test
    fun result_geckoCrashAfterRestore() = capture(result(Cause.GECKO_CRASH, Cause.RESTORED_BACKUP))

    @Test
    fun result_keyLost() = capture(result(Cause.KEY_LOST))

    @Test
    fun result_damagedBackupSettings() = capture(
        result().copy(diagnosis = Diagnosis(listOf(Cause.BACKUP_SETTINGS), details = DETAILS, hasCrashed = false)),
    )

    @Test
    fun result_storageFull() = capture(result(Cause.STORAGE_FULL))

    @Test
    fun result_lockCannotBeChecked() = capture(result(Cause.SECURITY_SETTINGS).copy(unlock = Unlock.IMPOSSIBLE))

    @Test
    fun result_detailsOpen() {
        show(result(Cause.UNKNOWN))
        composeRule.onNode(hasText("Technical details")).performScrollTo().performClick()
        composeRule.onNode(hasText("Share")).performScrollTo()
        composeRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun review() = capture(result(Cause.DATABASE_DAMAGED).copy(step = RecoveryStep.REVIEW, preview = preview))

    @Test
    @Config(qualifiers = "w411dp-h1200dp-xhdpi")
    fun review_savedPassword() = capture(
        result(Cause.DATABASE_DAMAGED).copy(step = RecoveryStep.REVIEW, preview = preview, isUsingSavedPassword = true),
    )

    @Test
    fun review_dark() = capture(result(Cause.DATABASE_DAMAGED).copy(step = RecoveryStep.REVIEW, preview = preview), ThemeMode.DARK)

    @Test
    fun review_nothingToSave() = capture(
        result(Cause.KEY_LOST).copy(
            step = RecoveryStep.REVIEW,
            preview = RescuePreview(SalvagedDatabase(sql = "", appCount = 0, categoryCount = 0), emptyList()),
        )
    )

    @Test
    fun working() {
        composeRule.mainClock.autoAdvance = false
        capture(RecoveryUiState(step = RecoveryStep.WORKING, steps = RepairStep.entries, currentStep = RepairStep.CLEARING))
    }

    @Test
    fun done() = capture(RecoveryUiState(step = RecoveryStep.DONE, restoredApps = 12, hasLostPassword = true))

    @Test
    @Config(qualifiers = "+ar-ldrtl")
    fun done_arabic() = capture(RecoveryUiState(step = RecoveryStep.DONE, restoredApps = 12))

    @Test
    fun failed_cannotWrite() = capture(RecoveryUiState(step = RecoveryStep.FAILED, failure = Reason.CANNOT_WRITE_BACKUP))

    @Test
    @Config(qualifiers = DIALOG_SCREEN)
    fun dialog_unlock() = capture(onlyDialog(RecoveryDialog.UNLOCK).copy(unlockProblem = UnlockProblem.WRONG_PASSWORD))

    @Test
    @Config(qualifiers = DIALOG_SCREEN)
    fun dialog_backupPassword() = capture(onlyDialog(RecoveryDialog.BACKUP_PASSWORD))

    /** Without the page behind it, like the screenshots of these dialogs elsewhere in the app. */
    private fun onlyDialog(dialog: RecoveryDialog) = RecoveryUiState(step = RecoveryStep.RESULT, dialog = dialog)

    @Test
    fun dialog_removeApps() {
        show(result(Cause.UNREADABLE_APPS).copy(dialog = RecoveryDialog.REMOVE_APPS))
        captureScreenRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun dialog_startFresh() {
        show(result(Cause.KEY_LOST).copy(dialog = RecoveryDialog.START_FRESH))
        captureScreenRoboImage(roborazziOptions = screenshotOptions)
    }

    private companion object {
        // On a larger one the cursor of the focused text field never lets the test come to rest.
        const val DIALOG_SCREEN = "w320dp-h470dp-mdpi"

        val DETAILS = """
            Shellify 1.0, Android 14, WebView 130.0, GeckoView 140.0
            Causes: DATABASE_DAMAGED
            Database: damaged, file is not a database

            Crash 2026-01-01 12:00:00 1.0
            java.lang.IllegalStateException
                at io.shellify.app.Example.run(Example.kt:1)
        """.trimIndent()
    }
}
