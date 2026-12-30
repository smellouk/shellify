package io.shellify.app.core.engine

import io.shellify.app.domain.model.UserAgentMode
import org.mozilla.geckoview.GeckoSessionSettings

/**
 * Applies [mode] to a session; it takes effect with the next page load. Shared by the foreground
 * engine and the background notification session so a site sees one browser in both.
 */
fun GeckoSessionSettings.applyUserAgent(mode: UserAgentMode) {
    userAgentMode = if (mode == UserAgentMode.CHROME_DESKTOP) {
        GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
    } else {
        GeckoSessionSettings.USER_AGENT_MODE_MOBILE
    }
    userAgentOverride = mode.uaString(installedChromeVersion())
}
