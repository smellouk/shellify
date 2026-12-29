package io.shellify.app.presentation.recovery

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Restore
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.shellify.app.domain.recovery.UnreadableRow
import io.shellify.app.presentation.components.ConfirmDialog
import io.shellify.app.presentation.components.SinglePasswordDialog
import io.shellify.app.presentation.components.WebViewPasswordDialog
import io.shellify.feature.recovery.R
import io.shellify.core.ui.R as UiR

/** The dialogs of the settings and of the app lock, with their words where they say the same. */
@Composable
internal fun RecoveryDialogs(state: RecoveryUiState, actions: RecoveryActions) {
    when (state.dialog) {
        null -> Unit
        RecoveryDialog.UNLOCK -> WebViewPasswordDialog(
            appName = stringResource(UiR.string.app_name),
            errorMessage = when (state.unlockProblem) {
                null -> null
                UnlockProblem.WRONG_PASSWORD -> stringResource(UiR.string.common_wrong_password)
                UnlockProblem.TOO_MANY_ATTEMPTS -> stringResource(R.string.recovery_attempts)
            },
            onConfirm = actions.onUnlock,
            onDismiss = actions.onCloseDialog,
        )
        RecoveryDialog.REMOVE_APPS -> RemoveAppsDialog(state.diagnosis?.unreadable.orEmpty(), actions)
        RecoveryDialog.BACKUP_PASSWORD -> SinglePasswordDialog(
            title = stringResource(UiR.string.global_settings_backup_password_dialog_title),
            description = stringResource(UiR.string.global_settings_backup_password_dialog_desc),
            confirmLabel = stringResource(UiR.string.common_continue),
            onDismiss = actions.onCloseDialog,
            onConfirm = actions.onBackupPassword,
        )
        RecoveryDialog.RESTORE_FILE -> ConfirmDialog(
            title = stringResource(UiR.string.global_settings_restore_confirm_title),
            body = stringResource(UiR.string.global_settings_restore_confirm_body) + " " +
                stringResource(R.string.recovery_restore_websites),
            confirmLabel = stringResource(UiR.string.common_continue),
            onConfirm = actions.onConfirmRestoreFile,
            onDismiss = actions.onCloseDialog,
            icon = Icons.Default.Restore,
            isDestructive = true,
        )
        RecoveryDialog.FILE_PASSWORD -> SinglePasswordDialog(
            title = stringResource(UiR.string.global_settings_import_password_dialog_title),
            description = stringResource(UiR.string.global_settings_import_password_dialog_desc),
            confirmLabel = stringResource(UiR.string.common_restore),
            onDismiss = actions.onCloseDialog,
            onConfirm = actions.onFilePassword,
        )
        RecoveryDialog.START_FRESH -> ConfirmDialog(
            title = stringResource(R.string.recovery_fresh_title),
            body = stringResource(R.string.recovery_fresh_confirm_body),
            confirmLabel = stringResource(R.string.recovery_fresh),
            onConfirm = actions.onConfirmStartFresh,
            onDismiss = actions.onCloseDialog,
            icon = Icons.Default.DeleteForever,
            isDestructive = true,
        )
    }
}

@Composable
private fun RemoveAppsDialog(rows: List<UnreadableRow>, actions: RecoveryActions) {
    val (kept, dropped) = rows.partition { it.isRepairable }
    val body = listOfNotNull(
        kept.names()?.let { stringResource(R.string.recovery_remove_kept, it) },
        dropped.names()?.let { stringResource(R.string.recovery_remove_dropped, it) },
    )
    ConfirmDialog(
        title = stringResource(R.string.recovery_remove_title),
        body = body.joinToString("\n\n"),
        confirmLabel = stringResource(UiR.string.common_continue),
        onConfirm = actions.onConfirmRemoveApps,
        onDismiss = actions.onCloseDialog,
        icon = Icons.Default.Build,
        isDestructive = dropped.isNotEmpty(),
    )
}

@Composable
private fun List<UnreadableRow>.names(): String? = map { it.label() }.joinToString().ifEmpty { null }
