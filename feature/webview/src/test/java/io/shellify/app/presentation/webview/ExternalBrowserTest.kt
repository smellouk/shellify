package io.shellify.app.presentation.webview

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ExternalBrowserTest {

    private val asked = slot<Intent>()
    private val packages = mockk<PackageManager>()
    private val context = mockk<Context> {
        every { packageName } returns SHELLIFY
        every { packageManager } returns packages
    }
    private val browser = ExternalBrowser(context)

    private fun install(vararg names: String, default: String? = ANDROID_CHOOSER) {
        every { packages.queryIntentActivities(capture(asked), any<Int>()) } returns names.map(::activityOf)
        every { packages.resolveActivity(any(), any<Int>()) } returns default?.let(::activityOf)
    }

    private fun activityOf(name: String) =
        ResolveInfo().apply { activityInfo = ActivityInfo().apply { packageName = name } }

    @Test
    fun `without a browser there is nothing to start`() {
        install(default = null)
        assertNull(browser.intentFor(PAGE))
    }

    @Test
    fun `Shellify never opens the page itself`() {
        install(SHELLIFY, default = SHELLIFY)
        assertNull(browser.intentFor(PAGE))
        install(SHELLIFY, "org.example.browser", default = SHELLIFY)
        assertEquals("org.example.browser", browser.intentFor(PAGE)?.`package`)
    }

    @Test
    fun `the default browser is used when there are several`() {
        install("org.example.first", "org.example.second", default = "org.example.second")
        val intent = browser.intentFor(PAGE)!!
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals(Uri.parse(PAGE), intent.data)
        assertEquals("org.example.second", intent.`package`)
    }

    @Test
    fun `without a default the user chooses among all browsers`() {
        // One browser can answer with several activities.
        install("org.example.first", "org.example.first", "org.example.second")
        val chooser = browser.intentFor(PAGE)!!
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        assertEquals(listOf("org.example.first", "org.example.second"), packagesIn(chooser))
    }

    @Test
    fun `an app for the links of one site is not taken for a browser`() {
        install("org.example.browser")
        browser.intentFor(PAGE)
        fun matches(filter: IntentFilter) = filter.match(null, asked.captured, false, null) >= 0
        assertTrue(matches(webFilter()))
        assertTrue(!matches(webFilter().apply { addDataAuthority("example.com", null) }))
    }

    private fun webFilter() = IntentFilter(Intent.ACTION_VIEW).apply {
        addCategory(Intent.CATEGORY_BROWSABLE)
        addDataScheme("https")
    }

    @Suppress("DEPRECATION") // The typed overloads need API 33.
    private fun packagesIn(chooser: Intent): List<String?> {
        val first = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        val others = chooser.getParcelableArrayExtra(Intent.EXTRA_INITIAL_INTENTS)!!.map { it as Intent }
        return (listOf(first) + others).map { it.`package` }
    }

    private companion object {
        const val PAGE = "https://example.com/page?item=7#part"
        const val SHELLIFY = "io.shellify.app"
        const val ANDROID_CHOOSER = "android"
    }
}
