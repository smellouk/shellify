package io.shellify.app.core.engine

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.model.WebApp
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mozilla.geckoview.GeckoSession

/** A reload has to bring back the requested page, also when its first load never got through. */
class GeckoViewEngineReloadTest {

    private val routing = mockk<GeckoRouting>(relaxed = true) {
        every { enterDirect() } returns true
        every { enter(any(), any()) } answers { secondArg<(RouteEntry) -> Unit>().invoke(RouteEntry.READY) }
    }
    private val engineManager = mockk<GeckoEngineManager>(relaxed = true).also { every { it.routing } returns routing }
    private val session = mockk<GeckoSession>(relaxed = true) { every { isOpen } returns true }
    private val engine = GeckoViewEngine(mockk(relaxed = true), engineManager).also { it.set("session", session) }

    /** The delegates that set these only exist with a native Gecko runtime. */
    private fun GeckoViewEngine.set(name: String, value: Any?) =
        GeckoViewEngine::class.java.getDeclaredField(name).apply { isAccessible = true }.set(this, value)

    private fun verifyCalls(loads: Int, reloads: Int) {
        verify(exactly = loads) { session.loadUri(LINK) }
        verify(exactly = reloads) { session.reload() }
    }

    @Test
    fun reload_loadsTheRequestedPage_whileTheSessionIsStillBlank() {
        engine.loadUrl(LINK)
        engine.set("currentUrl", "about:blank")

        engine.reload()

        verifyCalls(loads = 2, reloads = 0)
    }

    @Test
    fun reload_loadsTheRequestedPage_beforeAnyLocationIsKnown() {
        engine.loadUrl(LINK)

        engine.reload()

        verifyCalls(loads = 2, reloads = 0)
    }

    @Test
    fun reload_ofATorApp_loadsTheRequestedPageThroughTheTorRoute() {
        engine.set("lastApp", WebApp(name = "Tor", url = LINK, useTor = true))
        engine.loadUrl(LINK)
        engine.set("currentUrl", "about:blank")

        engine.reload()

        verifyCalls(loads = 2, reloads = 0)
        verify(exactly = 2) { routing.enter(GeckoRoute.Tor, any()) }
    }

    @Test
    fun reload_ofATorApp_loadsNothing_whenTheRouteIsRefused() {
        refuse(RouteEntry.REFUSED)
        engine.set("lastApp", WebApp(name = "Tor", url = LINK, useTor = true))
        engine.loadUrl(LINK)

        engine.reload()

        verifyCalls(loads = 0, reloads = 0)
    }

    private fun refuse(entry: RouteEntry) =
        every { routing.enter(any(), any()) } answers { secondArg<(RouteEntry) -> Unit>().invoke(entry) }

    private fun codeOf(app: WebApp): Int {
        val callback = mockk<BrowserEngineCallback>(relaxed = true)
        engine.set("callback", callback)
        engine.set("lastApp", app)
        engine.loadUrl(LINK)
        engine.reload()
        val codes = mutableListOf<Int>()
        verify { callback.onError(capture(codes), any()) }
        verifyCalls(loads = 0, reloads = 0)
        return codes.distinct().single()
    }

    @Test
    fun anAppWithAProxy_loadsNothing_andSaysWhy_whenItsRouteIsRefused() {
        val app = WebApp(name = "App", url = LINK, customProxy = CustomProxy(ProxyType.SOCKS5, "proxy.home", 1080))

        refuse(RouteEntry.REFUSED)
        assertEquals(GeckoViewEngine.ERROR_PROXY_ROUTING, codeOf(app))
        refuse(RouteEntry.TAKEN)
        assertEquals(GeckoViewEngine.ERROR_ROUTE_TAKEN, codeOf(app))
        verify(exactly = 0) { routing.enterDirect() }
        verify(exactly = 0) { session.open(any()) }
    }

    @Test
    fun aPlainApp_loadsNothing_whileTheProcessBelongsToAProxy() {
        every { routing.enterDirect() } returns false
        refuse(RouteEntry.TAKEN)

        assertEquals(GeckoViewEngine.ERROR_ROUTE_TAKEN, codeOf(WebApp(name = "App", url = LINK)))
        verify(exactly = 0) { session.open(any()) }
    }

    @Test
    fun aPlainApp_opensAsSoonAsAReservedRouteIsLeft() {
        var onReady: ((RouteEntry) -> Unit)? = null
        every { routing.enterDirect() } returns false
        every { routing.enter(GeckoRoute.Direct, any()) } answers { onReady = secondArg() }
        every { session.isOpen } returns false
        engine.set("lastApp", WebApp(name = "App", url = LINK))

        engine.loadUrl(LINK)
        verify(exactly = 0) { session.open(any()) }
        checkNotNull(onReady).invoke(RouteEntry.READY)

        verifyOrder {
            session.open(any())
            session.loadUri(LINK)
        }
    }

    @Test
    fun aPlainApp_opensItsSession_ifAnotherAppHasLeftTheReservedRoute() {
        every { routing.enterDirect() } returns true
        every { session.isOpen } returns false
        engine.set("lastApp", WebApp(name = "App", url = LINK))

        engine.loadUrl(LINK)

        verifyOrder {
            session.open(any())
            session.loadUri(LINK)
        }
    }

    @Test
    fun reload_keepsTheCurrentPage_onceOneIsShown() {
        engine.loadUrl(LINK)
        engine.set("currentUrl", "https://example.com/next")

        engine.reload()

        verifyCalls(loads = 1, reloads = 1)
    }

    @Test
    fun reload_doesNothing_whenNothingWasRequested() {
        engine.set("currentUrl", "about:blank")

        engine.reload()

        verify(exactly = 0) { session.loadUri(any<String>()) }
        verify(exactly = 0) { session.reload() }
    }

    @Test
    fun anAppWithARoute_takesItAsSoonAsTheRuntimeExists() {
        // The rest of the view needs a native Gecko and fails here.
        runCatching { engine.createView(mockk(relaxed = true), WebApp(name = "Tor", url = LINK, useTor = true), mockk(relaxed = true)) }

        verifyOrder {
            engineManager.getRuntime()
            routing.reserve(GeckoRoute.Tor)
        }
        verify(exactly = 0) { routing.enterDirect() }
        verify(exactly = 0) { session.open(any()) }
    }

    @Test
    fun aClosedEngine_loadsNothing_evenIfItsRouteIsReadyOnlyNow() {
        var onReady: ((RouteEntry) -> Unit)? = null
        every { routing.enter(any(), any()) } answers { onReady = secondArg() }
        engine.set("lastApp", WebApp(name = "Tor", url = LINK, useTor = true))
        engine.loadUrl(LINK)

        engine.destroy()
        checkNotNull(onReady).invoke(RouteEntry.READY)
        engine.reload()

        verify { session.close() }
        verify(exactly = 0) { session.open(any()) }
        verifyCalls(loads = 0, reloads = 0)
    }

    private companion object {
        const val LINK = "https://example.com/linked"
    }
}
