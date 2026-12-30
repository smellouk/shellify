package io.shellify.app.core.engine

import android.content.pm.PackageInfo
import android.os.Message
import android.view.View
import android.webkit.WebSettings
import android.webkit.WebView
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkStatic
import io.mockk.verify
import io.shellify.app.domain.model.UserAgentMode
import io.shellify.app.domain.model.WebApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.geckoview.GeckoSessionSettings
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What each engine sends for a mode, with a WebView that is Chromium 160. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChromeUserAgentTest {

    private val context = RuntimeEnvironment.getApplication()
    private val callback = mockk<BrowserEngineCallback>(relaxed = true)
    private val engine = SystemWebViewEngine(mockk(relaxed = true), WebViewCertificateGuard { onCleared -> onCleared() })

    @Before
    fun setUp() {
        mockkStatic(WebSettings::class, WebView::class)
        every { WebSettings.getDefaultUserAgent(any()) } returns RAW
        installed("160.0.7871.46")
    }

    @After
    fun tearDown() = unmockkStatic(WebSettings::class, WebView::class)

    private fun installed(version: String?) {
        every { WebView.getCurrentWebViewPackage() } returns version?.let { PackageInfo().apply { versionName = it } }
    }

    private fun open(mode: UserAgentMode? = null) =
        engine.createView(context, WebApp(name = "App", url = "https://example.com", uaMode = mode), callback) as WebView

    @Test
    fun `system default is Chrome in the version of the WebView, without its marker and device`() {
        assertEquals(CHROME_160, open().settings.userAgentString)
        assertEquals(CHROME_160, UserAgentMode.CHROME_MOBILE.forSystemWebView(RAW))
    }

    @Test
    fun `the version is still found after another choice was set`() {
        val view = open(UserAgentMode.SAFARI_MOBILE)
        engine.setUserAgent(UserAgentMode.DEFAULT)
        assertEquals(CHROME_160, view.settings.userAgentString)
        engine.setUserAgent(UserAgentMode.CHROME_DESKTOP)
        assertEquals(UserAgentMode.CHROME_DESKTOP.uaString(160), view.settings.userAgentString)
    }

    @Test
    fun `a popup sends what its page sends`() {
        val view = open()
        engine.setUserAgent(UserAgentMode.CHROME_DESKTOP)
        view.webChromeClient!!.onCreateWindow(view, false, true, Message.obtain())
        val popup = slot<View>()
        verify { callback.onShowPopup(capture(popup)) }
        assertEquals(view.settings.userAgentString, (popup.captured as WebView).settings.userAgentString)
    }

    @Test
    fun `an unknown WebView keeps its own user agent unless something else is chosen`() {
        assertNull(UserAgentMode.DEFAULT.forSystemWebView("Mozilla/5.0 (Linux; wv) Other/3"))
        assertNull(UserAgentMode.DEFAULT.forSystemWebView(null))
        assertEquals(UserAgentMode.CHROME_MOBILE.uaString(null), UserAgentMode.CHROME_MOBILE.forSystemWebView(null))
    }

    @Test
    fun `GeckoView keeps its own user agent by default and names the installed Chrome when asked to`() {
        val settings = mockk<GeckoSessionSettings>(relaxed = true)
        settings.applyUserAgent(UserAgentMode.DEFAULT)
        verify { settings.userAgentOverride = null }
        settings.applyUserAgent(UserAgentMode.CHROME_MOBILE)
        verify { settings.userAgentOverride = CHROME_160 }
    }

    @Test
    fun `the version of another vendor's WebView is not taken for one of Chrome`() {
        installed("14.0.0.331")
        assertNull(installedChromeVersion())
        installed(null)
        assertNull(installedChromeVersion())
    }

    private companion object {
        const val RAW = "Mozilla/5.0 (Linux; Android 16; Pixel 9 Build/BP2A.250605.031; wv) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Version/4.0 Chrome/160.0.7871.46 Mobile Safari/537.36"
        const val CHROME_160 =
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/160.0.0.0 Mobile Safari/537.36"
    }
}
