package io.shellify.app.presentation.shortcut

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Shortcut
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import io.shellify.app.domain.model.WebApp
import io.shellify.app.presentation.components.AppIcon
import io.shellify.app.presentation.components.EmptyStateIllustration
import io.shellify.app.presentation.theme.Dimens
import io.shellify.core.ui.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateShortcutScreen(
    state: CreateShortcutUiState,
    onAppPicked: (WebApp) -> Unit,
    onClose: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.create_shortcut_title)) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.common_cancel))
                    }
                },
            )
        },
    ) { padding ->
        when {
            state.isLoading -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }

            state.apps.isEmpty() -> NoApps(Modifier.padding(padding))

            else -> AppList(state, onAppPicked, padding)
        }
    }
}

@Composable
private fun AppList(state: CreateShortcutUiState, onAppPicked: (WebApp) -> Unit, padding: PaddingValues) {
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = padding) {
        if (state.hasFailed) {
            item {
                Text(
                    stringResource(R.string.create_shortcut_failed),
                    modifier = Modifier.padding(horizontal = Dimens.spaceLg, vertical = Dimens.spaceSm),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        items(state.apps, key = { it.id }) { app ->
            ListItem(
                modifier = Modifier.clickable(enabled = !state.isCreating) { onAppPicked(app) },
                leadingContent = {
                    Box(
                        modifier = Modifier
                            .size(Dimens.sizeCard)
                            .clip(RoundedCornerShape(Dimens.cornerLg))
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)),
                        contentAlignment = Alignment.Center,
                    ) { AppIcon(app = app, modifier = Modifier.size(Dimens.sizeApp)) }
                },
                headlineContent = { Text(app.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = {
                    Text(
                        app.url.removePrefix("https://").removePrefix("http://"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            )
        }
    }
}

@Composable
private fun NoApps(modifier: Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = Dimens.size4xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dimens.spaceSm, Alignment.CenterVertically),
    ) {
        EmptyStateIllustration(centerIcon = Icons.AutoMirrored.Filled.Shortcut)
        Text(
            stringResource(R.string.create_shortcut_empty_title),
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Text(
            stringResource(R.string.create_shortcut_empty_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
