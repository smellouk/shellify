package io.shellify.app.core.engine

import io.mockk.every
import io.mockk.mockk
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
        val webApp = WebApp(name = name, url = "https://example.com/", engineType = EngineType.GECKOVIEW)
        val engine = GeckoViewEngine(mockk(relaxed = true), mockk(relaxed = true))

        fun open() {
            val session = mockk<GeckoSession>(relaxed = true)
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
}
