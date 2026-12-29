package io.shellify.app.presentation.webview

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import io.shellify.app.presentation.theme.Dimens
import io.shellify.core.ui.R

/** Share, copy and open-link actions shown side by side at the top of the control center. */
@Composable
internal fun LinkActionsRow(
    onShareLink: () -> Unit,
    onCopyLink: () -> Unit,
    onOpenLink: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Dimens.spaceLg),
        horizontalArrangement = Arrangement.spacedBy(Dimens.spaceSm),
    ) {
        LinkAction(Icons.Default.Share, stringResource(R.string.webview_share), onShareLink, Modifier.weight(1f))
        LinkAction(Icons.Default.ContentCopy, stringResource(R.string.webview_link_copy), onCopyLink, Modifier.weight(1f))
        LinkAction(Icons.Default.Link, stringResource(R.string.webview_link_open), onOpenLink, Modifier.weight(1f))
    }
}

@Composable
private fun LinkAction(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(Dimens.cornerLg))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = Dimens.spaceMd),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dimens.spaceXxs),
    ) {
        Icon(icon, contentDescription = null)
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
    }
}

/** Asks for an address and loads it in the current web app. */
@Composable
fun OpenLinkDialog(
    error: OpenLinkError?,
    onTextChanged: () -> Unit,
    onOpen: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    // Not rememberSaveable: the address of a private session must not reach the saved instance state.
    var text by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.webview_link_dialog_title)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it; onTextChanged() },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester),
                label = { Text(stringResource(R.string.webview_link_dialog_label)) },
                supportingText = error?.let { { Text(stringResource(it.messageRes())) } },
                isError = error != null,
                singleLine = true,
                // Addresses read left to right in every language.
                textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Go,
                ),
                keyboardActions = KeyboardActions(onGo = { onOpen(text) }),
            )
        },
        confirmButton = {
            TextButton(onClick = { onOpen(text) }, enabled = text.isNotBlank()) {
                Text(stringResource(R.string.webview_link_dialog_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        },
    )
}

private fun OpenLinkError.messageRes(): Int = when (this) {
    OpenLinkError.INVALID -> R.string.error_invalid_url
    OpenLinkError.UNSUPPORTED_SCHEME -> R.string.webview_link_error_scheme
    OpenLinkError.TOR_NOT_READY -> R.string.webview_link_error_tor
}
