package io.shellify.app.presentation.settings.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.shellify.app.domain.model.ClientCertificateChoice
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.WebApp
import io.shellify.app.presentation.theme.Dimens
import io.shellify.core.ui.R

/** Says what happens when a site asks for a client certificate, and lists the choices that are remembered. */
@Composable
internal fun ClientCertificateRows(
    app: WebApp,
    choices: List<ClientCertificateChoice>,
    onReset: (ClientCertificateChoice) -> Unit,
) {
    val hint = when {
        app.useTor -> R.string.settings_client_certificates_tor
        app.alwaysIncognito -> R.string.settings_client_certificates_incognito
        else -> R.string.settings_client_certificates_hint
    }
    val hasGeckoLimit = app.engineType == EngineType.GECKOVIEW && !app.useTor
    ListItem(
        leadingContent = { Icon(Icons.Default.Badge, null) },
        headlineContent = {
            Text(stringResource(R.string.settings_client_certificates), style = MaterialTheme.typography.bodyMedium)
        },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.spaceXs)) {
                Text(stringResource(hint), style = MaterialTheme.typography.bodySmall)
                if (hasGeckoLimit) {
                    Text(stringResource(R.string.settings_client_certificates_gecko), style = MaterialTheme.typography.bodySmall)
                }
            }
        },
    )
    choices.forEach { choice ->
        val site = choice.site()
        val resetLabel = stringResource(R.string.settings_client_certificate_reset_for, site)
        ListItem(
            modifier = Modifier.padding(start = Dimens.spaceXxl),
            headlineContent = { Text(site, style = MaterialTheme.typography.bodyMedium) },
            supportingContent = { Text(choice.alias, style = MaterialTheme.typography.bodySmall) },
            trailingContent = {
                TextButton(
                    onClick = { onReset(choice) },
                    modifier = Modifier.semantics { contentDescription = resetLabel },
                ) { Text(stringResource(R.string.settings_client_certificate_reset)) }
            },
        )
    }
}

private fun ClientCertificateChoice.site() = if (port == ClientCertificateChoice.UNKNOWN_PORT) host else "$host:$port"
