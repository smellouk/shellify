package io.shellify.app.core.display

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import io.shellify.app.domain.model.PageTheme
import io.shellify.app.domain.model.WebApp
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GeckoDisplayTest {

    private val settings = mockk<GeckoRuntimeSettings>(relaxed = true)
    private val session = mockk<GeckoSession>(relaxed = true) { every { isOpen } returns true }
    private val display = GeckoDisplay()
    private val app = WebApp(name = "News", url = "https://news.test/")

    private fun apply(app: WebApp, fontScale: Float = 1f) = display.apply(app, fontScale, settings, listOf(session))

    @Test
    fun `an own text size builds on the one of the phone, which Gecko must not follow any more`() {
        apply(app.copy(textSizePercent = 150), fontScale = 1.2f)
        verifyOrder {
            settings.setAutomaticFontSizeAdjustment(false)
            settings.setFontSizeFactor(match { it in 1.79f..1.81f })
        }
    }

    @Test
    fun `an app without own settings takes back those of the app before it`() {
        apply(app)
        verify { settings.setAutomaticFontSizeAdjustment(true) }
        verify { settings.setPreferredColorScheme(GeckoRuntimeSettings.COLOR_SCHEME_SYSTEM) }
        verify(exactly = 0) { settings.setFontSizeFactor(any()) }
        display.onPageShown(session)
        verify(exactly = 0) { session.loadUri(any<String>()) }
    }

    @Test
    fun `an open page is darkened and lightened again, once each`() {
        val dark = app.copy(pageTheme = PageTheme.DARK)
        apply(dark)
        apply(dark)
        verify(exactly = 1) { session.loadUri(DarkPageScript.uri(isDark = true)) }

        apply(app.copy(pageTheme = PageTheme.LIGHT))
        verify(exactly = 1) { session.loadUri(DarkPageScript.uri(isDark = false)) }
        verify { settings.setPreferredColorScheme(GeckoRuntimeSettings.COLOR_SCHEME_LIGHT) }
    }

    @Test
    fun `each new page of a dark app is darkened, but a closed session is left alone`() {
        apply(app.copy(pageTheme = PageTheme.DARK))
        clearMocks(session, answers = false)
        display.onPageShown(session)
        verify(exactly = 1) { session.loadUri(DarkPageScript.uri(isDark = true)) }

        val closed = mockk<GeckoSession>(relaxed = true) { every { isOpen } returns false }
        display.onPageShown(closed)
        verify(exactly = 0) { closed.loadUri(any<String>()) }
    }

    @Test
    fun `the script needs no eval, which many sites forbid`() {
        assertFalse("eval" in DarkPageScript.uri(isDark = true))
    }
}
