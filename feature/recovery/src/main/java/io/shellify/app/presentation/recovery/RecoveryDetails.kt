package io.shellify.app.presentation.recovery

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import io.shellify.app.presentation.components.SectionLabel
import io.shellify.app.presentation.components.SurfaceCard
import io.shellify.app.presentation.theme.Dimens
import io.shellify.feature.recovery.R

@Composable
internal fun DetailsSection(details: String, actions: RecoveryActions) {
    if (details.isEmpty()) return
    var isOpen by rememberSaveable { mutableStateOf(false) }
    SectionLabel(stringResource(R.string.recovery_section_details))
    SurfaceCard {
        RecoveryRow(
            icon = Icons.Rounded.BugReport,
            title = stringResource(R.string.recovery_details),
            body = stringResource(R.string.recovery_details_body),
            onClick = { isOpen = !isOpen },
            trailing = { Icon(if (isOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null) },
        )
        if (isOpen) {
            SelectionContainer(Modifier.padding(horizontal = Dimens.spaceLg)) {
                Text(details, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            }
            Row(Modifier.padding(horizontal = Dimens.spaceSm)) {
                TextButton(onClick = { actions.onCopyDetails(details) }) { Text(stringResource(R.string.recovery_copy)) }
                TextButton(onClick = { actions.onShareDetails(details) }) { Text(stringResource(R.string.recovery_share)) }
            }
        }
    }
}
