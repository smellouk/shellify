package io.shellify.app.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.shellify.app.presentation.theme.Dimens
import io.shellify.core.ui.R
import android.graphics.Color as AndroidColor

private const val HEX_DIGITS = 6

private val PRESET_COLORS = listOf(
    "#F44336", "#E91E63", "#9C27B0", "#673AB7",
    "#3F51B5", "#2196F3", "#03A9F4", "#00BCD4",
    "#009688", "#4CAF50", "#8BC34A", "#CDDC39",
    "#FFEB3B", "#FFC107", "#FF9800", "#FF5722",
    "#795548", "#9E9E9E", "#607D8B", "#000000",
    "#FFFFFF", "#1976D2", "#388E3C", "#D32F2F",
)

/** Picks a color from [presets] or by its hex code. Colors are written as `#RRGGBB`. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorPickerDialog(
    current: String?,
    onColorSelected: (String) -> Unit,
    onDismiss: () -> Unit,
    title: String = stringResource(R.string.add_pick_color_title),
    presets: List<String> = PRESET_COLORS,
) {
    var selected by remember { mutableStateOf(current ?: presets.first()) }
    var hexInput by remember { mutableStateOf(current?.removePrefix("#") ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Dimens.spaceLg),
            ) {
                SelectedColor(selected)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Dimens.spaceSm),
                    verticalArrangement = Arrangement.spacedBy(Dimens.spaceSm),
                ) {
                    presets.forEach { hex ->
                        ColorDot(hex, isSelected = selected.equals(hex, ignoreCase = true)) {
                            selected = hex
                            hexInput = hex.removePrefix("#")
                        }
                    }
                }
                OutlinedTextField(
                    value = hexInput,
                    onValueChange = { raw ->
                        hexInput = raw.filter { it.isHexDigit() }.take(HEX_DIGITS).uppercase()
                        if (hexInput.length == HEX_DIGITS) selected = "#$hexInput"
                    },
                    label = { Text(stringResource(R.string.add_hex_color)) },
                    prefix = { Text("#") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(Dimens.cornerMd),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onColorSelected(selected); onDismiss() }) { Text(stringResource(R.string.common_ok)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        },
    )
}

@Composable
private fun SelectedColor(hex: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.spaceMd),
    ) {
        Box(
            modifier = Modifier
                .size(Dimens.sizeApp)
                .clip(RoundedCornerShape(Dimens.cornerLg))
                .background(hex.toColor() ?: MaterialTheme.colorScheme.primary)
                .border(
                    Dimens.borderDefault,
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                    RoundedCornerShape(Dimens.cornerLg),
                ),
        )
        Text(hex, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ColorDot(hex: String, isSelected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(Dimens.size5xl)
            .clip(CircleShape)
            .background(hex.toColor() ?: Color.Gray)
            .border(
                if (isSelected) Dimens.borderSelected else Dimens.borderHair,
                if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                CircleShape,
            )
            .selectable(selected = isSelected, onClick = onClick)
            .semantics { contentDescription = hex },
    )
}

private fun Char.isHexDigit() = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

private fun String.toColor(): Color? = runCatching { Color(AndroidColor.parseColor(this)) }.getOrNull()
