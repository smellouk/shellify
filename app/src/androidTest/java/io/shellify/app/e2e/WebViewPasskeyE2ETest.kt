package io.shellify.app.e2e

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import io.shellify.app.core.engine.GeckoViewEngine
import io.shellify.app.core.engine.PasskeySupport
import io.shellify.app.core.webview.WebViewManager
import io.shellify.app.domain.model.UserAgentMode
import io.shellify.app.presentation.webview.WebViewActivity
import io.shellify.app.presentation.webview.WebViewServiceProvider
import io.shellify.app.util.LocalTestServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Passkeys are offered to pages exactly where Android's Credential Manager can answer them.
 *
 * Completing a sign-in needs a passkey provider and a person, so that part is a manual check with the
 * Passkeys tab of docs/tools.html. The GeckoView test skips where the Gecko runtime is not installed.
 */
@RunWith(AndroidJUnit4::class)
class WebViewPasskeyE2ETest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext
    private val server = LocalTestServer { LocalTestServer.Response(PAGE.toByteArray()) }

    @After
    fun tearDown() {
        WebViewActivity.engineFactory = null
        server.close()
    }

    @Test
    @SdkSuppress(minSdkVersion = 34)
    fun credentialManagerPermissions_areGranted() {
        listOf(
            "android.permission.CREDENTIAL_MANAGER_SET_ORIGIN",
            "android.permission.CREDENTIAL_MANAGER_QUERY_CANDIDATE_CREDENTIALS",
        ).forEach { assertEquals(it, PackageManager.PERMISSION_GRANTED, context.checkSelfPermission(it)) }
    }

    @Test
    @SuppressLint("WrongConstant") // webkit 1.12 leaves WEB_AUTHENTICATION out of its own list of allowed values.
    fun systemWebView_actsAsBrowser_onlyWithCredentialManager() {
        assumeTrue("WebView without passkey support", WebViewFeature.isFeatureSupported(WebViewFeature.WEB_AUTHENTICATION))
        var mode = -1
        instrumentation.runOnMainSync {
            val webView = WebView(context)
            WebViewManager.configure(webView, UserAgentMode.CHROME_MOBILE)
            mode = WebSettingsCompat.getWebAuthenticationSupport(webView.settings)
            webView.destroy()
        }
        val expected = if (PasskeySupport.isAvailable(context)) {
            WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_BROWSER
        } else {
            WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_NONE
        }
        assertEquals(expected, mode)
    }

    @Test
    fun geckoView_offersPasskeys_onlyWithCredentialManager() {
        val provider = context.applicationContext as WebViewServiceProvider
        assumeTrue("GeckoView runtime not installed", provider.geckoEngineManager.isInstalled())
        provider.injectAndLoadGeckoView()
        WebViewActivity.engineFactory = { GeckoViewEngine(context.applicationContext, provider.geckoEngineManager) }

        // WebAuthn needs a domain name: an IP address is not a valid relying party.
        val url = server.baseUrl.replace("127.0.0.1", "localhost")
        val intent = Intent(context, WebViewActivity::class.java)
            .putExtra(WebViewActivity.EXTRA_PREVIEW_URL, url)
            .putExtra(WebViewActivity.EXTRA_PREVIEW_NAME, "Passkey Test")
        ActivityScenario.launch<WebViewActivity>(intent).use {
            val report = server.awaitRequest("POST", "/report", timeoutSeconds = 30)
            assertNotNull("The page must load and report", report)
            assertEquals(PasskeySupport.isAvailable(context).toString(), report!!.bodyText)
        }
    }

    private companion object {
        const val PAGE = "<html><body><script>" +
            "fetch('/report',{method:'POST',body:String(!!window.PublicKeyCredential)})" +
            "</script></body></html>"
    }
}
