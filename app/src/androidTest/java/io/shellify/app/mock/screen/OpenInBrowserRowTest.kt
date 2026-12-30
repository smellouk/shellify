package io.shellify.app.mock.screen

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.shellify.app.domain.model.WebApp
import io.shellify.app.presentation.theme.ShellifyTheme
import io.shellify.app.presentation.webview.WebViewControlCenterSheet
import io.shellify.core.ui.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** "Open in browser" leaves the isolation of an app, so each kind of app offers it differently. */
@RunWith(AndroidJUnit4::class)
class OpenInBrowserRowTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val app = WebApp(id = 1L, name = "Test", url = "https://example.com")
    private var opened = 0

    @Test
    fun plainApp_opensAtOnce() {
        show(app)
        tapRow()
        composeTestRule.runOnIdle { assertEquals(1, opened) }
    }

    @Test
    fun incognitoApp_asksFirst() {
        show(app.copy(alwaysIncognito = true))
        tapRow()
        node(R.string.webview_browser_incognito_title).assertExists()
        composeTestRule.runOnIdle { assertEquals(0, opened) }

        node(R.string.common_cancel).performClick()
        composeTestRule.runOnIdle { assertEquals(0, opened) }
    }

    @Test
    fun torApp_doesNotOfferIt() {
        show(app.copy(useTor = true))
        node(R.string.webview_open_in_browser).assertDoesNotExist()
    }

    private fun node(@StringRes text: Int) = composeTestRule.onNode(hasText(context.getString(text)))

    private fun tapRow() {
        node(R.string.webview_open_in_browser).performScrollTo().performClick()
    }

    private fun show(webApp: WebApp) = composeTestRule.setContent {
        ShellifyTheme {
            WebViewControlCenterSheet(
                pwaApp = webApp,
                hasGlobalPassword = true,
                onAdBlockChanged = {},
                onTranslateChanged = {},
                onFullscreenChanged = {},
                onLockChanged = {},
                onClearData = {},
                onNetworkLogClick = {},
                onOpenInBrowser = { opened++ },
            )
        }
    }
}
