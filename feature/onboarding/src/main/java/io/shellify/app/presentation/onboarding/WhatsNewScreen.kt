package io.shellify.app.presentation.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VpnLock
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import io.shellify.app.core.theme.ThemeManager
import io.shellify.app.presentation.theme.Dimens
import io.shellify.core.ui.R

/** Shows what is new since [seenVersion], the version of the news the user has last seen. */
@Composable
fun WhatsNewScreen(seenVersion: Int, onDismissed: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.spaceLg, vertical = Dimens.spaceLg),
            verticalArrangement = Arrangement.spacedBy(Dimens.spaceMd),
        ) {
            // Hero
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(Dimens.spaceXxl),
            )

            Text(
                stringResource(R.string.whats_new_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                stringResource(R.string.whats_new_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(Dimens.spaceXxs))

            // First, because the button is always visible and many people never scroll.
            val hasSeen150 = seenVersion >= ThemeManager.WHATS_NEW_VERSION_1_5_0
            EntryCard(stringResource(R.string.whats_new_changed_heading)) {
                if (!hasSeen150) ChangedBehaviorOf150()
                FeatureRow(
                    icon = Icons.Rounded.Shield,
                    title = stringResource(R.string.whats_new_changed_tor_privacy_title),
                    body = stringResource(R.string.whats_new_changed_tor_privacy_body),
                )
            }
            if (!hasSeen150) {
                Spacer(Modifier.height(Dimens.spaceXxs))
                NewFeaturesOf150()
            }
        }

        HorizontalDivider()

        Button(
            onClick = onDismissed,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Dimens.spaceLg, vertical = Dimens.spaceMd),
        ) {
            Text(stringResource(R.string.whats_new_got_it))
        }
    }
}

@Composable
private fun ChangedBehaviorOf150() {
    FeatureRow(
        icon = Icons.Rounded.History,
        title = stringResource(R.string.whats_new_changed_backup_title),
        body = stringResource(R.string.whats_new_changed_backup_body),
    )
    FeatureRow(
        icon = Icons.Rounded.Schedule,
        title = stringResource(R.string.whats_new_changed_schedule_title),
        body = stringResource(R.string.whats_new_changed_schedule_body),
    )
    FeatureRow(
        icon = Icons.Rounded.Block,
        title = stringResource(R.string.whats_new_changed_ad_blocking_title),
        body = stringResource(R.string.whats_new_changed_ad_blocking_body),
    )
    FeatureRow(
        icon = Icons.Rounded.Public,
        title = stringResource(R.string.whats_new_changed_user_agent_title),
        body = stringResource(R.string.whats_new_changed_user_agent_body),
    )
    FeatureRow(
        icon = Icons.Rounded.VpnLock,
        title = stringResource(R.string.whats_new_changed_tor_title),
        body = stringResource(R.string.whats_new_changed_tor_body),
    )
}

@Composable
private fun NewFeaturesOf150() {
    EntryCard(stringResource(R.string.whats_new_features_heading)) {
        FeatureRow(
            icon = Icons.Rounded.Group,
            title = stringResource(R.string.whats_new_shared_sign_in_title),
            body = stringResource(R.string.whats_new_shared_sign_in_body),
        )
        FeatureRow(
            icon = Icons.Rounded.Download,
            title = stringResource(R.string.whats_new_downloads_title),
            body = stringResource(R.string.whats_new_downloads_body),
        )
        FeatureRow(
            icon = Icons.Rounded.Key,
            title = stringResource(R.string.whats_new_passkeys_title),
            body = stringResource(R.string.whats_new_passkeys_body),
        )
        FeatureRow(
            icon = Icons.Rounded.Block,
            title = stringResource(R.string.whats_new_ad_blocker_title),
            body = stringResource(R.string.whats_new_ad_blocker_body),
        )
        FeatureRow(
            icon = Icons.Rounded.Backup,
            title = stringResource(R.string.whats_new_backup_title),
            body = stringResource(R.string.whats_new_backup_body),
        )
        FeatureRow(
            icon = Icons.Rounded.Build,
            title = stringResource(R.string.whats_new_repair_title),
            body = stringResource(R.string.whats_new_repair_body),
        )
        FeatureRow(
            icon = Icons.Rounded.Link,
            title = stringResource(R.string.whats_new_links_title),
            body = stringResource(R.string.whats_new_links_body),
        )
        FeatureRow(
            icon = Icons.Rounded.Badge,
            title = stringResource(R.string.whats_new_certificates_title),
            body = stringResource(R.string.whats_new_certificates_body),
        )
        FeatureRow(
            icon = Icons.Rounded.VpnLock,
            title = stringResource(R.string.whats_new_tor_title),
            body = stringResource(R.string.whats_new_tor_body),
        )
    }
}

@Composable
private fun EntryCard(title: String, entries: @Composable ColumnScope.() -> Unit) {
    Text(
        title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.semantics { heading() },
    )
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Dimens.spaceMd),
            verticalArrangement = Arrangement.spacedBy(Dimens.spaceMd),
            content = entries,
        )
    }
}

@Composable
private fun FeatureRow(icon: ImageVector, title: String, body: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(Dimens.spaceMd),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(Dimens.spaceLg + Dimens.spaceXxs),
        )
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.spaceXxs)) {
            Text(
                title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
