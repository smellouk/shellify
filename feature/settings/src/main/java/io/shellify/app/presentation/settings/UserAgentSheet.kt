package io.shellify.app.presentation.settings

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.shellify.app.domain.model.UserAgentMode
import io.shellify.core.ui.R

@get:StringRes
internal val UserAgentMode.labelRes: Int
    get() = when (this) {
        UserAgentMode.DEFAULT -> R.string.ua_default
        UserAgentMode.CHROME_MOBILE -> R.string.ua_chrome_mobile
        UserAgentMode.CHROME_DESKTOP -> R.string.ua_chrome_desktop
        UserAgentMode.SAFARI_MOBILE -> R.string.ua_safari_mobile
    }

/**
 * User-agent picker shared by the global and the per-app settings. When [followGlobalLabel] is set,
 * the first option is "follow the global default", reported as null.
 */
@Composable
internal fun UserAgentSheet(
    title: String,
    selected: UserAgentMode?,
    onSelect: (UserAgentMode?) -> Unit,
    onDismiss: () -> Unit,
    followGlobalLabel: String? = null,
) = ChoiceSheet(
    title = title,
    hint = stringResource(R.string.settings_user_agent_hint),
    choices = listOfNotNull(followGlobalLabel?.let { null to it }) + UserAgentMode.entries.map { it to stringResource(it.labelRes) },
    selected = selected,
    onSelect = onSelect,
    onDismiss = onDismiss,
)
