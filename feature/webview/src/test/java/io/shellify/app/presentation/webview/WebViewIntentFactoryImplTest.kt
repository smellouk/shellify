package io.shellify.app.presentation.webview

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WebViewIntentFactoryImplTest {

    private val context: Context = RuntimeEnvironment.getApplication()

    @Test
    fun `link opens the saved app by id`() {
        val intent = WebViewIntentFactoryImpl().openLinkIntent(context, appId = 7L, url = "https://example.com/a")

        assertEquals(7L, intent.getLongExtra(WebViewActivity.EXTRA_APP_ID, -1L))
        assertEquals("https://example.com/a", intent.getStringExtra(WebViewActivity.EXTRA_LINK_URL))
        assertNull("A preview would drop the app's settings", intent.getStringExtra(WebViewActivity.EXTRA_PREVIEW_URL))
    }

    /** Android finds the open task by component and data, so both intents must agree on them. */
    @Test
    fun `link goes to the task the app is already open in`() {
        val launch = WebViewActivity.launchIntent(context, 7L)
        val link = WebViewIntentFactoryImpl().openLinkIntent(context, appId = 7L, url = "https://example.com/a")

        assertTrue(launch.filterEquals(link))
        assertEquals(Intent.FLAG_ACTIVITY_NEW_DOCUMENT, link.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
        assertEquals(0, link.flags and Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
    }

    /** What is left of the intent when Android rebuilds the task after an update or a restart of the phone. */
    @Test
    fun `an app task without extras still knows its app`() {
        val rebuilt = WebViewActivity.launchIntent(context, 7L).replaceExtras(null as Bundle?)

        assertEquals(7L, WebViewActivity.appIdOf(rebuilt))
    }

    @Test
    fun `the extra wins and other addresses name no app`() {
        assertEquals(7L, WebViewActivity.appIdOf(WebViewActivity.launchIntent(context, 7L)))
        assertEquals(-1L, WebViewActivity.appIdOf(WebViewActivity.previewIntent(context, "https://example.com/7", "Example", false)))
        assertEquals(-1L, WebViewActivity.appIdOf(Intent().setData(Uri.parse("https://app/7"))))
        assertEquals(-1L, WebViewActivity.appIdOf(Intent().setData(Uri.parse("shellify://app/x"))))
    }
}
