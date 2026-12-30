package io.shellify.app.e2e

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.shellify.app.core.theme.ThemeManager
import io.shellify.app.presentation.onboarding.WhatsNewScreen
import io.shellify.app.presentation.theme.ShellifyTheme
import io.shellify.core.ui.R as CoreUiR
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compose-content instrumented tests for [WhatsNewScreen].
 *
 * Covered scenarios:
 *  - Title is displayed
 *  - The changes in behavior come first: visible without scrolling, each row reachable
 *  - Users of 1.5.0 only see what came after it
 *  - The feature rows are reachable and displayed
 *  - "Got it" button calls onDismissed
 */
@RunWith(AndroidJUnit4::class)
class WhatsNewE2ETest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun setScreen(seenVersion: Int = 0, onDismissed: () -> Unit = {}) {
        composeRule.setContent {
            ShellifyTheme {
                WhatsNewScreen(seenVersion = seenVersion, onDismissed = onDismissed)
            }
        }
    }

    @Test
    fun title_isDisplayed() {
        setScreen()
        composeRule
            .onNodeWithText(context.getString(CoreUiR.string.whats_new_title))
            .assertIsDisplayed()
    }

    @Test
    fun subtitle_isDisplayed() {
        setScreen()
        composeRule
            .onNodeWithText(context.getString(CoreUiR.string.whats_new_subtitle))
            .assertIsDisplayed()
    }

    @Test
    fun changedBehavior_isVisibleWithoutScrolling() {
        setScreen()
        composeRule
            .onNodeWithText(context.getString(CoreUiR.string.whats_new_changed_heading))
            .assertIsDisplayed()
    }

    @Test
    fun changedBehaviorRows_areDisplayed() {
        setScreen()
        listOf(
            CoreUiR.string.whats_new_changed_backup_title,
            CoreUiR.string.whats_new_changed_schedule_title,
            CoreUiR.string.whats_new_changed_ad_blocking_title,
            CoreUiR.string.whats_new_changed_user_agent_title,
            CoreUiR.string.whats_new_changed_tor_title,
            CoreUiR.string.whats_new_changed_tor_privacy_title,
        ).forEach { title ->
            composeRule
                .onNodeWithText(context.getString(title))
                .performScrollTo()
                .assertIsDisplayed()
        }
    }

    @Test
    fun updateFrom150_showsOnlyTheNewsAfterIt() {
        setScreen(seenVersion = ThemeManager.WHATS_NEW_VERSION_1_5_0)
        composeRule
            .onNodeWithText(context.getString(CoreUiR.string.whats_new_changed_tor_privacy_title))
            .performScrollTo()
            .assertIsDisplayed()
        composeRule
            .onNodeWithText(context.getString(CoreUiR.string.whats_new_features_heading))
            .assertDoesNotExist()
        composeRule
            .onNodeWithText(context.getString(CoreUiR.string.whats_new_changed_backup_title))
            .assertDoesNotExist()
    }

    @Test
    fun sharedSignInRow_isDisplayed() {
        setScreen()
        composeRule
            .onNodeWithText(context.getString(CoreUiR.string.whats_new_shared_sign_in_title))
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun downloadsRow_isDisplayed() {
        setScreen()
        composeRule
            .onNodeWithText(context.getString(CoreUiR.string.whats_new_downloads_title))
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun passkeysRow_isDisplayed() {
        setScreen()
        composeRule
            .onNodeWithText(context.getString(CoreUiR.string.whats_new_passkeys_title))
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun linksRow_isDisplayed() {
        setScreen()
        composeRule
            .onNodeWithText(context.getString(CoreUiR.string.whats_new_links_title))
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun torRow_isDisplayed() {
        setScreen()
        composeRule
            .onNodeWithText(context.getString(CoreUiR.string.whats_new_tor_title))
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun gotItButton_callsOnDismissed() {
        var dismissed = false
        setScreen(onDismissed = { dismissed = true })
        composeRule
            .onNodeWithText(context.getString(CoreUiR.string.whats_new_got_it))
            .performClick()
        assertTrue(dismissed)
    }
}
