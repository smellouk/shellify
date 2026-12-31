package io.shellify.app.presentation.webview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import io.shellify.app.core.engine.PagePrompt
import io.shellify.app.presentation.theme.Dimens
import io.shellify.core.ui.R

private const val DISABLED_ALPHA = 0.38f

/** The options of a list on the page. A pick closes it, unless several are allowed: then the user confirms. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PageChoiceSheet(prompt: PagePrompt.Choice, onAnswer: (List<String>) -> Unit, onDismiss: () -> Unit) {
    val options = remember { prompt.entries.filterIsInstance<PagePrompt.Choice.Option>() }
    var chosen by remember { mutableStateOf(options.filter { it.isSelected }.map { it.id }.toSet()) }
    // Opens at the current option, with the one before it still in view.
    val listState = rememberLazyListState(
        (prompt.entries.indexOfFirst { it is PagePrompt.Choice.Option && it.isSelected } - 1).coerceAtLeast(0),
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // Half open, the buttons below a long list would be out of sight.
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = prompt.isMultiple),
    ) {
        Text(
            prompt.title?.takeIf { it.isNotBlank() } ?: stringResource(R.string.page_prompt_choice_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = Dimens.spaceLg, end = Dimens.spaceLg, bottom = Dimens.spaceSm),
        )
        LazyColumn(modifier = Modifier.weight(1f, fill = false).padding(horizontal = Dimens.spaceMd), state = listState) {
            itemsIndexed(prompt.entries) { _, entry ->
                when (entry) {
                    is PagePrompt.Choice.Group -> GroupLabel(entry.label)
                    PagePrompt.Choice.Separator -> HorizontalDivider(Modifier.padding(Dimens.spaceSm))
                    is PagePrompt.Choice.Option -> OptionRow(prompt, entry, isChosen = entry.id in chosen) {
                        if (prompt.isMultiple) {
                            chosen = if (entry.id in chosen) chosen - entry.id else chosen + entry.id
                        } else {
                            onAnswer(listOf(entry.id))
                        }
                    }
                }
            }
        }
        if (prompt.isMultiple) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.spaceLg),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
                TextButton(onClick = { onAnswer(options.map { it.id }.filter { it in chosen }) }) {
                    Text(stringResource(R.string.common_ok))
                }
            }
        }
        Spacer(Modifier.height(Dimens.spaceXl))
    }
}

@Composable
private fun GroupLabel(label: String) {
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(start = Dimens.spaceMd, top = Dimens.spaceMd, end = Dimens.spaceMd, bottom = Dimens.spaceXxs)
            .semantics { heading() },
    )
}

@Composable
private fun OptionRow(
    prompt: PagePrompt.Choice,
    option: PagePrompt.Choice.Option,
    isChosen: Boolean,
    onClick: () -> Unit,
) {
    val shape = Modifier.fillMaxWidth().clip(RoundedCornerShape(Dimens.cornerLg))
    val touch = when {
        prompt.isMultiple -> shape.toggleable(isChosen, option.isEnabled, Role.Checkbox) { onClick() }
        prompt.isMenu -> shape.selectable(selected = false, enabled = option.isEnabled, role = Role.Button, onClick = onClick)
        else -> shape.selectable(isChosen, option.isEnabled, Role.RadioButton, onClick = onClick)
    }
    Row(
        modifier = touch
            .heightIn(min = Dimens.sizeApp)
            .padding(
                start = if (option.isInGroup) Dimens.spaceXl else Dimens.spaceMd,
                top = Dimens.spaceSm,
                end = Dimens.spaceMd,
                bottom = Dimens.spaceSm,
            )
            .alpha(if (option.isEnabled) 1f else DISABLED_ALPHA),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The row takes the touches, so that a screen reader has one thing to read.
        when {
            prompt.isMultiple -> Checkbox(isChosen, onCheckedChange = null)
            !prompt.isMenu -> RadioButton(isChosen, onClick = null)
        }
        if (!prompt.isMenu) Spacer(Modifier.width(Dimens.spaceMd))
        Text(option.label, style = MaterialTheme.typography.bodyLarge)
    }
}
