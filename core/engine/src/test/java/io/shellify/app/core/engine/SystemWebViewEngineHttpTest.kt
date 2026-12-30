package io.shellify.app.core.engine

import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.shellify.app.core.adblock.AdBlocker
import io.shellify.app.domain.model.WebApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Plain HTTP pages of an app that does not allow them, in the System WebView. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SystemWebViewEngineHttpTest {

    private val callback = mockk<BrowserEngineCallback>(relaxed = true)
    private val adBlocker = mockk<AdBlocker>(relaxed = true) { every { shouldBlock(any(), any(), any()) } returns null }
    private val engine = SystemWebViewEngine(adBlocker, WebViewCertificateGuard { onCleared -> onCleared() })
    private val webView = engine.createView(RuntimeEnvironment.getApplication(), app(allowHttp = false), callback) as WebView
    private val client get() = webView.webViewClient

    private fun app(allowHttp: Boolean) = WebApp(name = "App", url = PAGE, allowHttp = allowHttp)

    private fun request(address: String, isMainFrame: Boolean = true) = mockk<WebResourceRequest>(relaxed = true) {
        every { url } returns Uri.parse(address)
        every { isForMainFrame } returns isMainFrame
    }

    private fun verifyBlocked(times: Int) =
        verify(exactly = times) { callback.onError(BrowserEngine.ERROR_HTTP_BLOCKED, any()) }

    @Test
    fun `an http address never reaches WebView until the app allows it`() {
        engine.loadUrl(HTTP_PAGE)
        assertNull(shadowOf(webView).lastLoadedUrl)
        verifyBlocked(times = 1)

        engine.applyAllowHttp(app(allowHttp = true))
        engine.reload()
        assertEquals(HTTP_PAGE, shadowOf(webView).lastLoadedUrl)
        verifyBlocked(times = 1)
    }

    @Test
    fun `an http link is stopped, and going back only shows the page before it`() {
        engine.loadUrl(PAGE)
        assertFalse(client.shouldOverrideUrlLoading(webView, request("https://example.com/next")))
        assertTrue(client.shouldOverrideUrlLoading(webView, request(HTTP_PAGE)))
        verifyBlocked(times = 1)

        assertTrue(engine.canGoBack())
        engine.goBack()
        verify(exactly = 1) { callback.onBlockedPageLeft() }
        assertEquals(PAGE, webView.url)
    }

    @Test
    fun `an http page that starts without asking is stopped`() {
        client.onPageStarted(webView, HTTP_PAGE, null)

        verifyBlocked(times = 1)
        verify(exactly = 0) { callback.onPageStarted(any()) }
    }

    @Test
    fun `http files and frames get an empty answer and no error screen`() {
        val answer = client.shouldInterceptRequest(webView, request(HTTP_PAGE, isMainFrame = false))
        assertEquals(403, answer?.statusCode)
        assertEquals(-1, answer?.data?.read())
        assertFalse(client.shouldOverrideUrlLoading(webView, request(HTTP_PAGE, isMainFrame = false)))
        verifyBlocked(times = 0)

        assertNull(client.shouldInterceptRequest(webView, request("https://example.com/a.png", isMainFrame = false)))
        engine.applyAllowHttp(app(allowHttp = true))
        assertNull(client.shouldInterceptRequest(webView, request(HTTP_PAGE, isMainFrame = false)))
    }

    @Test
    fun `a redirect of an allowed page to http is answered without a request`() =
        assertNotNull(client.shouldInterceptRequest(webView, request(HTTP_PAGE)))

    private companion object {
        const val PAGE = "https://example.com/"
        const val HTTP_PAGE = "http://example.com/page"
    }
}
