package io.shellify.app.core.engine

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.webkit.WebView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import org.mozilla.geckoview.GeckoPreferenceController

/**
 * Turns WebAuthn (passkeys) on for the engines, but only where a request can reach a provider.
 *
 * Both engines hand passkey requests to Android's Credential Manager (Android 14+) together with the
 * page's origin, which needs the CREDENTIAL_MANAGER_SET_ORIGIN permission of the app manifest.
 * Without Credential Manager they fall back to Google Play services, which only serves browsers that
 * Google has allowlisted. There, pages must see "not supported" and offer another sign-in method.
 */
object PasskeySupport {

    /** Gecko pref that exposes `PublicKeyCredential` to pages. */
    internal const val GECKO_WEBAUTHN_PREF = "security.webauth.webauthn"

    fun isAvailable(context: Context): Boolean = isAvailable(context.packageManager, Build.VERSION.SDK_INT)

    // Some vendors ship Android 14+ without Credential Manager, so the version alone is not enough.
    @SuppressLint("InlinedApi") // FEATURE_CREDENTIALS is only read after the version check.
    internal fun isAvailable(packageManager: PackageManager, sdkInt: Int): Boolean =
        sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_CREDENTIALS)

    @SuppressLint("WrongConstant") // webkit 1.12 leaves WEB_AUTHENTICATION out of its own list of allowed values.
    fun configure(webView: WebView, isAvailable: Boolean = isAvailable(webView.context)) {
        if (!isAvailable || !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_AUTHENTICATION)) return
        // FOR_APP would only serve sites that name this app in their Digital Asset Links file.
        WebSettingsCompat.setWebAuthenticationSupport(
            webView.settings,
            WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_BROWSER,
        )
    }

    /**
     * Gecko exposes WebAuthn by default, and its Play services fallback never answers a sign-in that
     * Google refuses: the page would wait forever. Call right after the runtime is created.
     */
    fun configureGecko(isAvailable: Boolean) {
        if (isAvailable) return
        // Default branch: it is not saved in the profile, so an Android upgrade brings passkeys back.
        GeckoPreferenceController.setGeckoPref(
            GECKO_WEBAUTHN_PREF,
            false,
            GeckoPreferenceController.PREF_BRANCH_DEFAULT,
        )
    }
}
