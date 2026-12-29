package io.shellify.app.presentation.recovery

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.QuestionMark
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.ui.graphics.vector.ImageVector
import io.shellify.app.core.backup.BackupSection
import io.shellify.app.core.recovery.Cause
import io.shellify.app.core.recovery.Fix
import io.shellify.app.core.recovery.RepairResult.Reason
import io.shellify.app.core.recovery.RepairStep
import io.shellify.feature.recovery.R

internal class RowText(val icon: ImageVector, @param:StringRes val title: Int, @param:StringRes val body: Int)

@Suppress("CyclomaticComplexMethod") // One line for each cause.
internal fun Cause.text(): RowText = when (this) {
    Cause.STORAGE_FULL ->
        RowText(Icons.Rounded.SdStorage, R.string.recovery_cause_storage_full_title, R.string.recovery_cause_storage_full_body)
    Cause.KEY_LOST ->
        RowText(Icons.Rounded.Key, R.string.recovery_cause_key_lost_title, R.string.recovery_cause_key_lost_body)
    Cause.DATABASE_DAMAGED ->
        RowText(Icons.Rounded.Apps, R.string.recovery_cause_database_damaged_title, R.string.recovery_cause_database_damaged_body)
    Cause.DATABASE_NEWER ->
        RowText(Icons.Rounded.SystemUpdate, R.string.recovery_cause_database_newer_title, R.string.recovery_cause_database_newer_body)
    Cause.DATABASE_UPDATE_FAILED ->
        RowText(Icons.Rounded.Apps, R.string.recovery_cause_database_update_title, R.string.recovery_cause_database_update_body)
    Cause.UNREADABLE_APPS ->
        RowText(Icons.Rounded.Apps, R.string.recovery_cause_unreadable_apps_title, R.string.recovery_cause_unreadable_apps_body)
    Cause.APPEARANCE_SETTINGS ->
        RowText(Icons.Rounded.Palette, R.string.recovery_cause_appearance_title, R.string.recovery_cause_appearance_body)
    Cause.SECURITY_SETTINGS ->
        RowText(Icons.Rounded.Lock, R.string.recovery_cause_security_title, R.string.recovery_cause_security_body)
    Cause.BACKUP_SETTINGS ->
        RowText(Icons.Rounded.Backup, R.string.recovery_cause_backup_title, R.string.recovery_cause_backup_body)
    Cause.SAVED_LOGINS ->
        RowText(Icons.Rounded.Key, R.string.recovery_cause_logins_title, R.string.recovery_cause_logins_body)
    Cause.GECKO_INCOMPLETE ->
        RowText(Icons.Rounded.Extension, R.string.recovery_cause_gecko_incomplete_title, R.string.recovery_cause_gecko_incomplete_body)
    Cause.WEBVIEW_MISSING ->
        RowText(Icons.Rounded.Language, R.string.recovery_cause_webview_missing_title, R.string.recovery_cause_webview_missing_body)
    Cause.GECKO_CRASH ->
        RowText(Icons.Rounded.Extension, R.string.recovery_cause_gecko_crash_title, R.string.recovery_cause_gecko_crash_body)
    Cause.WEBVIEW_CRASH ->
        RowText(Icons.Rounded.Language, R.string.recovery_cause_webview_crash_title, R.string.recovery_cause_webview_crash_body)
    Cause.DATABASE_CRASH ->
        RowText(Icons.Rounded.Apps, R.string.recovery_cause_database_crash_title, R.string.recovery_cause_database_crash_body)
    Cause.SETTINGS_CRASH ->
        RowText(Icons.Rounded.Settings, R.string.recovery_cause_settings_crash_title, R.string.recovery_cause_settings_crash_body)
    Cause.RESTORED_BACKUP ->
        RowText(Icons.Rounded.Restore, R.string.recovery_cause_restored_title, R.string.recovery_cause_restored_body)
    Cause.UNKNOWN ->
        RowText(Icons.Rounded.QuestionMark, R.string.recovery_cause_unknown_title, R.string.recovery_cause_unknown_body)
}

internal fun Fix.text(): RowText = when (this) {
    Fix.REMOVE_GECKO -> RowText(Icons.Rounded.Extension, R.string.recovery_fix_gecko, R.string.recovery_fix_gecko_body)
    Fix.REPAIR_APPS -> RowText(Icons.Rounded.Apps, R.string.recovery_fix_apps, R.string.recovery_fix_apps_body)
    Fix.RESET_LOGINS -> RowText(Icons.Rounded.Key, R.string.recovery_fix_logins, R.string.recovery_cause_logins_body)
    Fix.RESET_APPEARANCE, Fix.RESET_SECURITY, Fix.RESET_BACKUP_SETTINGS ->
        RowText(Icons.Rounded.Settings, R.string.recovery_fix_settings, R.string.recovery_fix_settings_body)
}

@StringRes
internal fun RepairStep.text(): Int = when (this) {
    RepairStep.SAVING -> R.string.recovery_step_saving
    RepairStep.CHECKING_BACKUP -> R.string.recovery_step_checking_backup
    RepairStep.CLEARING -> R.string.recovery_step_clearing
    RepairStep.RESTORING -> R.string.recovery_step_restoring
    RepairStep.CHECKING_APP -> R.string.recovery_step_checking_app
}

@StringRes
internal fun BackupSection.text(): Int = when (this) {
    BackupSection.APPEARANCE -> R.string.recovery_lost_appearance
    BackupSection.SECURITY -> R.string.recovery_lost_security
    BackupSection.BACKUP_SETTINGS -> R.string.recovery_lost_backup
    BackupSection.LOGINS -> R.string.recovery_lost_logins
}

internal fun Reason?.text(): RowText = when (this) {
    Reason.CANNOT_WRITE_BACKUP ->
        RowText(Icons.Rounded.Backup, R.string.recovery_failed_write_title, R.string.recovery_failed_write_body)
    Reason.CANNOT_READ_BACKUP ->
        RowText(Icons.Rounded.Restore, R.string.recovery_failed_read_title, R.string.recovery_failed_read_body)
    Reason.STILL_BROKEN ->
        RowText(Icons.Rounded.QuestionMark, R.string.recovery_failed_broken_title, R.string.recovery_failed_broken_body)
    Reason.UNEXPECTED, null ->
        RowText(Icons.Rounded.QuestionMark, R.string.recovery_failed_unexpected_title, R.string.recovery_failed_unexpected_body)
}
