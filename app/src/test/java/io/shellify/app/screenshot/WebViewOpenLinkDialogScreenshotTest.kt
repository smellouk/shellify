package io.shellify.app.screenshot

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTextInput
import com.github.takahirom.roborazzi.captureRoboImage
import io.shellify.app.presentation.theme.ShellifyTheme
import io.shellify.app.presentation.webview.OpenLinkDialog
import io.shellify.app.presentation.webview.OpenLinkError
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WebViewOpenLinkDialogScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun empty() = capture(error = null, typed = null)

    @Test
    fun withAddress() = capture(error = null, typed = "example.com/page")

    @Test
    fun unsupportedScheme() = capture(OpenLinkError.UNSUPPORTED_SCHEME, "javascript:alert(1)")

    @Test
    @Config(qualifiers = "+ar")
    fun unsupportedScheme_arabic() = capture(OpenLinkError.UNSUPPORTED_SCHEME, "javascript:alert(1)")

    private fun capture(error: OpenLinkError?, typed: String?) {
        // The field takes focus on its own; a stopped clock keeps its blinking cursor out of the diff.
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            ShellifyTheme {
                OpenLinkDialog(error = error, onTextChanged = {}, onOpen = {}, onDismiss = {})
            }
        }
        composeTestRule.mainClock.advanceTimeBy(SETTLE_MS)
        typed?.let { composeTestRule.onNode(hasSetTextAction()).performTextInput(it) }
        composeTestRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    private companion object {
        const val SETTLE_MS = 1_000L
    }
}
