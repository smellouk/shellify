package io.shellify.app.core.engine

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.shellify.app.domain.model.WebApp
import org.junit.Test
import org.mozilla.geckoview.GeckoSession

/** A reload has to bring back the requested page, also when its first load never got through. */
class GeckoViewEngineReloadTest {

    private val routing = mockk<GeckoTorRouting>(relaxed = true) {
        every { enter(any()) } answers { firstArg<(Boolean) -> Unit>().invoke(true) }
    }
    private val engineManager = mockk<GeckoEngineManager>(relaxed = true) { every { torRouting } returns routing }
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
        verify(exactly = 2) { routing.enter(any()) }
    }

    @Test
    fun reload_ofATorApp_loadsNothing_whenTheRouteIsRefused() {
        every { routing.enter(any()) } answers { firstArg<(Boolean) -> Unit>().invoke(false) }
        engine.set("lastApp", WebApp(name = "Tor", url = LINK, useTor = true))
        engine.loadUrl(LINK)

        engine.reload()

        verifyCalls(loads = 0, reloads = 0)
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

    private companion object {
        const val LINK = "https://example.com/linked"
    }
}
