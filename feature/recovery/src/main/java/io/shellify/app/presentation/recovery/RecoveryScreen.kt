package io.shellify.app.presentation.recovery

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.shellify.app.core.recovery.RepairResult.Reason
import io.shellify.app.core.recovery.RescuePreview
import io.shellify.app.domain.recovery.UnreadableRow
import io.shellify.app.presentation.components.SurfaceCard
import io.shellify.app.presentation.theme.Dimens
import io.shellify.feature.recovery.R
import io.shellify.core.ui.R as UiR

class RecoveryActions(
    val onFix: () -> Unit = {},
    val onConfirmRemoveApps: () -> Unit = {},
    val onReview: () -> Unit = {},
    val onClearingWebsitesChange: (Boolean) -> Unit = {},
    val onChoosePlace: () -> Unit = {},
    val onOtherPassword: () -> Unit = {},
    val onBackupPassword: (String) -> Unit = {},
    val onRestoreFile: () -> Unit = {},
    val onConfirmRestoreFile: () -> Unit = {},
    val onFilePassword: (String) -> Unit = {},
    val onStartFresh: () -> Unit = {},
    val onConfirmStartFresh: () -> Unit = {},
    val onTryAgain: () -> Unit = {},
    val onLeaveFailure: () -> Unit = {},
    val onBack: () -> Unit = {},
    val onUnlock: (String) -> Unit = {},
    val onCloseDialog: () -> Unit = {},
    val onCopyDetails: (String) -> Unit = {},
    val onShareDetails: (String) -> Unit = {},
)

@Composable
fun RecoveryScreen(state: RecoveryUiState, actions: RecoveryActions) {
    when (state.step) {
        RecoveryStep.CHECKING -> CheckingPage()
        RecoveryStep.RESULT -> ResultPage(state, actions)
        RecoveryStep.REVIEW -> ReviewPage(state, actions)
        RecoveryStep.WORKING -> WorkingPage(state)
        RecoveryStep.DONE -> DonePage(state, actions)
        RecoveryStep.FAILED -> FailedPage(state, actions)
    }
    BackHandler(enabled = state.step == RecoveryStep.REVIEW || state.step == RecoveryStep.FAILED) {
        if (state.step == RecoveryStep.REVIEW) actions.onBack() else actions.onLeaveFailure()
    }
    // A repair goes on without the screen, but nobody would see how it ends.
    BackHandler(enabled = state.step == RecoveryStep.WORKING) {}
    RecoveryDialogs(state, actions)
}

@Composable
private fun CheckingPage() = RecoveryPage(
    icon = Icons.Rounded.Search,
    title = stringResource(R.string.recovery_checking_title),
    subtitle = stringResource(R.string.recovery_checking_subtitle),
) { LinearProgressIndicator() }

@Composable
private fun ResultPage(state: RecoveryUiState, actions: RecoveryActions) {
    val diagnosis = state.diagnosis ?: return
    val isEnabled = !state.isBusy
    val tryAgain = ScreenButton(stringResource(UiR.string.webview_error_retry), isEnabled, actions.onTryAgain)
    val fix = state.fix
    val primary = when (state.recommendation) {
        Recommendation.FIX -> ScreenButton(stringResource(checkNotNull(fix).text().title), isEnabled, actions.onFix)
        Recommendation.REPAIR -> ScreenButton(stringResource(R.string.recovery_repair), isEnabled, actions.onReview)
        Recommendation.RESTORE -> ScreenButton(stringResource(R.string.recovery_restore_file), isEnabled, actions.onRestoreFile)
        Recommendation.TRY_AGAIN -> tryAgain
    }
    RecoveryPage(
        icon = Icons.Rounded.Build,
        title = stringResource(if (diagnosis.hasCrashed) R.string.recovery_title else R.string.recovery_damaged_title),
        subtitle = stringResource(if (diagnosis.hasCrashed) R.string.recovery_subtitle else R.string.recovery_damaged_subtitle),
        primary = primary,
        secondary = tryAgain.takeIf { state.recommendation != Recommendation.TRY_AGAIN },
    ) {
        if (state.isBusy) LinearProgressIndicator()
        RowSection(
            stringResource(R.string.recovery_section_problem),
            diagnosis.causes.map { cause -> cause.text() }.map { text ->
                { RecoveryRow(text.icon, stringResource(text.title), stringResource(text.body)) }
            },
        )
        RowSection(
            stringResource(R.string.recovery_section_options),
            buildList<@Composable () -> Unit> {
                if (fix != null && state.recommendation != Recommendation.FIX) {
                    val text = fix.text()
                    add { RecoveryRow(text.icon, stringResource(text.title), stringResource(text.body), actions.onFix) }
                }
                if (state.canSave && state.recommendation != Recommendation.REPAIR) add { RepairRow(actions) }
                if (!state.canSave) add { LockedRow() }
                if (state.recommendation != Recommendation.RESTORE) add { RestoreRow(actions) }
                add { StartFreshRow(actions) }
            },
        )
        DetailsSection(diagnosis.details, actions)
    }
}

@Composable
private fun RepairRow(actions: RecoveryActions) = RecoveryRow(
    Icons.Rounded.Backup,
    stringResource(R.string.recovery_repair),
    stringResource(R.string.recovery_repair_body),
    actions.onReview,
)

@Composable
private fun LockedRow() =
    RecoveryRow(Icons.Rounded.Lock, stringResource(R.string.recovery_repair), stringResource(R.string.recovery_locked_body))

@Composable
private fun RestoreRow(actions: RecoveryActions) = RecoveryRow(
    Icons.Rounded.Restore,
    stringResource(R.string.recovery_restore_file),
    stringResource(R.string.recovery_restore_file_body),
    actions.onRestoreFile,
)

@Composable
private fun StartFreshRow(actions: RecoveryActions) = RecoveryRow(
    Icons.Rounded.DeleteForever,
    stringResource(R.string.recovery_fresh),
    stringResource(R.string.recovery_fresh_body),
    actions.onStartFresh,
)

@Composable
private fun ReviewPage(state: RecoveryUiState, actions: RecoveryActions) {
    val preview = state.preview
    if (preview == null || preview.isEmpty) return NothingPage(actions)
    RecoveryPage(
        icon = Icons.Rounded.Backup,
        title = stringResource(R.string.recovery_repair),
        subtitle = stringResource(R.string.recovery_review_subtitle),
        primary = ScreenButton(stringResource(R.string.recovery_choose_place), onClick = actions.onChoosePlace),
        secondary = ScreenButton(stringResource(UiR.string.common_cancel), onClick = actions.onBack),
    ) {
        SavedSection(preview)
        RowSection(stringResource(R.string.recovery_section_changed), preview.database.changed.map { row -> { NameRow(row) } })
        RowSection(stringResource(R.string.recovery_section_lost), lostRows(preview))
        RowSection(
            stringResource(UiR.string.global_settings_encrypted_backup),
            buildList<@Composable () -> Unit> {
                if (state.isUsingSavedPassword) add { SavedPasswordRow(actions) }
                add {
                    RecoveryRow(
                        Icons.Rounded.Lock,
                        stringResource(UiR.string.global_settings_backup_session_warning_title),
                        stringResource(UiR.string.global_settings_backup_session_warning_body),
                    )
                }
                add {
                    RecoveryRow(
                        Icons.Rounded.Badge,
                        stringResource(UiR.string.settings_client_certificates),
                        stringResource(R.string.recovery_certificates_body),
                    )
                }
                add { WebsiteDataRow(state, actions) }
            },
        )
    }
}

@Composable
private fun SavedPasswordRow(actions: RecoveryActions) = RecoveryRow(
    Icons.Rounded.Key,
    stringResource(R.string.recovery_saved_password),
    stringResource(R.string.recovery_other_password),
    actions.onOtherPassword,
)

@Composable
private fun SavedSection(preview: RescuePreview) = RowSection(
    stringResource(R.string.recovery_section_saved),
    listOf(
        { CountRow(Icons.Rounded.Apps, stringResource(R.string.recovery_saved_apps), preview.database.appCount) },
        { CountRow(Icons.Rounded.Category, stringResource(R.string.recovery_saved_categories), preview.database.categoryCount) },
        { RecoveryRow(Icons.Rounded.Settings, stringResource(R.string.recovery_saved_settings)) },
    ),
)

@Composable
private fun CountRow(icon: ImageVector, title: String, count: Int) =
    RecoveryRow(icon, title, trailing = { Text("$count", style = MaterialTheme.typography.bodyMedium) })

private fun lostRows(preview: RescuePreview): List<@Composable () -> Unit> = buildList {
    preview.database.lost.forEach { row -> add { NameRow(row) } }
    if (preview.database.isIncomplete) {
        add { RecoveryRow(Icons.Rounded.ErrorOutline, stringResource(R.string.recovery_lost_more)) }
    }
    preview.missing.forEach { section -> add { RecoveryRow(Icons.Rounded.Settings, stringResource(section.text())) } }
}

@Composable
private fun NameRow(row: UnreadableRow) = RecoveryRow(if (row.isWebApp) Icons.Rounded.Apps else Icons.Rounded.Category, row.label())

@Composable
internal fun UnreadableRow.label(): String =
    name ?: stringResource(if (isWebApp) R.string.recovery_lost_app else R.string.recovery_lost_category)

@Composable
private fun WebsiteDataRow(state: RecoveryUiState, actions: RecoveryActions) = RecoveryRow(
    icon = Icons.Rounded.Cookie,
    title = stringResource(R.string.recovery_websites),
    body = stringResource(if (state.isWebsiteDataSuspect) R.string.recovery_websites_recommended else R.string.recovery_websites_body),
    trailing = { Switch(checked = state.isClearingWebsites, onCheckedChange = actions.onClearingWebsitesChange) },
)

@Composable
private fun NothingPage(actions: RecoveryActions) = RecoveryPage(
    icon = Icons.Rounded.ErrorOutline,
    title = stringResource(R.string.recovery_nothing_title),
    subtitle = stringResource(R.string.recovery_nothing_subtitle),
    primary = ScreenButton(stringResource(R.string.recovery_restore_file), onClick = actions.onRestoreFile),
    secondary = ScreenButton(stringResource(UiR.string.common_cancel), onClick = actions.onBack),
) {
    RowSection(stringResource(R.string.recovery_section_options), listOf({ StartFreshRow(actions) }))
}

@Composable
private fun WorkingPage(state: RecoveryUiState) = RecoveryPage(
    icon = Icons.Rounded.Build,
    title = stringResource(R.string.recovery_working_title),
    subtitle = stringResource(R.string.recovery_working_subtitle),
) {
    val current = state.steps.indexOf(state.currentStep)
    SurfaceCard {
        state.steps.forEachIndexed { index, step ->
            ListItem(
                leadingContent = { StepIcon(isDone = index < current, isRunning = index == current) },
                headlineContent = { Text(stringResource(step.text()), style = MaterialTheme.typography.bodyMedium) },
            )
        }
    }
}

@Composable
private fun StepIcon(isDone: Boolean, isRunning: Boolean) {
    val modifier = Modifier.padding(Dimens.spaceXxxs).size(Dimens.sizeMd)
    if (isRunning) {
        CircularProgressIndicator(modifier, strokeWidth = Dimens.strokeMd)
    } else {
        Icon(
            Icons.Rounded.CheckCircle,
            null,
            modifier,
            tint = if (isDone) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        )
    }
}

@Composable
private fun DonePage(state: RecoveryUiState, actions: RecoveryActions) = RecoveryPage(
    icon = Icons.Rounded.CheckCircle,
    title = stringResource(R.string.recovery_done_title),
    subtitle = when {
        state.isFixed -> stringResource(R.string.recovery_done_fixed)
        state.restoredApps == 0 -> stringResource(R.string.recovery_done_empty)
        else -> pluralStringResource(R.plurals.recovery_done_restored, state.restoredApps, state.restoredApps)
    },
    primary = ScreenButton(stringResource(R.string.recovery_open_app), onClick = actions.onTryAgain),
) {
    if (state.hasLostPassword) {
        SurfaceCard {
            RecoveryRow(
                Icons.Rounded.Lock,
                stringResource(R.string.recovery_done_password_title),
                stringResource(R.string.recovery_done_password),
            )
        }
    }
}

@Composable
private fun FailedPage(state: RecoveryUiState, actions: RecoveryActions) {
    val text = state.failure.text()
    val isOnlyTheFile = state.failure == Reason.CANNOT_WRITE_BACKUP || state.failure == Reason.CANNOT_READ_BACKUP
    RecoveryPage(
        icon = Icons.Rounded.ErrorOutline,
        title = stringResource(R.string.recovery_failed_title),
        subtitle = stringResource(R.string.recovery_failed_unchanged),
        primary = ScreenButton(
            stringResource(if (isOnlyTheFile) UiR.string.webview_error_retry else UiR.string.common_continue),
            onClick = actions.onLeaveFailure,
        ),
    ) {
        SurfaceCard {
            RecoveryRow(text.icon, stringResource(text.title), stringResource(text.body))
        }
    }
}
