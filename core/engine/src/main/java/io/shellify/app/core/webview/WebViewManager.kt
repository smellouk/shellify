package io.shellify.app.core.webview

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import io.shellify.app.core.engine.PasskeySupport
import io.shellify.app.domain.model.UserAgentMode

/**
 * Configures a WebView instance for hosting a web app.
 * Inspired by AppForge's WebViewManager.
 */
object WebViewManager {

    @SuppressLint("SetJavaScriptEnabled")
    fun configure(webView: WebView, userAgent: UserAgentMode) {
        WebView.setWebContentsDebuggingEnabled(false)
        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = WebSettings.LOAD_DEFAULT
            mediaPlaybackRequiresUserGesture = false
            // OAuth / "Sign in with Google" opens its consent screen in a popup via window.open().
            // Without multiple-window support the popup is silently dropped and sign-in never
            // completes; the engine handles the popup in WebChromeClient.onCreateWindow.
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            userAgentString = userAgent.uaString // null restores the WebView's own user agent
        }
        // Cookies must be explicitly enabled; third-party cookies needed for OAuth / SSO flows
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }
        PasskeySupport.configure(webView)
    }
}
