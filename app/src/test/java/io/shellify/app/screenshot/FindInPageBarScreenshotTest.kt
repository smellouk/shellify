package io.shellify.app.screenshot

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import io.shellify.app.core.engine.FindInPageResult
import io.shellify.app.core.theme.ThemeMode
import io.shellify.app.presentation.theme.ShellifyTheme
import io.shellify.app.presentation.webview.FindInPage
import io.shellify.app.presentation.webview.FindInPageBar
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FindInPageBarScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val matches = FindInPage("shell", FindInPageResult(current = 3, total = 12))

    @Test
    fun empty() = capture(FindInPage())

    @Test
    fun matches() = capture(matches)

    @Test
    fun matches_dark() = capture(matches, ThemeMode.DARK)

    @Test
    fun noResults() = capture(FindInPage("shellfish", FindInPageResult(current = 0, total = 0)))

    @Test
    fun moreThanCounted() = capture(FindInPage("e", FindInPageResult(current = 1, total = 1000, hasMore = true)))

    @Test
    @Config(qualifiers = "+ar-ldrtl")
    fun matches_arabic() = capture(matches)

    private fun capture(state: FindInPage, themeMode: ThemeMode = ThemeMode.LIGHT) {
        // The field takes focus on its own; a stopped clock keeps its blinking cursor out of the diff.
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            ShellifyTheme(themeMode = themeMode) {
                FindInPageBar(state = state, onQueryChanged = {}, onNext = {}, onClose = {})
            }
        }
        composeTestRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    private companion object {
        const val SETTLE_MS = 1_000L
    }
}
