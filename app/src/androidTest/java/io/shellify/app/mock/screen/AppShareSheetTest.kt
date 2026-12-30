package io.shellify.app.mock.screen

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.shellify.app.presentation.share.AppShareSheet
import io.shellify.app.presentation.theme.ShellifyTheme
import io.shellify.core.ui.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class AppShareSheetTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val chooser = FakeChooser()

    @Before
    fun setUp() = instrumentation.addMonitor(chooser)

    @After
    fun tearDown() = instrumentation.removeMonitor(chooser)

    @Test
    fun websiteAddress_isSharedWithoutAShellifyLink() {
        composeTestRule.setContent {
            ShellifyTheme { AppShareSheet(appName = "GitHub", appUrl = PAGE, onDismiss = {}) }
        }
        composeTestRule.onNodeWithText(instrumentation.targetContext.getString(R.string.share_website_address)).performClick()

        val opened = chooser.opened.poll(WAIT_SECONDS, TimeUnit.SECONDS)
        assertNotNull("Share sheet must open", opened)
        @Suppress("DEPRECATION") // The typed overload needs API 33.
        val send = opened!!.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(PAGE, send.getStringExtra(Intent.EXTRA_TEXT))
    }

    /** Records the share sheet instead of opening it. */
    private class FakeChooser : Instrumentation.ActivityMonitor() {
        val opened = LinkedBlockingQueue<Intent>()

        override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
            if (intent.action != Intent.ACTION_CHOOSER) return null
            opened.add(intent)
            return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
        }
    }

    private companion object {
        const val PAGE = "https://github.com"
        const val WAIT_SECONDS = 10L
    }
}
