package io.shellify.app.screenshot

import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.shellify.app.core.engine.PagePrompt
import io.shellify.app.core.engine.PagePrompt.Choice.Group
import io.shellify.app.core.engine.PagePrompt.Choice.Option
import io.shellify.app.core.engine.PagePrompt.Choice.Separator
import io.shellify.app.core.engine.PagePrompt.Confirm.Question
import io.shellify.app.core.engine.PagePrompt.DateTime.Type
import io.shellify.app.presentation.theme.ShellifyTheme
import io.shellify.app.presentation.webview.PagePromptDialog
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WebViewPagePromptScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val options = listOf(
        Option("0", "Any fruit"),
        Separator,
        Group("In season"),
        Option("1", "Apple", isSelected = true, isInGroup = true),
        Option("2", "Pear", isInGroup = true),
        Option("3", "Plum (sold out)", isEnabled = false, isInGroup = true),
    )

    @Test
    fun list() = capture(PagePrompt.Choice(null, options) {})

    @Test
    @Config(qualifiers = "+ar")
    fun list_arabic() = capture(PagePrompt.Choice(null, options) {})

    @Test
    fun list_several() = capture(PagePrompt.Choice(null, options, isMultiple = true) {})

    @Test
    fun message() = capture(PagePrompt.Message("example.com", "Your cart was saved.") {})

    @Test
    fun question() = capture(PagePrompt.Confirm("example.com", Question.FROM_PAGE, "Empty the cart?") {})

    @Test
    fun leavePage() = capture(PagePrompt.Confirm(null, Question.LEAVE_PAGE) {})

    @Test
    fun sendAgain() = capture(PagePrompt.Confirm(null, Question.SEND_FORM_AGAIN) {})

    @Test
    fun input() = capture(PagePrompt.Input("example.com", "What is your name?", "Sam") {})

    @Test
    fun date() = capture(PagePrompt.DateTime(null, Type.DATE, "2026-03-09", min = "2026-03-05") {})

    @Test
    fun week() = capture(PagePrompt.DateTime(null, Type.WEEK, "2026-W12") {})

    @Test
    fun month() = capture(PagePrompt.DateTime(null, Type.MONTH, "2026-03", max = "2026-10") {})

    @Test
    fun time() = capture(PagePrompt.DateTime(null, Type.TIME, "14:05") {})

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun date_landscape() = capture(PagePrompt.DateTime(null, Type.DATE, "2026-03-09") {})

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun time_landscape() = capture(PagePrompt.DateTime(null, Type.TIME, "14:05") {})

    @Test
    fun color() = capture(PagePrompt.Color(null, "#3f51b5", emptyList()) {}, colorOptions)

    private fun capture(prompt: PagePrompt<*>, options: RoborazziOptions = screenshotOptions) {
        // A field that takes the focus has a blinking cursor; a stopped clock keeps it out of the diff.
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent { ShellifyTheme { PagePromptDialog(prompt, onDone = {}) } }
        composeTestRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeTestRule.onNode(isDialog()).captureRoboImage(roborazziOptions = options)
    }

    private companion object {
        const val SETTLE_MS = 1_000L
        const val LANDSCAPE = "w820dp-h380dp-land"

        // The edges of the many round swatches get slightly other colors on Linux than on macOS.
        val colorOptions = RoborazziOptions(
            compareOptions = RoborazziOptions.CompareOptions(
                changeThreshold = 0.005f,
                imageComparator = SimpleImageComparator(maxDistance = 0.03f),
            ),
        )
    }
}
