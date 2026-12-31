package io.shellify.app.core.display

import android.app.Activity
import android.content.Context
import android.util.TypedValue
import androidx.webkit.WebViewFeature
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.shellify.app.core.engine.FontScaledWebView
import io.shellify.app.core.engine.SystemWebViewEngine
import io.shellify.app.core.engine.WebViewCertificateGuard
import io.shellify.app.domain.model.PageTheme
import io.shellify.app.domain.model.WebApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WebViewDisplayTest {

    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val engine = SystemWebViewEngine(mockk(relaxed = true), WebViewCertificateGuard { onCleared -> onCleared() })
    private val app = WebApp(name = "News", url = "https://news.test/")

    private fun open(app: WebApp) = engine.createView(activity, app, mockk(relaxed = true)) as FontScaledWebView

    private fun Context.isLight(): Boolean {
        val value = TypedValue()
        theme.resolveAttribute(android.R.attr.isLightTheme, value, true)
        return value.data != 0
    }

    @Test
    fun `text size is there from the start and changes without a new view`() {
        val view = open(app.copy(textSizePercent = 150))
        assertEquals(150, view.settings.textZoom)

        engine.applyDisplay(app.copy(textSizePercent = 75))
        assertEquals(75, view.settings.textZoom)
        engine.applyDisplay(app)
        assertEquals(100, view.settings.textZoom)
    }

    @Test
    fun `text size builds on the one of the phone`() {
        val view = open(app.copy(textSizePercent = 150))
        val larger = activity.resources.configuration.apply { fontScale = 1.2f }
        view.dispatchConfigurationChanged(larger)
        assertEquals(180, view.settings.textZoom)
    }

    @After
    fun tearDown() = unmockkStatic(WebViewFeature::class)

    @Test
    fun `page theme decides which theme WebView sees`() {
        // Robolectric says that it can darken pages, but has no WebView to do it.
        mockkStatic(WebViewFeature::class)
        every { WebViewFeature.isFeatureSupported(any()) } returns false
        val view = open(app.copy(pageTheme = PageTheme.DARK))
        assertFalse(view.context.isLight())

        engine.applyDisplay(app.copy(pageTheme = PageTheme.LIGHT))
        assertTrue(view.context.isLight())

        engine.applyDisplay(app)
        assertEquals(activity.isLight(), view.context.isLight())
    }
}
