package io.shellify.app.core.pwa

import io.mockk.every
import io.mockk.mockk
import io.shellify.app.core.theme.ThemeManager
import io.shellify.app.domain.model.UserAgentMode
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FaviconUserAgentTest {

    private val sent = mutableSetOf<String?>()
    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        sent += chain.request().header("User-Agent")
        throw IOException("offline")
    }.build()

    private fun sentFor(mode: UserAgentMode): Set<String?> = runBlocking {
        val themeManager = mockk<ThemeManager> { every { defaultUaMode } returns flowOf(mode) }
        sent.clear()
        FaviconFetcher(RuntimeEnvironment.getApplication(), themeManager, client) { 160 }.fetch(null, "https://site.test", "iso")
        sent.toSet()
    }

    @Test
    fun `icons are requested by the browser that the site sees in its app`() {
        assertEquals(setOf(UserAgentMode.CHROME_MOBILE.uaString(160)), sentFor(UserAgentMode.DEFAULT))
        assertEquals(setOf(UserAgentMode.CHROME_DESKTOP.uaString(160)), sentFor(UserAgentMode.CHROME_DESKTOP))
        assertEquals(setOf(UserAgentMode.SAFARI_MOBILE.uaString(160)), sentFor(UserAgentMode.SAFARI_MOBILE))
    }
}
