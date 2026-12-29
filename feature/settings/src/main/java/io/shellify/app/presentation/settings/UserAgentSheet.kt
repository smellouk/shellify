package io.shellify.app.presentation.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import io.shellify.app.domain.model.UserAgentMode
import io.shellify.app.presentation.theme.Dimens

/**
 * User-agent picker shared by the global and the per-app settings. When [followGlobalLabel] is set,
 * the first option is "follow the global default", reported as null.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UserAgentSheet(
    title: String,
    selected: UserAgentMode?,
    onSelect: (UserAgentMode?) -> Unit,
    onDismiss: () -> Unit,
    followGlobalLabel: String? = null,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = Dimens.spaceLg, end = Dimens.spaceLg, bottom = Dimens.spaceSm),
        )
        Column(modifier = Modifier.padding(horizontal = Dimens.spaceMd)) {
            if (followGlobalLabel != null) {
                UserAgentRow(followGlobalLabel, selected == null) { onSelect(null); onDismiss() }
            }
            UserAgentMode.entries.forEach { mode ->
                UserAgentRow(mode.label, selected == mode) { onSelect(mode); onDismiss() }
            }
        }
        Spacer(Modifier.height(Dimens.spaceXl))
    }
}

@Composable
private fun UserAgentRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Dimens.cornerLg))
            .clickable(onClick = onClick)
            .padding(horizontal = Dimens.spaceMd, vertical = Dimens.spaceXxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(Modifier.width(Dimens.spaceSm))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
