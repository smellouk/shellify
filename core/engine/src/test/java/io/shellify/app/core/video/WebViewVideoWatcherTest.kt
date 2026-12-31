package io.shellify.app.core.video

import android.app.Activity
import android.os.Looper
import android.view.View
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.shellify.app.core.engine.BrowserEngineCallback
import io.shellify.app.core.engine.SystemWebViewEngine
import io.shellify.app.domain.model.WebApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WebViewVideoWatcherTest {

    private val answers = mutableListOf<ValueCallback<String>>()
    private var pageVisibility = View.VISIBLE
    private val page = mockk<WebView> {
        every { windowVisibility } answers { pageVisibility }
        every { evaluateJavascript(any(), any()) } answers { answers += secondArg<ValueCallback<String>>() }
    }
    private val reported = mutableListOf<FullScreenVideo?>()
    private val watcher = WebViewVideoWatcher { reported += it }

    private fun waitForNextQuestion() = shadowOf(Looper.getMainLooper()).idleFor(WebViewVideoWatcher.INTERVAL_MS, TimeUnit.MILLISECONDS)

    private fun answer(text: String) = answers.last().onReceiveValue(text)

    @Test
    fun `page is asked again until full screen ends, and only changes are reported`() {
        watcher.start(page)
        answer("[1280,720,1]")
        waitForNextQuestion()
        answer("[1280,720,1]")
        waitForNextQuestion()
        answer("[1280,720,0]")
        watcher.stop()
        assertEquals(listOf(FullScreenVideo(1280, 720, true), FullScreenVideo(1280, 720, false), null), reported)

        waitForNextQuestion()
        assertEquals(3, answers.size)
    }

    @Test
    fun `answer that comes after full screen is ignored`() {
        watcher.start(page)
        watcher.stop()
        answer("[1280,720,1]")
        assertEquals(emptyList<FullScreenVideo?>(), reported)
    }

    @Test
    fun `page out of sight is left alone`() {
        pageVisibility = View.GONE
        watcher.start(page)
        waitForNextQuestion()
        assertEquals(0, answers.size)
        pageVisibility = View.VISIBLE
        waitForNextQuestion()
        assertEquals(1, answers.size)
        watcher.stop()
    }

    @Test
    fun `only three numbers with a real size are a video`() {
        assertEquals(FullScreenVideo(16, 9, true), WebViewVideoWatcher.parse("[16,9,1]"))
        listOf(null, "null", "", "[]", "[0,0,1]", "[-16,9,1]", "[16,9]", "[16,9,1,1]", "\"text\"", "{\"a\":1}").forEach {
            assertNull(it, WebViewVideoWatcher.parse(it))
        }
    }

    @Test
    fun `engine watches while a full screen view is shown`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val callback = mockk<BrowserEngineCallback>(relaxed = true)
        val engine = SystemWebViewEngine(mockk(relaxed = true))
        val view = engine.createView(activity, WebApp(name = "Videos", url = "https://videos.test/"), callback) as WebView
        activity.setContentView(view)
        // Robolectric lays out no window, which leaves it out of sight.
        ReflectionHelpers.setField(ReflectionHelpers.getField<Any>(view, "mAttachInfo"), "mWindowVisibility", View.VISIBLE)
        val chrome = checkNotNull(view.webChromeClient)
        fun question() = shadowOf(view).lastEvaluatedJavascript

        assertNull(question())
        chrome.onShowCustomView(View(activity), WebChromeClient.CustomViewCallback { })
        assertEquals(WebViewVideoWatcher.STATE_SCRIPT, question())
        shadowOf(view).lastEvaluatedJavascriptCallback.onReceiveValue("[4,3,1]")
        verify(exactly = 1) { callback.onFullScreenVideoChanged(FullScreenVideo(4, 3, true)) }

        engine.pauseMedia()
        assertEquals(WebViewVideoWatcher.PAUSE_SCRIPT, question())
        chrome.onHideCustomView()
        verify(exactly = 1) { callback.onFullScreenVideoChanged(null) }
    }
}
