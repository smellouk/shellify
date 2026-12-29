package io.shellify.app.e2e

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import io.shellify.app.core.engine.GeckoViewEngine
import io.shellify.app.presentation.webview.WebViewActivity
import io.shellify.app.presentation.webview.WebViewServiceProvider
import io.shellify.core.ui.R as CoreUiR
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The page must survive configuration changes: folding, split screen, display size, dark mode.
 * Any change missing from the Activity's configChanges recreates it and restarts the web app.
 */
@RunWith(AndroidJUnit4::class)
class WebViewConfigChangeE2ETest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context: Context get() = instrumentation.targetContext

    private lateinit var initialNightMode: String
    private lateinit var initialFontScale: String

    @Before
    fun setUp() {
        initialNightMode = device.executeShellCommand("cmd uimode night").substringAfter(": ").trim()
        initialFontScale = device.executeShellCommand("settings get system font_scale").trim()
        // A known start, so that no change below is a no-op on some device.
        device.executeShellCommand("cmd uimode night no")
        device.executeShellCommand("settings put system font_scale 1.0")
    }

    @After
    fun tearDown() {
        WebViewActivity.engineFactory = null
        device.executeShellCommand("wm size reset")
        device.executeShellCommand("wm density reset")
        device.executeShellCommand("cmd uimode night $initialNightMode")
        if (initialFontScale == "null") {
            device.executeShellCommand("settings delete system font_scale")
        } else {
            device.executeShellCommand("settings put system font_scale $initialFontScale")
        }
    }

    @Test
    fun foldingAndUnfolding_keepsPageState() = assertStateSurvives(*foldChanges())

    @Test
    fun displaySizeChange_keepsPageState() = assertStateSurvives("wm density 300")

    @Test
    fun darkMode_keepsPageState() = assertStateSurvives("cmd uimode night yes", "cmd uimode night no")

    @Test
    fun fontScale_keepsPageState() = assertStateSurvives("settings put system font_scale 1.3") { scenario ->
        scenario.onActivity { activity ->
            val kept = checkNotNull(activity.window.decorView.findWebView()).settings.textZoom
            val fresh = WebView(activity)
            assertEquals("page text must follow the system font size", fresh.settings.textZoom, kept)
            fresh.destroy()
        }
    }

    /** GeckoView has no script access from here; a page that is neither reloaded nor detached keeps its state. */
    @Test
    fun geckoView_configChanges_doNotReloadThePage() {
        val provider = context.applicationContext as WebViewServiceProvider
        val manager = provider.geckoEngineManager
        assumeTrue("GeckoView runtime not installed", manager.isInstalled())
        provider.injectAndLoadGeckoView()
        WebViewActivity.engineFactory = { GeckoViewEngine(context, manager) }
        val loads = AtomicInteger()
        ActivityScenario.launch<WebViewActivity>(intent()).use { scenario ->
            scenario.onActivity { it.pageFinishedCallback = { loads.incrementAndGet() } }
            assertTrue("page must load", waitUntil { scenario.splashGone() })
            Thread.sleep(SETTLE_MS)
            loads.set(0)
            var created = 0
            scenario.onActivity { created = System.identityHashCode(it) }
            (foldChanges() + OTHER_CHANGES).forEach { change ->
                scenario.applyAndAwait(change)
                scenario.onActivity {
                    assertEquals("Activity must not be recreated by: $change", created, System.identityHashCode(it))
                }
                assertEquals("page must not be reloaded by: $change", 0, loads.get())
            }
        }
    }

    /** Relative to the real screen: Android caps a forced size at twice that, which made fixed sizes equal on CI. */
    private fun foldChanges(): Array<String> {
        val (width, height) = device.executeShellCommand("wm size")
            .substringAfter("Physical size: ").lineSequence().first().trim().split("x").map(String::toInt)
        return arrayOf("wm size ${width * 5 / 3}x$height", "wm size ${width * 5 / 6}x$height")
    }

    private fun ActivityScenario<WebViewActivity>.splashGone(): Boolean {
        var gone = false
        onActivity { gone = it.splashOverlay == null }
        return gone
    }

    /** Waits until the change reached the Activity: on a slow emulator a fixed delay could pass too early. */
    private fun ActivityScenario<WebViewActivity>.applyAndAwait(change: String) {
        val before = configuration()
        device.executeShellCommand(change)
        assertTrue("the Activity must receive: $change", waitUntil { configuration().diff(before) != 0 })
        Thread.sleep(SETTLE_MS)
    }

    private fun ActivityScenario<WebViewActivity>.configuration(): Configuration {
        var configuration = Configuration()
        onActivity { configuration = Configuration(it.resources.configuration) }
        return configuration
    }

    private fun assertStateSurvives(vararg changes: String, afterwards: (ActivityScenario<WebViewActivity>) -> Unit = {}) {
        ActivityScenario.launch<WebViewActivity>(intent()).use { scenario ->
            assertTrue("page must load", waitUntil { eval(scenario, "document.readyState + location.protocol") == "\"completedata:\"" })
            eval(scenario, "t.value = 'draft'; window.taps = 3; 0")
            var created = 0
            scenario.onActivity { created = System.identityHashCode(it) }
            changes.forEach { change ->
                scenario.applyAndAwait(change)
                scenario.onActivity {
                    assertEquals("Activity must not be recreated by: $change", created, System.identityHashCode(it))
                }
                assertEquals("page state after: $change", "\"draft/3\"", eval(scenario, "t.value + '/' + window.taps"))
            }
            afterwards(scenario)
        }
    }

    private fun intent(): Intent {
        val html = "<!doctype html><textarea id=t></textarea>"
        return Intent(context, WebViewActivity::class.java)
            .putExtra(
                WebViewActivity.EXTRA_PREVIEW_URL,
                "data:text/html;base64," + Base64.encodeToString(html.toByteArray(), Base64.NO_WRAP),
            )
            .putExtra(WebViewActivity.EXTRA_PREVIEW_NAME, context.getString(CoreUiR.string.test_app_name))
    }

    private fun eval(scenario: ActivityScenario<WebViewActivity>, script: String): String {
        val done = CountDownLatch(1)
        var result = ""
        scenario.onActivity { activity ->
            val webView = activity.window.decorView.findWebView() ?: return@onActivity done.countDown()
            webView.evaluateJavascript(script) {
                result = it
                done.countDown()
            }
        }
        done.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)
        return result
    }

    private fun View.findWebView(): WebView? = when (this) {
        is WebView -> this
        is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findWebView() }
        else -> null
    }

    private fun waitUntil(condition: () -> Boolean): Boolean {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TIMEOUT_MS)
        while (System.nanoTime() < deadline) {
            if (condition()) return true
            Thread.sleep(POLL_MS)
        }
        return false
    }

    private companion object {
        const val TIMEOUT_MS = 30_000L
        const val SETTLE_MS = 2_500L
        const val POLL_MS = 100L
        val OTHER_CHANGES = arrayOf(
            "wm density 300",
            "cmd uimode night yes",
            "cmd uimode night no",
            "settings put system font_scale 1.3",
        )
    }
}
