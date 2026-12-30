package io.shellify.app.presentation.settings.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.model.WebApp
import io.shellify.app.presentation.components.ConfirmDialog
import io.shellify.app.presentation.settings.AppSettingsUiState
import io.shellify.app.presentation.settings.AppSettingsViewModel
import io.shellify.app.presentation.settings.ProxyForm
import io.shellify.app.presentation.theme.Dimens
import io.shellify.core.ui.R

@Composable
internal fun ProxyRow(app: WebApp, onEdit: () -> Unit, onTurnOff: () -> Unit) {
    val proxy = app.customProxy
    val isGecko = app.engineType == EngineType.GECKOVIEW
    ListItem(
        leadingContent = { Icon(Icons.Default.VpnKey, null) },
        headlineContent = { Text(stringResource(R.string.settings_proxy_enable), style = MaterialTheme.typography.bodyMedium) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.spaceXs)) {
                when {
                    proxy != null -> SupportingText("${proxy.type.label()} · ${proxy.address}")
                    isGecko -> SupportingText(stringResource(R.string.settings_proxy_enable_desc))
                    else -> SupportingText(stringResource(R.string.settings_tor_requires_gecko))
                }
                if (proxy != null && !isGecko) SupportingText(stringResource(R.string.settings_proxy_requires_gecko))
            }
        },
        trailingContent = {
            Switch(
                checked = proxy != null,
                // A proxy that is set can always be turned off, whatever engine was picked since.
                enabled = isGecko || proxy != null,
                onCheckedChange = { isOn -> if (isOn) onEdit() else onTurnOff() },
            )
        },
        modifier = Modifier.clickable(
            enabled = proxy != null,
            onClickLabel = stringResource(R.string.settings_proxy_edit_cd),
            onClick = onEdit,
        ),
    )
}

@Composable
internal fun ProxyDialogs(state: AppSettingsUiState, viewModel: AppSettingsViewModel) {
    state.proxyForm?.let {
        ProxyDialog(form = it, onChange = viewModel::setProxyForm, onSave = viewModel::saveProxy, onDismiss = viewModel::dismissProxyForm)
    }
    if (state.showProxyOffDialog) {
        ConfirmDialog(
            title = stringResource(R.string.settings_proxy_off_title),
            body = stringResource(R.string.settings_proxy_off_body),
            confirmLabel = stringResource(R.string.settings_proxy_off_confirm),
            onConfirm = viewModel::removeProxy,
            onDismiss = viewModel::dismissProxyOffDialog,
            icon = Icons.Default.VpnKey,
            isDestructive = true,
        )
    }
}

@Composable
private fun ProxyDialog(form: ProxyForm, onChange: (ProxyForm) -> Unit, onSave: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.VpnKey, null) },
        title = { Text(stringResource(R.string.settings_proxy_dialog_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Dimens.spaceSm),
            ) {
                TypeButtons(form.type) { onChange(form.copy(type = it)) }
                AddressFields(form, onChange)
                if (form.hasLogin) LoginFields(form, onChange)
                SupportingText(
                    stringResource(if (form.hasLogin) R.string.settings_proxy_http_note else R.string.settings_proxy_socks5_note),
                )
                SupportingText(stringResource(R.string.settings_proxy_note))
            }
        },
        confirmButton = { TextButton(onClick = onSave) { Text(stringResource(R.string.common_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

@Composable
private fun TypeButtons(selected: ProxyType, onSelect: (ProxyType) -> Unit) {
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        ProxyType.entries.forEachIndexed { index, type ->
            SegmentedButton(
                selected = type == selected,
                onClick = { onSelect(type) },
                shape = SegmentedButtonDefaults.itemShape(index, ProxyType.entries.size),
            ) { Text(type.label()) }
        }
    }
}

@Composable
private fun AddressFields(form: ProxyForm, onChange: (ProxyForm) -> Unit) {
    val hasHostError = form.showErrors && !form.isHostValid
    val hasPortError = form.showErrors && !form.isPortValid
    OutlinedTextField(
        value = form.host,
        onValueChange = { onChange(form.copy(host = it)) },
        label = { Text(stringResource(R.string.settings_proxy_host)) },
        singleLine = true,
        isError = hasHostError,
        supportingText = if (hasHostError) ({ Text(stringResource(R.string.settings_proxy_host_error)) }) else null,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = form.port,
        onValueChange = { onChange(form.copy(port = it)) },
        label = { Text(stringResource(R.string.settings_proxy_port)) },
        singleLine = true,
        isError = hasPortError,
        supportingText = if (hasPortError) ({ Text(stringResource(R.string.settings_proxy_port_error)) }) else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun LoginFields(form: ProxyForm, onChange: (ProxyForm) -> Unit) {
    var isPasswordVisible by remember { mutableStateOf(false) }
    val usernameError = when (form.usernameError.takeIf { form.showErrors }) {
        ProxyForm.UsernameError.MISSING -> R.string.settings_proxy_username_missing
        ProxyForm.UsernameError.COLON -> R.string.settings_proxy_username_colon
        null -> null
    }
    OutlinedTextField(
        value = form.username,
        onValueChange = { onChange(form.copy(username = it)) },
        label = { Text(stringResource(R.string.settings_proxy_username)) },
        singleLine = true,
        isError = usernameError != null,
        supportingText = usernameError?.let { { Text(stringResource(it)) } },
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = form.password,
        onValueChange = { onChange(form.copy(password = it)) },
        label = { Text(stringResource(R.string.settings_proxy_password)) },
        singleLine = true,
        visualTransformation = if (isPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { isPasswordVisible = !isPasswordVisible }) {
                Icon(
                    if (isPasswordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    stringResource(if (isPasswordVisible) R.string.settings_proxy_password_hide else R.string.settings_proxy_password_show),
                )
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ProxyType.label(): String = stringResource(
    when (this) {
        ProxyType.SOCKS5 -> R.string.settings_proxy_type_socks5
        ProxyType.HTTP -> R.string.settings_proxy_type_http
    },
)

@Composable
internal fun SupportingText(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
