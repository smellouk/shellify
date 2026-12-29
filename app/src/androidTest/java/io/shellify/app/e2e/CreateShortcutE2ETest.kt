package io.shellify.app.e2e

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.shellify.app.ShellifyApplication
import io.shellify.app.core.shortcut.PwaShortcutManager
import io.shellify.app.domain.model.LockType
import io.shellify.app.domain.model.WebApp
import io.shellify.app.presentation.shortcut.CreateShortcutActivity
import io.shellify.app.presentation.shortcut.ShortcutActivity
import io.shellify.core.ui.R as CoreUiR
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The picker a launcher opens from its own menu, driven with the real database and shortcut service. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class CreateShortcutE2ETest {

    @get:Rule
    val composeTestRule = createEmptyComposeRule()

    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val app get() = context.applicationContext as ShellifyApplication
    private lateinit var picked: WebApp
    private lateinit var other: WebApp

    @Before
    fun setUp() = runBlocking {
        picked = insert(WebApp(name = "Picked app", url = "https://picked.test", lockType = LockType.PASSWORD))
        other = insert(WebApp(name = "Other app", url = "https://other.test"))
    }

    @After
    fun tearDown() = runBlocking {
        app.deleteWebApp(picked)
        app.deleteWebApp(other)
    }

    @Test
    fun launchersCanFindThePicker() {
        val found = context.packageManager.queryIntentActivities(createShortcutIntent(), 0)
        assertEquals(CreateShortcutActivity::class.java.name, found.single().activityInfo.name)
    }

    @Test
    fun pickingAnApp_returnsTheSameShortcutAsAnInAppOne() {
        launch(createShortcutIntent()).use { scenario ->
            pick(picked)
            val result = scenario.result
            assertEquals(Activity.RESULT_OK, result.resultCode)
            @Suppress("DEPRECATION") // The typed overload needs API 33.
            val target = result.resultData.getParcelableExtra<Intent>(Intent.EXTRA_SHORTCUT_INTENT)!!
            // The trampoline, not the web view, so the lock and isolation of the app apply.
            assertEquals(ShortcutActivity::class.java.name, target.component?.className)
            assertEquals(picked.id, target.getLongExtra(PwaShortcutManager.EXTRA_APP_ID, -1))
            assertEquals(setOf(PwaShortcutManager.EXTRA_APP_ID), target.extras?.keySet())
        }
        val saved = runBlocking { app.getWebApps().first() }.associateBy { it.id }
        assertTrue(saved.getValue(picked.id).hasLauncherShortcut)
        assertTrue(!saved.getValue(other.id).hasLauncherShortcut)
    }

    /** Removing a shortcut disables its id, and the system refuses to hand out a disabled one. */
    @Test
    fun pickingAnApp_worksAfterItsShortcutWasRemoved() {
        PwaShortcutManager.removeShortcut(context, picked)
        launch(createShortcutIntent()).use { scenario ->
            pick(picked)
            assertEquals(Activity.RESULT_OK, scenario.result.resultCode)
        }
    }

    @Test
    fun closing_returnsNothing() {
        launch(createShortcutIntent()).use { scenario ->
            val close = hasContentDescription(context.getString(CoreUiR.string.common_cancel))
            composeTestRule.waitUntilExactlyOneExists(close, WAIT_MS)
            composeTestRule.onNode(close).performClick()
            assertEquals(Activity.RESULT_CANCELED, scenario.result.resultCode)
            assertNull(scenario.result.resultData)
        }
    }

    @Test
    fun anotherAction_showsNothing() {
        launch(Intent(context, CreateShortcutActivity::class.java)).use { scenario ->
            assertEquals(Activity.RESULT_CANCELED, scenario.result.resultCode)
            assertNull(scenario.result.resultData)
        }
    }

    private fun createShortcutIntent() = Intent(Intent.ACTION_CREATE_SHORTCUT).setPackage(context.packageName)

    private fun launch(intent: Intent): ActivityScenario<CreateShortcutActivity> =
        ActivityScenario.launchActivityForResult(
            intent.setClass(context, CreateShortcutActivity::class.java),
        )

    private fun pick(webApp: WebApp) {
        composeTestRule.waitUntilExactlyOneExists(hasScrollToNodeAction(), WAIT_MS)
        composeTestRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(webApp.name))
        composeTestRule.onNode(hasText(webApp.name)).performClick()
    }

    private suspend fun insert(webApp: WebApp): WebApp = webApp.copy(id = app.saveWebApp(webApp))

    private companion object {
        const val WAIT_MS = 15_000L
    }
}
