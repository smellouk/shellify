package io.shellify.app.presentation.webview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import io.shellify.app.core.engine.PagePrompt
import io.shellify.app.presentation.components.ColorPickerDialog
import io.shellify.app.presentation.theme.Dimens
import io.shellify.core.ui.R
import java.util.Locale

/** Shows [prompt] and gives the page its answer. [onDone] follows every answer, also when the user closes it. */
@Composable
fun PagePromptDialog(prompt: PagePrompt<*>, onDone: () -> Unit) {
    val dismiss = { prompt.dismiss(); onDone() }
    when (prompt) {
        is PagePrompt.Message -> MessageDialog(prompt, dismiss)
        is PagePrompt.Confirm -> ConfirmPromptDialog(prompt, onAnswer = { prompt.answer(it); onDone() }, onDismiss = dismiss)
        is PagePrompt.Input -> InputDialog(prompt, onAnswer = { prompt.answer(it); onDone() }, onDismiss = dismiss)
        is PagePrompt.Choice -> PageChoiceSheet(prompt, onAnswer = { prompt.answer(it); onDone() }, onDismiss = dismiss)
        is PagePrompt.DateTime -> PageDateTimeDialog(prompt, onAnswer = { prompt.answer(it); onDone() }, onDismiss = dismiss)
        is PagePrompt.Color -> PageColorDialog(prompt, onAnswer = prompt::answer, onDismiss = dismiss)
    }
}

@Composable
private fun MessageDialog(prompt: PagePrompt.Message, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = titleOf(prompt),
        text = { ScrollingText(prompt.message) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_ok)) } },
    )
}

@Composable
private fun ConfirmPromptDialog(prompt: PagePrompt.Confirm, onAnswer: (Boolean) -> Unit, onDismiss: () -> Unit) {
    val texts = when (prompt.question) {
        PagePrompt.Confirm.Question.FROM_PAGE -> null
        PagePrompt.Confirm.Question.LEAVE_PAGE -> ConfirmTexts(
            title = R.string.page_prompt_leave_title,
            text = R.string.page_prompt_leave_text,
            yes = R.string.page_prompt_leave,
            no = R.string.page_prompt_stay,
        )
        PagePrompt.Confirm.Question.SEND_FORM_AGAIN -> ConfirmTexts(
            title = R.string.page_prompt_send_again_title,
            text = R.string.page_prompt_send_again_text,
            yes = R.string.page_prompt_send_again,
            no = R.string.common_cancel,
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = if (texts == null) titleOf(prompt) else ({ Text(stringResource(texts.title)) }),
        text = { ScrollingText(if (texts == null) prompt.message else stringResource(texts.text)) },
        confirmButton = {
            TextButton(onClick = { onAnswer(true) }) { Text(stringResource(texts?.yes ?: R.string.common_ok)) }
        },
        dismissButton = {
            TextButton(onClick = { onAnswer(false) }) { Text(stringResource(texts?.no ?: R.string.common_cancel)) }
        },
    )
}

private class ConfirmTexts(val title: Int, val text: Int, val yes: Int, val no: Int)

@Composable
private fun InputDialog(prompt: PagePrompt.Input, onAnswer: (String) -> Unit, onDismiss: () -> Unit) {
    // Not rememberSaveable: what is typed into a private session must not reach the saved instance state.
    var text by remember { mutableStateOf(prompt.value) }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = titleOf(prompt),
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.spaceMd)) {
                if (prompt.message.isNotEmpty()) ScrollingText(prompt.message, Modifier.weight(1f, fill = false))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onAnswer(text) }),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onAnswer(text) }) { Text(stringResource(R.string.common_ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

@Composable
private fun PageColorDialog(prompt: PagePrompt.Color, onAnswer: (String) -> Unit, onDismiss: () -> Unit) {
    val current = prompt.value.uppercase(Locale.ROOT).ifEmpty { null }
    // Pages compare the text, and browsers always give them small letters. The picker closes itself after a pick.
    val onPick = { color: String -> onAnswer(color.lowercase(Locale.ROOT)) }
    val title = stringResource(R.string.page_prompt_color_title)
    if (prompt.suggestions.isEmpty()) {
        ColorPickerDialog(current, onPick, onDismiss, title)
    } else {
        ColorPickerDialog(current, onPick, onDismiss, title, prompt.suggestions)
    }
}

@Composable
private fun ScrollingText(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.verticalScroll(rememberScrollState()))
}

private fun titleOf(prompt: PagePrompt<*>): (@Composable () -> Unit)? = prompt.title?.takeIf { it.isNotBlank() }?.let { { Text(it) } }
