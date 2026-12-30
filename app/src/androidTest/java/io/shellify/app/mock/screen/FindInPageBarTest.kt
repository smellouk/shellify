package io.shellify.app.mock.screen

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.shellify.app.core.engine.FindInPageResult
import io.shellify.app.presentation.theme.ShellifyTheme
import io.shellify.app.presentation.webview.FindInPage
import io.shellify.app.presentation.webview.FindInPageBar
import io.shellify.core.ui.R
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FindInPageBarTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private var state by mutableStateOf(FindInPage())
    private val directions = mutableListOf<Boolean>()
    private var closed = 0

    @Before
    fun setUp() = composeTestRule.setContent {
        ShellifyTheme {
            FindInPageBar(
                state = state,
                onQueryChanged = { state = state.copy(query = it) },
                onNext = { directions += it },
                onClose = { closed++ },
            )
        }
    }

    @Test
    fun buttonsWaitForAMatch() {
        composeTestRule.onNode(hasSetTextAction()).performTextInput("shell")
        composeTestRule.runOnIdle { assertEquals("shell", state.query) }
        button(R.string.webview_find_next).assertIsNotEnabled()
        button(R.string.webview_find_previous).assertIsNotEnabled()

        state = state.copy(result = FindInPageResult(current = 1, total = 2))
        composeTestRule.onNode(hasContentDescription(context.getString(R.string.webview_find_count_spoken, 1, 2)), useUnmergedTree = true)
            .assertExists()
        button(R.string.webview_find_next).assertIsEnabled().performClick()
        button(R.string.webview_find_previous).performClick()
        composeTestRule.onNode(hasSetTextAction()).performImeAction()
        composeTestRule.runOnIdle { assertEquals(listOf(true, false, true), directions) }
    }

    @Test
    fun closeButton_closes() {
        button(R.string.webview_find_close).performClick()
        composeTestRule.runOnIdle { assertEquals(1, closed) }
    }

    private fun button(@StringRes label: Int) = composeTestRule.onNode(hasContentDescription(context.getString(label)))
}
