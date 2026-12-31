package io.shellify.app.webview

import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import io.shellify.app.presentation.theme.ShellifyTheme
import io.shellify.app.presentation.webview.FindInPage
import io.shellify.app.presentation.webview.FindInPageBar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FindInPageKeyboardTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `the keyboard is asked not to learn what is searched`() {
        lateinit var view: View
        composeTestRule.setContent {
            view = LocalView.current
            ShellifyTheme { FindInPageBar(state = FindInPage(), onQueryChanged = {}, onNext = {}, onClose = {}) }
        }
        composeTestRule.waitForIdle()

        // What Android does when the field, which takes the focus by itself, opens the keyboard.
        val info = EditorInfo()
        val connection = composeTestRule.runOnUiThread { view.onCreateInputConnection(info) }

        assertNotNull("The field must have the focus", connection)
        assertNotEquals(0, info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        assertEquals(EditorInfo.IME_ACTION_SEARCH, info.imeOptions and EditorInfo.IME_MASK_ACTION)
    }
}
