package io.shellify.app.core.isolation

import android.net.Uri
import android.webkit.WebView
import androidx.webkit.Profile
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.After
import org.junit.Before
import org.junit.Test

class WebViewProfileManagerTest {

    private val store = mockk<ProfileStore>(relaxed = true)
    private val webView = mockk<WebView>()

    @Before
    fun setUp() {
        // WebViewCompat parses a Uri while loading, so Uri has to be mocked before it.
        mockkStatic(Uri::class)
        every { Uri.parse(any()) } returns mockk()
        mockkStatic(ProfileStore::class, WebViewCompat::class)
        every { ProfileStore.getInstance() } returns store
        justRun { WebViewCompat.setProfile(any(), any()) }
        every { store.allProfileNames } returns listOf("Default", "pwa_incognito_old", "pwa_cat_1", "pwa_iso-1")
        WebViewProfileManager.hasDeletedLeftovers = false
    }

    @After
    fun tearDown() {
        unmockkAll()
        WebViewProfileManager.hasDeletedLeftovers = false
    }

    @Test
    fun `first profile of a process removes only leftover incognito profiles`() {
        WebViewProfileManager.applyProfile(webView, "cat_1")

        verifyOrder {
            store.deleteProfile("pwa_incognito_old")
            store.getOrCreateProfile("pwa_cat_1")
        }
        verify(exactly = 1) { store.deleteProfile(any()) }
    }

    @Test
    fun `a running incognito profile is not removed by the next app`() {
        WebViewProfileManager.applyProfile(webView, "incognito_running")
        every { store.allProfileNames } returns listOf("pwa_incognito_running")

        WebViewProfileManager.applyProfile(webView, "iso-1")

        verify(exactly = 0) { store.deleteProfile("pwa_incognito_running") }
    }

    @Test
    fun `before the process ends the cookies of shared and private profiles are saved`() {
        val profiles = listOf("pwa_cat_1", "pwa_iso-1").associateWith { mockk<Profile>(relaxed = true) }
        profiles.forEach { (name, profile) -> every { store.getProfile(name) } returns profile }

        WebViewProfileManager.flushCookies()

        profiles.values.forEach { verify(exactly = 1) { it.cookieManager.flush() } }
    }
}
