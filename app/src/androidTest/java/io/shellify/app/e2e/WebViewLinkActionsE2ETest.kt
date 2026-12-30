package io.shellify.app.e2e

import android.app.Activity
import android.app.Instrumentation
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.LockType
import io.shellify.app.domain.model.WebApp
import io.shellify.app.presentation.webview.WebViewActivity
import io.shellify.app.presentation.webview.WebViewServiceProvider
import io.shellify.app.util.LocalTestServer
import io.shellify.core.ui.R as CoreUiR
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Share, copy, open in browser and open link from the control center, on both real engines. The start page changes its
 * own address with `history.pushState`, as single-page apps do, then reports that to a local server.
 *
 * GeckoView tests skip where the Gecko runtime is not installed, as in [WebViewPopupE2ETest].
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class WebViewLinkActionsE2ETest {

    @get:Rule
    val composeTestRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext
    private val provider get() = context.applicationContext as WebViewServiceProvider
    private val otherApps = FakeOtherApps()
    private val server = LocalTestServer { request ->
        when (request.path) {
            "/" -> LocalTestServer.Response(SINGLE_PAGE_APP.toByteArray())
            else -> LocalTestServer.Response(PLAIN_PAGE.toByteArray())
        }
    }

    @Before
    fun setUp() = instrumentation.addMonitor(otherApps)

    @After
    fun tearDown() {
        instrumentation.removeMonitor(otherApps)
        WebViewActivity.webAppOverride = null
        runBlocking { provider.passwordManager.clearPassword() }
        server.close()
    }

    @Test
    fun systemWebView_share_sendsTheAddressAfterInPageNavigation() = shareSendsCurrentAddress(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_share_sendsTheAddressAfterInPageNavigation() = shareSendsCurrentAddress(EngineType.GECKOVIEW)

    @Test
    fun systemWebView_copy_putsTheAddressOnTheClipboard() = copyPutsAddressOnClipboard(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_copy_putsTheAddressOnTheClipboard() = copyPutsAddressOnClipboard(EngineType.GECKOVIEW)

    @Test
    fun systemWebView_openInBrowser_leavesShellify() = openInBrowserLeavesShellify(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_openInBrowser_leavesShellify() = openInBrowserLeavesShellify(EngineType.GECKOVIEW)

    @Test
    fun systemWebView_openLink_loadsItInTheSameApp() = openLinkLoadsInTheSameApp(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_openLink_loadsItInTheSameApp() = openLinkLoadsInTheSameApp(EngineType.GECKOVIEW)

    @Test
    fun systemWebView_openLink_refusesAScript() = openLinkRefusesAScript(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_openLink_refusesAScript() = openLinkRefusesAScript(EngineType.GECKOVIEW)

    /** The page is not even requested before unlocking, and nothing on screen can reveal its address. */
    @Test
    fun lockedApp_offersNoLinkActions() {
        // Without a stored password, a password lock lets everyone in.
        runBlocking { provider.passwordManager.setPassword(PASSWORD) }
        val url = server.baseUrl + "/"
        WebViewActivity.webAppOverride = WebApp(name = APP_NAME, url = url, lockType = LockType.PASSWORD)
        launch(url).use {
            composeTestRule.waitUntilExactlyOneExists(hasSetTextAction(), WAIT_MS)
            assertNull("A locked app must not load", server.awaitRequest("GET", "/", timeoutSeconds = 3))
            composeTestRule.onNode(controlsButton).assertDoesNotExist()

            composeTestRule.onNode(hasSetTextAction()).performTextInput(PASSWORD)
            tap(hasText(text(CoreUiR.string.webview_unlock_button)))
            assertNotNull("Unlocking must load the page", server.awaitRequest("GET", "/", timeoutSeconds = 30))
        }
    }

    // ── Scenarios ───────────────────────────────────────────────────────────────

    private fun shareSendsCurrentAddress(engine: EngineType) = open(engine).use {
        tapAction(CoreUiR.string.webview_share)
        val chooser = otherApps.opened.poll(WAIT_MS, TimeUnit.MILLISECONDS)
        assertNotNull("Share sheet must open", chooser)
        @Suppress("DEPRECATION") // The typed overload needs API 33.
        val send = chooser!!.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("text/plain", send.type)
        assertEquals(server.baseUrl + ROUTE, send.getStringExtra(Intent.EXTRA_TEXT))
    }

    private fun copyPutsAddressOnClipboard(engine: EngineType) = open(engine).use { scenario ->
        tapAction(CoreUiR.string.webview_link_copy)
        composeTestRule.waitUntil(WAIT_MS) { clipboardText(scenario) == server.baseUrl + ROUTE }
    }

    private fun openInBrowserLeavesShellify(engine: EngineType) = open(engine).use {
        tapAction(CoreUiR.string.webview_open_in_browser)
        val started = otherApps.opened.poll(WAIT_MS, TimeUnit.MILLISECONDS)
        assertNotNull("A browser must be started", started)
        // Without a default browser, the user chooses first.
        @Suppress("DEPRECATION") // The typed overload needs API 33.
        val view = started!!.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: started
        assertEquals(Intent.ACTION_VIEW, view.action)
        assertEquals(server.baseUrl + ROUTE, view.dataString)
        assertNotNull("The browser must be named", view.`package`)
        assertNotEquals(context.packageName, view.`package`)
    }

    private fun openLinkLoadsInTheSameApp(engine: EngineType) = open(engine).use {
        submitLink(server.baseUrl + "/typed")
        assertNotNull("The typed page must load in the app", server.awaitRequest("GET", "/typed"))
    }

    private fun openLinkRefusesAScript(engine: EngineType) = open(engine).use {
        submitLink("javascript:fetch('/script-ran',{method:'POST'})")
        composeTestRule.waitUntilExactlyOneExists(hasText(text(CoreUiR.string.webview_link_error_scheme)), WAIT_MS)
        assertNull("The script must not run", server.awaitRequest("POST", "/script-ran", timeoutSeconds = 3))
    }

    // ── Helpers ─────────────────────────────────────────────────────────────────

    private val controlsButton: SemanticsMatcher get() = hasContentDescription(text(CoreUiR.string.webview_controls_fab_cd))

    /** Opens the single-page app and waits until it has changed its own address. */
    private fun open(engine: EngineType): ActivityScenario<WebViewActivity> {
        if (engine == EngineType.GECKOVIEW) {
            assumeTrue("GeckoView runtime not installed", provider.geckoEngineManager.isInstalled())
            provider.injectAndLoadGeckoView()
        }
        val url = server.baseUrl + "/"
        WebViewActivity.webAppOverride = WebApp(name = APP_NAME, url = url, engineType = engine)
        val scenario = launch(url)
        assertNotNull("Page must change its address", server.awaitRequest("POST", "/navigated", timeoutSeconds = 30))
        return scenario
    }

    private fun launch(url: String): ActivityScenario<WebViewActivity> =
        ActivityScenario.launch(WebViewActivity.previewIntent(context, url, APP_NAME, allowHttp = false))

    private fun tapAction(@StringRes label: Int) {
        tap(controlsButton)
        composeTestRule.waitUntilExactlyOneExists(hasText(text(label)), WAIT_MS)
        composeTestRule.onNode(hasText(text(label))).performScrollTo().performClick()
    }

    private fun submitLink(link: String) {
        tapAction(CoreUiR.string.webview_link_open)
        composeTestRule.waitUntilExactlyOneExists(hasSetTextAction(), WAIT_MS)
        composeTestRule.onNode(hasSetTextAction()).performTextInput(link)
        tap(hasText(text(CoreUiR.string.webview_link_dialog_confirm)))
    }

    private fun tap(matcher: SemanticsMatcher) {
        composeTestRule.waitUntilExactlyOneExists(matcher, WAIT_MS)
        composeTestRule.onNode(matcher).performClick()
    }

    private fun text(@StringRes id: Int): String = context.getString(id)

    /** Android 10 and later let only the focused app read the clipboard, so this may be null at first. */
    private fun clipboardText(scenario: ActivityScenario<WebViewActivity>): String? {
        var copied: String? = null
        scenario.onActivity { activity ->
            copied = activity.getSystemService(ClipboardManager::class.java).primaryClip
                ?.getItemAt(0)?.text?.toString()
        }
        return copied
    }

    /** Records the share sheet or the browser instead of opening it. */
    private class FakeOtherApps : Instrumentation.ActivityMonitor() {
        val opened = LinkedBlockingQueue<Intent>()

        override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
            if (intent.action != Intent.ACTION_CHOOSER && intent.action != Intent.ACTION_VIEW) return null
            opened.add(intent)
            return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
        }
    }

    private companion object {
        const val APP_NAME = "Link Test"
        const val PASSWORD = "link-actions-test"
        const val WAIT_MS = 15_000L
        const val ROUTE = "/route?item=7#part"

        const val PLAIN_PAGE = "<!doctype html><meta name=viewport content='width=device-width'><p>Page</p>"

        const val SINGLE_PAGE_APP = """
            <!doctype html><meta name=viewport content='width=device-width'><p>Start</p>
            <script>
              window.addEventListener('load', () => setTimeout(() => {
                history.pushState(null, '', '$ROUTE');
                fetch('/navigated', { method: 'POST' });
              }, 200));
            </script>
        """
    }
}
