package io.shellify.app.shortcut

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutManager
import androidx.test.core.app.ApplicationProvider
import io.shellify.app.core.shortcut.PwaShortcutManager
import io.shellify.app.domain.model.WebApp
import io.shellify.app.presentation.shortcut.ShortcutActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Lives in `app` because `core:shortcut` has no Robolectric and the target activity is a feature. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShortcutResultIntentTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val webApp = WebApp(id = 7L, name = "News", url = "https://news.test")

    @Before
    fun setUp() {
        PwaShortcutManager.init(ShortcutActivity::class.java)
        shadowOf(context.getSystemService(ShortcutManager::class.java)).setIsRequestPinShortcutSupported(true)
    }

    @Test
    @Suppress("DEPRECATION") // The typed overload needs API 33.
    fun `the result opens the picked app through the trampoline and holds nothing else about it`() {
        val result = PwaShortcutManager.createShortcutResultIntent(context, webApp)
        assertNotNull(result)
        val target = result!!.getParcelableExtra<Intent>(Intent.EXTRA_SHORTCUT_INTENT)!!
        assertEquals(ShortcutActivity::class.java.name, target.component?.className)
        assertEquals(setOf(PwaShortcutManager.EXTRA_APP_ID), target.extras?.keySet())
        assertEquals(7L, target.getLongExtra(PwaShortcutManager.EXTRA_APP_ID, -1))
        assertNull(target.data)
        assertEquals("News", result.getStringExtra(Intent.EXTRA_SHORTCUT_NAME))
    }
}
