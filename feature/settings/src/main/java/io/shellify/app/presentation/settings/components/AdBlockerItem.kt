package io.shellify.app.presentation.settings.components

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import io.shellify.app.core.engine.AdBlockAddon
import io.shellify.app.core.engine.AdBlockAddonState
import io.shellify.app.core.engine.AdBlockFailure
import io.shellify.app.core.engine.AdBlockTask
import io.shellify.app.presentation.theme.Dimens
import io.shellify.core.ui.R

/** Chooses the ad blocker for all GeckoView apps. Built like the engine choice: install an option first, then it can be selected. */
@Composable
fun AdBlockerItem(
    state: AdBlockAddonState,
    onChoose: (AdBlockAddon?) -> Unit,
    onCancel: () -> Unit,
    onUpdate: (AdBlockAddon) -> Unit,
    onRemove: (AdBlockAddon) -> Unit,
) = Column {
    Header()
    Column(
        modifier = Modifier.padding(start = Dimens.spaceLg, end = Dimens.spaceLg, bottom = Dimens.spaceMd),
        verticalArrangement = Arrangement.spacedBy(Dimens.spaceXxs),
    ) {
        val isIdle = state.work == null
        EngineOptionRow(
            selected = state.choice == null,
            onClick = { if (isIdle) onChoose(null) },
            title = stringResource(R.string.adblocker_built_in),
            hint = stringResource(R.string.adblocker_built_in_desc),
        )
        AdBlockAddon.entries.forEach { addon ->
            HorizontalDivider(modifier = Modifier.padding(vertical = Dimens.spaceXxs))
            EngineOptionRow(
                selected = state.choice == addon,
                enabled = addon in state.installed,
                onClick = { if (isIdle) onChoose(addon) },
                title = stringResource(addon.title()),
                hint = stringResource(addon.hint()),
            )
            AddonStatus(addon, state, onChoose, onCancel, onUpdate, onRemove)
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = Dimens.spaceXxs))
        if (state.isPausedByRoute) {
            StatusRow(Icons.Default.Warning, stringResource(R.string.adblocker_paused_by_tor), MaterialTheme.colorScheme.error)
        }
        Text(
            stringResource(R.string.adblocker_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Header() = ListItem(
    leadingContent = {
        Box(
            modifier = Modifier
                .size(Dimens.sizeIconContainer)
                .clip(RoundedCornerShape(Dimens.cornerMd))
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Default.Shield,
                contentDescription = null,
                modifier = Modifier.size(Dimens.sizeMd),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    },
    headlineContent = { Text(stringResource(R.string.adblocker_title), style = MaterialTheme.typography.bodyMedium) },
    supportingContent = { Text(stringResource(R.string.adblocker_desc)) },
)

@Composable
private fun AddonStatus(
    addon: AdBlockAddon,
    state: AdBlockAddonState,
    onChoose: (AdBlockAddon?) -> Unit,
    onCancel: () -> Unit,
    onUpdate: (AdBlockAddon) -> Unit,
    onRemove: (AdBlockAddon) -> Unit,
) {
    val version = state.installed[addon]
    val isIdle = state.work == null
    val failure = state.failure?.takeIf { it.addon == addon }?.reason
    val isNotRestored = failure == AdBlockFailure.NOT_RESTORED
    val task = state.work?.takeIf { it.addon == addon }?.task
    if (task != null) {
        WorkingRow(task, onCancel)
        return
    }
    if (version != null) {
        StatusRow(
            Icons.Default.CheckCircle,
            stringResource(if (state.nothingNewer == addon) R.string.adblocker_version_checked else R.string.adblocker_version, version),
            MaterialTheme.colorScheme.onSurfaceVariant,
            iconTint = MaterialTheme.colorScheme.primary,
        )
    } else if (failure == null || isNotRestored) {
        StatusRow(
            Icons.Default.Shield,
            stringResource(R.string.adblocker_download_size, addon.sizeMb),
            MaterialTheme.colorScheme.onSurfaceVariant,
        ) {
            IconButton(onClick = { onChoose(addon) }, enabled = isIdle) {
                Icon(
                    Icons.Default.FileDownload,
                    contentDescription = stringResource(R.string.adblocker_download_cd, stringResource(addon.title())),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
    if (failure != null) {
        StatusRow(Icons.Default.Shield, stringResource(failure.message()), MaterialTheme.colorScheme.error) {
            if (version == null && !isNotRestored) {
                TextButton(onClick = { onChoose(addon) }, enabled = isIdle) { Text(stringResource(R.string.common_retry)) }
            }
        }
    }
    if (version != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.spaceSm), modifier = Modifier.fillMaxWidth()) {
            TextButton(onClick = { onUpdate(addon) }, enabled = isIdle) { Text(stringResource(R.string.adblocker_check_update)) }
            TextButton(
                onClick = { onRemove(addon) },
                enabled = isIdle,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text(stringResource(R.string.common_remove)) }
        }
    }
}

@Composable
private fun StatusRow(
    icon: ImageVector,
    text: String,
    color: Color,
    iconTint: Color = color,
    action: @Composable () -> Unit = {},
) = Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(Dimens.spaceSm),
) {
    Icon(icon, contentDescription = null, modifier = Modifier.size(Dimens.sizeXs), tint = iconTint)
    Text(text, style = MaterialTheme.typography.bodySmall, color = color, modifier = Modifier.weight(1f))
    action()
}

@Composable
private fun WorkingRow(task: AdBlockTask, onCancel: () -> Unit) = Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(Dimens.spaceSm),
) {
    CircularProgressIndicator(modifier = Modifier.size(Dimens.sizeXs), strokeWidth = Dimens.strokeMd)
    Text(
        stringResource(
            when (task) {
                AdBlockTask.INSTALL -> R.string.adblocker_installing
                AdBlockTask.UPDATE -> R.string.adblocker_updating
                AdBlockTask.REMOVE -> R.string.adblocker_removing
            }
        ),
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.weight(1f),
    )
    if (task == AdBlockTask.INSTALL) TextButton(onClick = onCancel) { Text(stringResource(R.string.common_cancel)) }
}

@StringRes
private fun AdBlockAddon.title(): Int = when (this) {
    AdBlockAddon.UBLOCK_ORIGIN -> R.string.adblocker_ublock_origin
}

@StringRes
private fun AdBlockAddon.hint(): Int = when (this) {
    AdBlockAddon.UBLOCK_ORIGIN -> R.string.adblocker_ublock_origin_desc
}

@StringRes
private fun AdBlockFailure.message(): Int = when (this) {
    AdBlockFailure.NETWORK -> R.string.adblocker_failure_network
    AdBlockFailure.REJECTED -> R.string.adblocker_failure_rejected
    AdBlockFailure.NEW_PERMISSIONS -> R.string.adblocker_failure_new_permissions
    AdBlockFailure.INCOMPATIBLE -> R.string.adblocker_failure_incompatible
    AdBlockFailure.ROUTE_ACTIVE -> R.string.adblocker_failure_tor
    AdBlockFailure.INTERRUPTED -> R.string.adblocker_failure_interrupted
    AdBlockFailure.NOT_RESTORED -> R.string.adblocker_failure_not_restored
    AdBlockFailure.UNKNOWN -> R.string.adblocker_failure_unknown
}
