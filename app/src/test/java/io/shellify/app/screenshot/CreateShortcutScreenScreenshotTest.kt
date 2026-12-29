package io.shellify.app.screenshot

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import io.shellify.app.domain.model.WebApp
import io.shellify.app.presentation.shortcut.CreateShortcutScreen
import io.shellify.app.presentation.shortcut.CreateShortcutUiState
import io.shellify.app.presentation.theme.ShellifyTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CreateShortcutScreenScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val apps = listOf(
        WebApp(id = 1, name = "GitHub", url = "https://github.com", themeColor = "#24292F"),
        WebApp(id = 2, name = "Spotify", url = "https://open.spotify.com", themeColor = "#1DB954"),
        WebApp(id = 3, name = "Wikipedia", url = "https://en.wikipedia.org/wiki/Main_Page"),
    )

    @Test
    fun withApps() = capture(CreateShortcutUiState(apps = apps, isLoading = false))

    @Test
    fun withError() = capture(CreateShortcutUiState(apps = apps, isLoading = false, hasFailed = true))

    @Test
    fun noApps() = capture(CreateShortcutUiState(isLoading = false))

    @Test
    @Config(qualifiers = "+ar")
    fun noApps_arabic() = capture(CreateShortcutUiState(isLoading = false))

    private fun capture(state: CreateShortcutUiState) {
        composeTestRule.setContent {
            ShellifyTheme { CreateShortcutScreen(state = state, onAppPicked = {}, onClose = {}) }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }
}
