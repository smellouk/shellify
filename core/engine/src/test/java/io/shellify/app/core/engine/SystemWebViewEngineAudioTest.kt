package io.shellify.app.core.engine

import android.app.Activity
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebView
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.shellify.app.domain.model.WebApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowWebView

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [SystemWebViewEngineAudioTest.VisibilityShadow::class])
class SystemWebViewEngineAudioTest {

    @Implements(WebView::class)
    class VisibilityShadow : ShadowWebView() {
        val reported = mutableListOf<Int>()

        @Implementation
        protected fun onWindowVisibilityChanged(visibility: Int) {
            reported += visibility
        }
    }

    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val callback = mockk<BrowserEngineCallback>(relaxed = true)
    private val engine = SystemWebViewEngine(mockk(relaxed = true), WebViewCertificateGuard { onCleared -> onCleared() })
    private val app = WebApp(name = "Radio", url = "https://radio.test/")

    private fun open(isOn: Boolean): FontScaledWebView {
        val view = engine.createView(activity, app.copy(backgroundAudioEnabled = isOn), callback) as FontScaledWebView
        activity.setContentView(view)
        return view
    }

    private fun WebView.reported() = Shadow.extract<VisibilityShadow>(this).reported

    @Test
    fun `page is told that its window is gone, but not while it is kept in front`() {
        val view = open(isOn = true)
        view.dispatchWindowVisibilityChanged(View.GONE)
        assertEquals(View.GONE, view.reported().last())

        engine.keepInFront(true)
        assertEquals(View.VISIBLE, view.reported().last())
        view.dispatchWindowVisibilityChanged(View.GONE)
        assertEquals(View.VISIBLE, view.reported().last())

        val calls = view.reported().size
        engine.keepInFront(false)
        assertEquals(calls + 1, view.reported().size)
        assertEquals(view.windowVisibility, view.reported().last())
    }

    @Test
    fun `full screen video is kept in front too, and left alone without background audio`() {
        val video = object : View(activity) {
            var lastReported = -1
            override fun onWindowVisibilityChanged(visibility: Int) {
                lastReported = visibility
            }
        }
        val onHidden = WebChromeClient.CustomViewCallback { }
        val shown = slot<View>()
        every { callback.onShowCustomView(capture(shown), any()) } returns Unit

        val chrome = checkNotNull(open(isOn = true).webChromeClient)
        chrome.onShowCustomView(video, onHidden)
        assertTrue(shown.captured is FullScreenFrame)
        engine.keepInFront(true)
        shown.captured.dispatchWindowVisibilityChanged(View.GONE)
        assertEquals(View.VISIBLE, video.lastReported)
        chrome.onHideCustomView()
        assertEquals(null, video.parent)

        engine.applyBackgroundAudio(app)
        chrome.onShowCustomView(video, onHidden)
        assertSame(video, shown.captured)
    }

    @Test
    fun `leaving full screen asks the page, and nothing once it is over`() {
        var asked = 0
        val chrome = checkNotNull(open(isOn = false).webChromeClient)
        engine.exitFullScreen()
        chrome.onShowCustomView(View(activity)) { asked++ }
        engine.exitFullScreen()
        chrome.onHideCustomView()
        engine.exitFullScreen()
        assertEquals(1, asked)
    }

    @Test
    fun `open page has to load again only when the option is switched on`() {
        open(isOn = false)
        val on = app.copy(backgroundAudioEnabled = true)
        assertFalse("nothing loaded yet", engine.applyBackgroundAudio(on))
        engine.applyBackgroundAudio(app)

        engine.loadUrl(app.url)
        assertFalse(engine.applyBackgroundAudio(app))
        assertTrue(engine.applyBackgroundAudio(on))
        assertFalse(engine.applyBackgroundAudio(on))
        assertFalse(engine.applyBackgroundAudio(app))
    }
}
