package io.shellify.app.core.engine

import android.content.pm.PackageManager
import android.os.Build
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mozilla.geckoview.GeckoPreferenceController

class PasskeySupportTest {

    private val settings = mockk<WebSettings>()
    private val webView = mockk<WebView> { every { settings } returns this@PasskeySupportTest.settings }

    @Before
    fun setUp() {
        mockkStatic(WebViewFeature::class, WebSettingsCompat::class, GeckoPreferenceController::class)
        every { WebSettingsCompat.setWebAuthenticationSupport(any(), any()) } returns Unit
        every { GeckoPreferenceController.setGeckoPref(any(), any<Boolean>(), any()) } returns mockk()
    }

    @After
    fun tearDown() = unmockkStatic(WebViewFeature::class, WebSettingsCompat::class, GeckoPreferenceController::class)

    @Test
    fun `available on Android 14 with Credential Manager`() {
        assertTrue(PasskeySupport.isAvailable(packageManager(hasCredentials = true), Build.VERSION_CODES.UPSIDE_DOWN_CAKE))
    }

    @Test
    fun `unavailable before Android 14`() {
        assertFalse(PasskeySupport.isAvailable(packageManager(hasCredentials = true), Build.VERSION_CODES.TIRAMISU))
    }

    @Test
    fun `unavailable when the vendor removed Credential Manager`() {
        assertFalse(PasskeySupport.isAvailable(packageManager(hasCredentials = false), Build.VERSION_CODES.UPSIDE_DOWN_CAKE))
    }

    @Test
    fun `System WebView acts as a browser when passkeys are available`() {
        webViewSupportsPasskeys(true)

        PasskeySupport.configure(webView, isAvailable = true)

        verify(exactly = 1) {
            WebSettingsCompat.setWebAuthenticationSupport(settings, WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_BROWSER)
        }
    }

    @Test
    fun `System WebView stays off when passkeys are unavailable`() {
        webViewSupportsPasskeys(true)

        PasskeySupport.configure(webView, isAvailable = false)

        verify(exactly = 0) { WebSettingsCompat.setWebAuthenticationSupport(any(), any()) }
    }

    @Test
    fun `an old System WebView is left alone`() {
        webViewSupportsPasskeys(false)

        PasskeySupport.configure(webView, isAvailable = true)

        verify(exactly = 0) { WebSettingsCompat.setWebAuthenticationSupport(any(), any()) }
    }

    @Test
    fun `GeckoView keeps its default when passkeys are available`() {
        PasskeySupport.configureGecko(isAvailable = true)

        verify(exactly = 0) { GeckoPreferenceController.setGeckoPref(any(), any<Boolean>(), any()) }
    }

    @Test
    fun `GeckoView hides passkeys for this run only when they are unavailable`() {
        PasskeySupport.configureGecko(isAvailable = false)

        verify(exactly = 1) {
            GeckoPreferenceController.setGeckoPref(
                PasskeySupport.GECKO_WEBAUTHN_PREF,
                false,
                GeckoPreferenceController.PREF_BRANCH_DEFAULT,
            )
        }
    }

    private fun packageManager(hasCredentials: Boolean) = mockk<PackageManager> {
        every { hasSystemFeature(PackageManager.FEATURE_CREDENTIALS) } returns hasCredentials
    }

    private fun webViewSupportsPasskeys(isSupported: Boolean) {
        every { WebViewFeature.isFeatureSupported(WebViewFeature.WEB_AUTHENTICATION) } returns isSupported
    }
}
