package io.shellify.app.core.engine

import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.WebApp
import org.junit.Test
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings

/** The ad-block switch of an app reaches its own session, and no session of another app. */
class GeckoViewEngineAdBlockTest {

    private class App(name: String) {
        val settings = mockk<GeckoSessionSettings>(relaxed = true)
        var webApp = WebApp(name = name, url = "https://example.com/", engineType = EngineType.GECKOVIEW)
        val addons = mockk<AdBlockAddonManager>(relaxed = true)
        val session = mockk<GeckoSession>(relaxed = true)
        val engine = GeckoViewEngine(
            mockk(relaxed = true),
            mockk(relaxed = true) {
                every { adBlockAddons } returns addons
                every { routing.enterDirect() } returns true
            },
        )

        fun open() {
            every { session.settings } returns settings
            set("session", session)
            set("lastApp", webApp)
        }

        private fun set(name: String, value: Any?) =
            GeckoViewEngine::class.java.getDeclaredField(name).apply { isAccessible = true }.set(engine, value)
    }

    private val first = App("First")
    private val second = App("Second")

    @Test
    fun applyAdBlock_switchesTheSessionOfThisAppOnly() {
        first.open()
        second.open()

        first.engine.applyAdBlock(first.webApp.copy(adBlockEnabled = false))
        verify(exactly = 1) { first.settings.useTrackingProtection = false }
        verify(exactly = 0) { second.settings.useTrackingProtection = any() }

        first.engine.applyAdBlock(first.webApp.copy(adBlockEnabled = true))
        verify(exactly = 1) { first.settings.useTrackingProtection = true }
    }

    @Test
    fun applyAdBlock_doesNothing_withoutAnOpenApp() {
        first.engine.applyAdBlock(first.webApp.copy(adBlockEnabled = false))
        verify(exactly = 0) { first.settings.useTrackingProtection = any() }
    }

    @Test
    fun applyAdBlock_isFollowedByTheAddons_exceptForIncognitoAndTorApps() {
        first.open()
        first.engine.applyAdBlock(first.webApp.copy(adBlockEnabled = false))
        verify(exactly = 1) { first.addons.follow(false) }

        second.webApp = second.webApp.copy(alwaysIncognito = true)
        second.open()
        second.engine.applyAdBlock(second.webApp)
        second.webApp = second.webApp.copy(alwaysIncognito = false, useTor = true)
        second.open()
        second.engine.applyAdBlock(second.webApp)
        verify(exactly = 0) { second.addons.follow(any()) }
    }

    @Test
    fun loadUrl_waitsForTheAddons_andSkipsAPageThatIsOutdatedByThen() {
        val waiting = mutableListOf<() -> Unit>()
        every { first.addons.hasAddons } returns true
        every { first.addons.whenSettled(capture(waiting)) } just runs
        first.open()

        first.engine.loadUrl("https://example.com/1")
        first.engine.loadUrl("https://example.com/2")
        verify(exactly = 0) { first.session.loadUri(any<String>()) }

        waiting.forEach { it() }
        verify(exactly = 0) { first.session.loadUri("https://example.com/1") }
        verify(exactly = 1) { first.session.loadUri("https://example.com/2") }
    }

    @Test
    fun loadUrl_doesNotWait_withoutAddons() {
        first.open()
        first.engine.loadUrl("https://example.com/")
        verify(exactly = 1) { first.session.loadUri("https://example.com/") }
        verify(exactly = 0) { first.addons.whenSettled(any()) }
    }
}
