package io.shellify.app.screenshot

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import io.shellify.app.core.theme.ThemeManager
import io.shellify.app.presentation.onboarding.WhatsNewScreen
import io.shellify.app.presentation.theme.ShellifyTheme
import io.shellify.core.ui.R
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WhatsNewScreenScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun whatsNewScreen_defaultState() = capture()

    @Test
    @Config(qualifiers = ALL_ENTRIES)
    fun whatsNewScreen_allEntries() = capture()

    @Test
    @Config(qualifiers = "+ar-ldrtl-$ALL_ENTRIES")
    fun whatsNewScreen_allEntries_arabic() = capture()

    @Test
    fun whatsNewScreen_updateFrom150() = capture(seenVersion = ThemeManager.WHATS_NEW_VERSION_1_5_0)

    @Test
    @Config(qualifiers = ALL_ENTRIES)
    fun updateFrom143_showsTheNewsOfBothReleases() {
        setScreen(NEWS_OF_1_4_3)
        newsOf150.forEach { composeRule.onNodeWithText(text(it)).assertExists() }
        composeRule.onNodeWithText(text(R.string.whats_new_changed_tor_privacy_title)).assertExists()
    }

    @Test
    @Config(qualifiers = ALL_ENTRIES)
    fun updateFrom150_showsOnlyTheNewsAfterIt() {
        setScreen(ThemeManager.WHATS_NEW_VERSION_1_5_0)
        newsOf150.forEach { composeRule.onNodeWithText(text(it)).assertDoesNotExist() }
        composeRule.onNodeWithText(text(R.string.whats_new_changed_tor_privacy_title)).assertExists()
    }

    private fun capture(seenVersion: Int = NEWS_OF_1_4_3) {
        setScreen(seenVersion)
        composeRule.onRoot().captureRoboImage()
    }

    private fun text(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    private fun setScreen(seenVersion: Int) {
        composeRule.setContent {
            ShellifyTheme {
                WhatsNewScreen(seenVersion = seenVersion, onDismissed = {})
            }
        }
    }

    private companion object {
        const val NEWS_OF_1_4_3 = 2

        val newsOf150 = listOf(
            R.string.whats_new_changed_backup_title,
            R.string.whats_new_changed_tor_title,
            R.string.whats_new_features_heading,
            R.string.whats_new_downloads_title,
            R.string.whats_new_tor_title,
        )

        /** High enough for the whole list without scrolling. */
        const val ALL_ENTRIES = "w411dp-h2000dp-xhdpi"
    }
}
