package io.shellify.app.screenshot

import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import io.shellify.app.core.engine.AdBlockAddon.UBLOCK_ORIGIN
import io.shellify.app.core.engine.AdBlockAddonState
import io.shellify.app.core.engine.AdBlockAddonState.Failure
import io.shellify.app.core.engine.AdBlockAddonState.Work
import io.shellify.app.core.engine.AdBlockFailure
import io.shellify.app.core.engine.AdBlockTask
import io.shellify.app.presentation.settings.components.AdBlockerItem
import io.shellify.app.core.theme.ThemeMode
import io.shellify.app.presentation.theme.ShellifyTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AdBlockerItemScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val withUblock = AdBlockAddonState(choice = UBLOCK_ORIGIN, installed = mapOf(UBLOCK_ORIGIN to "1.78.2"))

    private fun capture(state: AdBlockAddonState, theme: ThemeMode = ThemeMode.LIGHT) {
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            ShellifyTheme(themeMode = theme) { Surface { AdBlockerItem(state, {}, {}, {}, {}) } }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun builtIn() = capture(AdBlockAddonState())

    @Test
    fun oneInstalled() = capture(withUblock.copy(nothingNewer = UBLOCK_ORIGIN))

    @Test
    fun oneInstalledDark() = capture(withUblock, theme = ThemeMode.DARK)

    @Test
    fun installing() = capture(AdBlockAddonState(work = Work(UBLOCK_ORIGIN, AdBlockTask.INSTALL)))

    @Test
    fun installFailed() = capture(AdBlockAddonState(failure = Failure(UBLOCK_ORIGIN, AdBlockFailure.NETWORK)))

    @Test
    fun missingAfterRestore() = capture(AdBlockAddonState(failure = Failure(UBLOCK_ORIGIN, AdBlockFailure.NOT_RESTORED)))

    @Test
    fun updateRefused() = capture(withUblock.copy(failure = Failure(UBLOCK_ORIGIN, AdBlockFailure.NEW_PERMISSIONS)))

    @Test
    fun pausedByTor() = capture(withUblock.copy(isPausedByRoute = true))

    @Test
    @Config(qualifiers = "ar-ldrtl-w411dp-h891dp")
    fun oneInstalledArabic() = capture(withUblock)
}
