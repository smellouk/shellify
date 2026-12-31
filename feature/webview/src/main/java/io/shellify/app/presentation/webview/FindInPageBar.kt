package io.shellify.app.presentation.webview

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import io.shellify.app.core.engine.FindInPageResult
import io.shellify.app.presentation.theme.Dimens
import io.shellify.core.ui.R
import kotlinx.coroutines.flow.first

/** Search field, match count, previous, next and close, in one row above the page. */
@Composable
fun FindInPageBar(
    state: FindInPage,
    onQueryChanged: (String) -> Unit,
    onNext: (isForward: Boolean) -> Unit,
    onClose: () -> Unit,
) {
    // The field needs its text back in the same frame, which the ViewModel's flow does not promise.
    // Not rememberSaveable: what is searched in a private session must not reach the saved instance state.
    var text by remember { mutableStateOf(state.query) }
    val hasMatches = (state.result?.total ?: 0) > 0
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    ShowKeyboardOnce(focusRequester)

    Surface(modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceVariant) {
        Column {
            Row(
                modifier = Modifier.padding(horizontal = Dimens.spaceSm, vertical = Dimens.spaceXxs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PrivateTextInput {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it; onQueryChanged(it) },
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(focusRequester),
                        placeholder = { Text(stringResource(R.string.webview_find_in_page)) },
                        trailingIcon = state.result?.let { { MatchCount(it) } },
                        singleLine = true,
                        shape = RoundedCornerShape(Dimens.cornerMd),
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                        ),
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); onNext(true) }),
                    )
                }
                IconButton(onClick = { onNext(false) }, enabled = hasMatches) {
                    Icon(Icons.Default.KeyboardArrowUp, stringResource(R.string.webview_find_previous))
                }
                IconButton(onClick = { onNext(true) }, enabled = hasMatches) {
                    Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.webview_find_next))
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, stringResource(R.string.webview_find_close))
                }
            }
            HorizontalDivider()
        }
    }
}

/** The bar opens from a sheet with a window of its own, and Android shows no keyboard until that is gone. */
@Composable
private fun ShowKeyboardOnce(focusRequester: FocusRequester) {
    val windowInfo = LocalWindowInfo.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        snapshotFlow { windowInfo.isWindowFocused }.first { it }
        focusRequester.requestFocus()
        keyboard?.show()
    }
    DisposableEffect(Unit) { onDispose { keyboard?.hide() } }
}

@Composable
private fun MatchCount(result: FindInPageResult) {
    val spoken = when {
        result.total == 0 -> stringResource(R.string.webview_find_no_results)
        result.hasMore -> stringResource(R.string.webview_find_count_more_spoken, result.current, result.total)
        else -> stringResource(R.string.webview_find_count_spoken, result.current, result.total)
    }
    val shown = when {
        result.total == 0 -> spoken
        result.hasMore -> stringResource(R.string.webview_find_count_more, result.current, result.total)
        else -> stringResource(R.string.webview_find_count, result.current, result.total)
    }
    Text(
        text = shown,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        modifier = Modifier
            .padding(horizontal = Dimens.spaceMd)
            .semantics {
                contentDescription = spoken
                liveRegion = LiveRegionMode.Polite
            },
    )
}
