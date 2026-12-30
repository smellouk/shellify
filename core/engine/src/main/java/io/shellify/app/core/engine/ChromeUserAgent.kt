package io.shellify.app.core.engine

import android.webkit.WebSettings
import android.webkit.WebView
import io.shellify.app.domain.model.UserAgentMode

private val CHROME_MAJOR = Regex("""\bChrome/(\d+)""")

// Android 8 came with it. A lower number is the version scheme of another vendor's WebView.
private const val OLDEST_CHROME_VERSION = 58

/**
 * What a System WebView sends for this mode, given its [ownUserAgent]. That one is never sent itself: its "; wv" marker
 * makes Google refuse to sign in, and it names the device model. So [UserAgentMode.DEFAULT] is Chrome in the same version.
 */
internal fun UserAgentMode.forSystemWebView(ownUserAgent: String?): String? {
    val version = ownUserAgent?.let(CHROME_MAJOR::find)?.groupValues?.get(1)?.toIntOrNull()
    val mode = if (this == UserAgentMode.DEFAULT && version != null) UserAgentMode.CHROME_MOBILE else this
    return mode.uaString(version)
}

/** Sets [mode]; null restores the WebView's own user agent. */
internal fun WebView.applyUserAgent(mode: UserAgentMode) {
    // Not from these settings, which may already hold an earlier choice.
    settings.userAgentString = mode.forSystemWebView(WebSettings.getDefaultUserAgent(context))
}

/**
 * Major version of the installed WebView, for everything that names Chrome without being a WebView. Asking a WebView
 * for its user agent would load Chromium only for that.
 */
fun installedChromeVersion(): Int? =
    runCatching { WebView.getCurrentWebViewPackage()?.versionName }.getOrNull()
        ?.substringBefore('.')?.toIntOrNull()?.takeIf { it >= OLDEST_CHROME_VERSION }
