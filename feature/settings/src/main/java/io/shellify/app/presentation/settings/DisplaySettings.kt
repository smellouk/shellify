package io.shellify.app.presentation.settings

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import io.shellify.app.domain.model.DEFAULT_TEXT_SIZE_PERCENT
import io.shellify.app.domain.model.PageTheme
import io.shellify.app.domain.model.TEXT_SIZE_CHOICES
import io.shellify.app.domain.model.WebApp
import io.shellify.app.presentation.components.SurfaceCard
import io.shellify.core.ui.R

@get:StringRes
private val PageTheme.labelRes: Int
    get() = when (this) {
        PageTheme.AUTO -> R.string.settings_page_theme_auto
        PageTheme.LIGHT -> R.string.settings_page_theme_light
        PageTheme.DARK -> R.string.settings_page_theme_dark
    }

@Composable
private fun textSizeLabel(percent: Int): String =
    stringResource(if (percent == DEFAULT_TEXT_SIZE_PERCENT) R.string.settings_text_size_default else R.string.settings_text_size_percent, percent)

/** How the pages of [app] look. */
@Composable
internal fun DisplayCard(app: WebApp, onTextSize: (Int) -> Unit, onPageTheme: (PageTheme) -> Unit) {
    var showTextSizes by remember { mutableStateOf(false) }
    var showThemes by remember { mutableStateOf(false) }

    SurfaceCard {
        ChangeListItem(
            stringResource(R.string.settings_text_size),
            textSizeLabel(app.textSizePercent),
            Icons.Default.FormatSize,
        ) { showTextSizes = true }
        CardDivider()
        ChangeListItem(
            stringResource(R.string.settings_page_theme),
            stringResource(app.pageTheme.labelRes),
            Icons.Default.DarkMode,
        ) { showThemes = true }
    }

    if (showTextSizes) {
        ChoiceSheet(
            title = stringResource(R.string.settings_text_size),
            hint = stringResource(R.string.settings_text_size_hint),
            choices = TEXT_SIZE_CHOICES.map { it to textSizeLabel(it) },
            selected = app.textSizePercent,
            onSelect = onTextSize,
            onDismiss = { showTextSizes = false },
        )
    }
    if (showThemes) {
        ChoiceSheet(
            title = stringResource(R.string.settings_page_theme),
            hint = stringResource(R.string.settings_page_theme_hint),
            choices = PageTheme.entries.map { it to stringResource(it.labelRes) },
            selected = app.pageTheme,
            onSelect = onPageTheme,
            onDismiss = { showThemes = false },
        )
    }
}

@Composable
private fun ChangeListItem(label: String, value: String, icon: ImageVector, onChange: () -> Unit) = ListItem(
    headlineContent = { Text(label, style = MaterialTheme.typography.bodyMedium) },
    supportingContent = { Text(value) },
    leadingContent = { Icon(icon, null) },
    trailingContent = { TextButton(onClick = onChange) { Text(stringResource(R.string.common_change)) } },
)
