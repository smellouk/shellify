package io.shellify.app.e2e

import android.content.Context
import android.content.Intent
import android.util.Base64
import android.view.View
import android.webkit.WebView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.allViews
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import io.shellify.app.core.engine.GeckoViewEngine
import io.shellify.app.presentation.webview.WebViewActivity
import io.shellify.app.presentation.webview.WebViewServiceProvider
import io.shellify.core.ui.R as CoreUiR
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pull-to-refresh against pages that scroll something other than the document (chatgpt.com and most
 * chat or mail apps). Dragging down inside such a page must scroll it, never reload it, while a
 * page that is at its top must still refresh. Real engines, real injected touches.
 *
 * The GeckoView cases skip when its runtime is not installed (CI), as in [WebViewPopupE2ETest].
 */
@RunWith(AndroidJUnit4::class)
class WebViewInnerScrollE2ETest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context: Context get() = instrumentation.targetContext
    private val loads = AtomicInteger()

    @After
    fun tearDown() {
        WebViewActivity.engineFactory = null
    }

    @Test
    fun systemWebView_innerScroller_scrollsInsteadOfReloading() = open(INNER_SCROLLER) { scenario ->
        val before = position(scenario)
        dragDown()
        assertNoReload(scenario)
        val after = position(scenario)
        assertTrue("inner scroller must scroll up (was $before, is $after)", after < before)
    }

    @Test
    fun systemWebView_iframe_scrollsInsteadOfReloading() = open(IFRAME) { scenario ->
        val before = position(scenario)
        dragDown()
        assertNoReload(scenario)
        val after = position(scenario)
        assertTrue("iframe must scroll up (was $before, is $after)", after < before)
    }

    @Test
    fun systemWebView_pageHandlingTouchItself_isNotReloaded() = open(TOUCH_PAGE) {
        dragDown()
        assertNoReload(it)
    }

    @Test
    fun systemWebView_pageAtTop_stillRefreshes() = open(LONG_PAGE) {
        dragDown()
        assertReload()
    }

    @Test
    fun systemWebView_shortPage_stillRefreshes() = open(SHORT_PAGE) {
        dragDown()
        assertReload()
    }

    @Test
    fun geckoView_innerScroller_isNotReloaded() {
        useGecko()
        open(INNER_SCROLLER) {
            dragDown()
            assertNoReload(it)
        }
    }

    @Test
    fun geckoView_pageHandlingTouchItself_isNotReloaded() {
        useGecko()
        open(TOUCH_PAGE) {
            dragDown()
            assertNoReload(it)
        }
    }

    @Test
    fun geckoView_pageAtTop_stillRefreshes() {
        useGecko()
        open(LONG_PAGE) {
            dragDown()
            assertReload()
        }
    }

    @Test
    fun keyboard_shrinksThePage_insteadOfCoveringIt() = open(INPUT_PAGE) { scenario ->
        val full = webViewHeight(scenario)
        device.click(device.displayWidth / 2, device.displayHeight / 2)
        assertTrue(
            "the page must end above the keyboard",
            waitUntil {
                val ime = keyboardHeight(scenario)
                ime > 0 && webViewHeight(scenario) <= full - ime / 2
            },
        )
        scenario.onActivity {
            WindowInsetsControllerCompat(it.window, it.window.decorView).hide(WindowInsetsCompat.Type.ime())
        }
        assertTrue("the page must grow back", waitUntil { webViewHeight(scenario) == full })
    }

    /** The page cannot be queried in GeckoView, so its bottom-pinned button reloads it when hit. */
    @Test
    fun geckoView_bottomBar_staysAboveTheKeyboard() {
        useGecko()
        open(BOTTOM_BAR_PAGE) { scenario ->
            device.click(device.displayWidth / 2, device.displayHeight / 3)
            assertTrue("the keyboard must open", waitUntil { keyboardHeight(scenario) > 0 })
            Thread.sleep(SETTLE_MS)
            val aboveKeyboard = device.displayHeight - keyboardHeight(scenario) - BAR_TAP_OFFSET_PX
            device.click(device.displayWidth / 4, aboveKeyboard)
            assertTrue("the bar must sit right above the keyboard", waitUntil { loads.get() > 0 })
        }
    }

    private fun keyboardHeight(scenario: ActivityScenario<WebViewActivity>): Int {
        var ime = 0
        scenario.onActivity {
            ime = ViewCompat.getRootWindowInsets(it.window.decorView)
                ?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: 0
        }
        return ime
    }

    private fun useGecko() {
        val provider = context.applicationContext as WebViewServiceProvider
        val manager = provider.geckoEngineManager
        assumeTrue("GeckoView runtime not installed", manager.isInstalled())
        provider.injectAndLoadGeckoView()
        WebViewActivity.engineFactory = { GeckoViewEngine(context, manager) }
    }

    private fun open(html: String, block: (ActivityScenario<WebViewActivity>) -> Unit) {
        val url = "data:text/html;base64," + Base64.encodeToString(html.toByteArray(), Base64.NO_WRAP)
        val intent = Intent(context, WebViewActivity::class.java)
            .putExtra(WebViewActivity.EXTRA_PREVIEW_URL, url)
            .putExtra(WebViewActivity.EXTRA_PREVIEW_NAME, context.getString(CoreUiR.string.test_app_name))
        ActivityScenario.launch<WebViewActivity>(intent).use { scenario ->
            scenario.onActivity { it.pageFinishedCallback = { loads.incrementAndGet() } }
            // The splash leaves once the page has loaded. Load events are not awaited here: a small
            // page can finish before the callback above is set.
            assertTrue("page must load", waitUntil { scenario.splashGone() })
            Thread.sleep(SETTLE_MS)
            loads.set(0)
            block(scenario)
        }
    }

    private fun ActivityScenario<WebViewActivity>.splashGone(): Boolean {
        var gone = false
        onActivity { gone = it.splashOverlay == null }
        return gone
    }

    private fun ActivityScenario<WebViewActivity>.isRefreshing(): Boolean {
        var refreshing = false
        onActivity { refreshing = it.window.decorView.find<SwipeRefreshLayout>()!!.isRefreshing }
        return refreshing
    }

    private fun dragDown() {
        val x = device.displayWidth / 2
        device.swipe(x, device.displayHeight / 3, x, device.displayHeight * 3 / 4, SWIPE_STEPS)
    }

    private fun assertNoReload(scenario: ActivityScenario<WebViewActivity>) {
        // Refreshing starts on release, but the reload may finish much later on a slow device.
        val refreshing = waitUntil(NO_RELOAD_MS) { scenario.isRefreshing() || loads.get() > 0 }
        assertFalse("the page must not be reloaded", refreshing)
    }

    private fun assertReload() = assertTrue("pull-to-refresh must reload the page", waitUntil { loads.get() > 0 })

    private fun position(scenario: ActivityScenario<WebViewActivity>): Int {
        val done = CountDownLatch(1)
        var result = ""
        scenario.onActivity { activity ->
            activity.window.decorView.find<WebView>()!!.evaluateJavascript("Math.round(position())") {
                result = it
                done.countDown()
            }
        }
        assertTrue("page must answer", done.await(TIMEOUT_MS, TimeUnit.MILLISECONDS))
        return result.toInt()
    }

    private fun webViewHeight(scenario: ActivityScenario<WebViewActivity>): Int {
        var height = 0
        scenario.onActivity { height = it.window.decorView.find<WebView>()!!.height }
        return height
    }

    private inline fun <reified T : View> View.find(): T? = allViews.filterIsInstance<T>().firstOrNull()

    private fun waitUntil(timeoutMs: Long = TIMEOUT_MS, condition: () -> Boolean): Boolean {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (System.nanoTime() < deadline) {
            if (condition()) return true
            Thread.sleep(POLL_MS)
        }
        return false
    }

    private companion object {
        const val TIMEOUT_MS = 20_000L
        const val SETTLE_MS = 1_500L
        const val NO_RELOAD_MS = 3_000L
        const val POLL_MS = 100L
        const val SWIPE_STEPS = 60
        const val BAR_TAP_OFFSET_PX = 50

        const val HEAD = "<!doctype html><meta name=viewport content='width=device-width'>" +
            "<style>html,body{margin:0;height:100%}</style>"
        const val LONG_PAGE = "$HEAD<div style='height:9000px'>top</div>"
        const val SHORT_PAGE = "$HEAD<p>short</p>"
        const val TOUCH_PAGE = "$HEAD<div id=d style='height:100%'>drag</div>" +
            "<script>d.addEventListener('touchmove',function(e){e.preventDefault()},{passive:false})</script>"
        const val INPUT_PAGE = "$HEAD<textarea style='width:100%;height:100%'></textarea>"

        const val BOTTOM_BAR_PAGE = "$HEAD<textarea style='width:100%;height:60%'></textarea>" +
            "<div style='position:fixed;bottom:0;width:100%;height:60px;background:red' onpointerdown='location.reload()'>bar</div>"

        // The header matters: Chromium treats a scroller that fills the viewport as the document's own.
        const val INNER_SCROLLER = "$HEAD<p>header</p>" +
            "<div id=s style='height:80%;overflow-y:auto'><div style='height:9000px'>list</div></div>" +
            "<script>s.scrollTop=5000;function position(){return s.scrollTop}</script>"

        const val IFRAME = "$HEAD<iframe id=f style='border:0;width:100%;height:100%' " +
            "srcdoc=\"<div style='height:9000px'>frame</div><script>scrollTo(0,5000)</script>\"></iframe>" +
            "<script>function position(){return f.contentWindow.scrollY}</script>"
    }
}
