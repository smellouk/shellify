package io.shellify.app.e2e

import android.content.Context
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
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.WebApp
import io.shellify.app.presentation.webview.WebViewActivity
import io.shellify.app.presentation.webview.WebViewServiceProvider
import io.shellify.app.util.LocalTestServer
import io.shellify.core.ui.R as CoreUiR
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Find in page from the control center, on both real engines and a page from a local server.
 *
 * GeckoView tests skip where the Gecko runtime is not installed, as in [WebViewPopupE2ETest].
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class WebViewFindInPageE2ETest {

    @get:Rule
    val composeTestRule = createEmptyComposeRule()

    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val provider get() = context.applicationContext as WebViewServiceProvider
    private val server = LocalTestServer { LocalTestServer.Response(PAGE.toByteArray()) }

    @After
    fun tearDown() {
        WebViewActivity.webAppOverride = null
        server.close()
    }

    @Test
    fun systemWebView_countsAndMovesThroughTheMatches() = countsAndMoves(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_countsAndMovesThroughTheMatches() = countsAndMoves(EngineType.GECKOVIEW)

    @Test
    fun systemWebView_backClosesTheSearchAndNotTheApp() = backClosesTheSearch(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_backClosesTheSearchAndNotTheApp() = backClosesTheSearch(EngineType.GECKOVIEW)

    private fun countsAndMoves(engine: EngineType): Unit = openSearch(engine).use {
        composeTestRule.onNode(hasSetTextAction()).performTextInput("shell")
        awaitCount(1)
        tap(hasContentDescription(text(CoreUiR.string.webview_find_next)))
        awaitCount(2)
        tap(hasContentDescription(text(CoreUiR.string.webview_find_previous)))
        awaitCount(1)
        // Before the first match comes the last one.
        tap(hasContentDescription(text(CoreUiR.string.webview_find_previous)))
        awaitCount(MATCHES)

        composeTestRule.onNode(hasSetTextAction()).performTextReplacement("nowhere")
        await(hasContentDescription(text(CoreUiR.string.webview_find_no_results)))
    }

    private fun backClosesTheSearch(engine: EngineType): Unit = openSearch(engine).use { scenario ->
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        composeTestRule.waitUntilDoesNotExist(hasSetTextAction(), WAIT_MS)
        scenario.onActivity { assertFalse("The app must stay open", it.isFinishing) }
    }

    private fun openSearch(engine: EngineType): ActivityScenario<WebViewActivity> {
        if (engine == EngineType.GECKOVIEW) {
            assumeTrue("GeckoView runtime not installed", provider.geckoEngineManager.isInstalled())
            provider.injectAndLoadGeckoView()
        }
        val url = server.baseUrl + "/"
        WebViewActivity.webAppOverride = WebApp(name = APP_NAME, url = url, engineType = engine)
        val scenario = ActivityScenario.launch<WebViewActivity>(WebViewActivity.previewIntent(context, url, APP_NAME, allowHttp = false))
        assertNotNull("The page must load", server.awaitRequest("GET", "/", timeoutSeconds = 30))
        tap(hasContentDescription(text(CoreUiR.string.webview_controls_fab_cd)))
        val row = hasText(text(CoreUiR.string.webview_find_in_page))
        composeTestRule.waitUntilExactlyOneExists(row, WAIT_MS)
        composeTestRule.onNode(row).performScrollTo().performClick()
        composeTestRule.waitUntilExactlyOneExists(hasSetTextAction(), WAIT_MS)
        return scenario
    }

    private fun awaitCount(current: Int) =
        await(hasContentDescription(context.getString(CoreUiR.string.webview_find_count_spoken, current, MATCHES)))

    // The count is part of the text field for the merged tree.
    private fun await(matcher: SemanticsMatcher) = composeTestRule.waitUntil(WAIT_MS) {
        composeTestRule.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().size == 1
    }

    private fun tap(matcher: SemanticsMatcher) {
        composeTestRule.waitUntilExactlyOneExists(matcher, WAIT_MS)
        composeTestRule.onNode(matcher).performClick()
    }

    private fun text(@StringRes id: Int): String = context.getString(id)

    private companion object {
        const val APP_NAME = "Find Test"
        const val WAIT_MS = 15_000L
        const val MATCHES = 3

        const val PAGE = """
            <!doctype html><meta name=viewport content='width=device-width'>
            <p>A shell at the top.</p><div style='height:3000px'></div>
            <p>A Shell in the middle.</p><div style='height:3000px'></div>
            <p>The last shell.</p>
        """
    }
}
