package io.shellify.app.presentation.recovery

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import io.shellify.app.presentation.components.SectionLabel
import io.shellify.app.presentation.components.SurfaceCard
import io.shellify.app.presentation.theme.Dimens

internal class ScreenButton(val label: String, val isEnabled: Boolean = true, val onClick: () -> Unit)

/** The layout of the What's New screen: icon, title and text on top, the way on at the bottom. */
@Composable
internal fun RecoveryPage(
    icon: ImageVector,
    title: String,
    subtitle: String,
    primary: ScreenButton? = null,
    secondary: ScreenButton? = null,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val background = MaterialTheme.colorScheme.background
    // The tint behind the cards of the settings.
    Surface(
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.04f).compositeOver(background),
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(Dimens.spaceLg),
                verticalArrangement = Arrangement.spacedBy(Dimens.spaceMd),
            ) {
                Icon(icon, null, Modifier.size(Dimens.spaceXxl), tint = MaterialTheme.colorScheme.primary)
                Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                content()
            }
            if (primary != null) BottomButtons(primary, secondary)
        }
    }
}

@Composable
private fun BottomButtons(primary: ScreenButton, secondary: ScreenButton?) {
    HorizontalDivider()
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.spaceLg, vertical = Dimens.spaceMd),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Button(onClick = primary.onClick, enabled = primary.isEnabled, modifier = Modifier.fillMaxWidth()) { Text(primary.label) }
        if (secondary != null) {
            TextButton(onClick = secondary.onClick, enabled = secondary.isEnabled) { Text(secondary.label) }
        }
    }
}

@Composable
internal fun RowSection(label: String, rows: List<@Composable () -> Unit>) {
    if (rows.isEmpty()) return
    SectionLabel(label)
    SurfaceCard {
        rows.forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider(modifier = Modifier.padding(horizontal = Dimens.spaceLg))
            row()
        }
    }
}

/** A row as in the settings. */
@Composable
internal fun RecoveryRow(
    icon: ImageVector,
    title: String,
    body: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    ListItem(
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
        leadingContent = {
            Box(
                modifier = Modifier
                    .size(Dimens.sizeIconContainer)
                    .clip(RoundedCornerShape(Dimens.cornerMd))
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, Modifier.size(Dimens.sizeMd), tint = MaterialTheme.colorScheme.primary)
            }
        },
        headlineContent = { Text(title, style = MaterialTheme.typography.bodyMedium) },
        supportingContent = body?.let { { Text(it) } },
        trailingContent = trailing,
    )
}
