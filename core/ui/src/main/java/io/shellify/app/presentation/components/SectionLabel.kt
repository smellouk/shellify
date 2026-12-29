package io.shellify.app.presentation.components

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.shellify.app.presentation.theme.Dimens

@Composable
fun SectionLabel(text: String) =
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        letterSpacing = Dimens.letterSpacingCaps,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(
            top = Dimens.space10,
            bottom = 0.dp,
            start = Dimens.spaceXxs,
            end = Dimens.spaceXxs
        ),
    )
