package io.shellify.app.core.engine

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.shellify.app.domain.model.WebApp
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mozilla.geckoview.GeckoSession

/** Plain HTTP pages of an app that does not allow them, in GeckoView. */
class GeckoViewEngineHttpTest {

    private val session = mockk<GeckoSession>(relaxed = true) { every { isOpen } returns true }
    private val callback = mockk<BrowserEngineCallback>(relaxed = true)
    private val engine = GeckoViewEngine(mockk(relaxed = true), mockk(relaxed = true) { every { routing.enterDirect() } returns true }).also {
        it.set("session", session)
        it.set("callback", callback)
    }

    /** The delegates that set these only exist with a native Gecko runtime. */
    private fun GeckoViewEngine.set(name: String, value: Any?) =
        GeckoViewEngine::class.java.getDeclaredField(name).apply { isAccessible = true }.set(this, value)

    private fun allowHttp(isAllowed: Boolean) = engine.applyAllowHttp(WebApp(name = "App", url = HTTP_PAGE, allowHttp = isAllowed))

    private fun verifyBlocked(times: Int) =
        verify(exactly = times) { callback.onError(BrowserEngine.ERROR_HTTP_BLOCKED, any()) }

    @Test
    fun loadUrl_neverReachesGecko_untilTheAppAllowsHttp() {
        engine.loadUrl(HTTP_PAGE)
        engine.reload()
        verifyBlocked(times = 2)
        verify(exactly = 0) { session.loadUri(any<String>()) }

        allowHttp(true)
        engine.reload()
        verifyBlocked(times = 2)
        verify(exactly = 1) { session.loadUri(HTTP_PAGE) }
    }

    @Test
    fun goBack_fromABlockedPage_onlyShowsTheOneBeforeIt() {
        engine.set("currentUrl", PAGE)
        engine.loadUrl(HTTP_PAGE)

        assertTrue(engine.canGoBack())
        engine.goBack()

        verify(exactly = 1) { callback.onBlockedPageLeft() }
        verify(exactly = 0) { session.goBack() }
        assertFalse("Gecko itself has no history here", engine.canGoBack())
    }

    @Test
    fun goBack_fromABlockedFirstPage_hasNowhereToGo() {
        engine.set("currentUrl", "about:blank")
        engine.loadUrl(HTTP_PAGE)

        assertFalse(engine.canGoBack())
    }

    @Test
    fun reload_stopsAnOpenHttpPage_onceTheSwitchIsOff() {
        allowHttp(true)
        engine.loadUrl(HTTP_PAGE)
        engine.set("currentUrl", HTTP_PAGE)

        allowHttp(false)
        engine.reload()

        verifyBlocked(times = 1)
        verify(exactly = 0) { session.reload() }
    }

    private companion object {
        const val PAGE = "https://example.com/"
        const val HTTP_PAGE = "http://example.com/page"
    }
}
