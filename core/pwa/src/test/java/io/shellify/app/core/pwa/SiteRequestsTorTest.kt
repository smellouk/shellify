package io.shellify.app.core.pwa

import android.graphics.Bitmap
import io.mockk.every
import io.mockk.mockk
import io.shellify.app.core.pwa.FakeSite.Response
import io.shellify.app.core.theme.ThemeManager
import io.shellify.app.domain.model.UserAgentMode
import io.shellify.app.domain.model.WebApp
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.net.UnknownHostException
import java.util.concurrent.CopyOnWriteArrayList

/** The site and its icons really go through a SOCKS proxy here, so an address that leaks out is seen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SiteRequestsTorTest {

    private val pages = mutableMapOf<String, Response>()
    private val site = FakeSite { pages[it] }
    private val lookups = CopyOnWriteArrayList<String>()
    private val client = OkHttpClient.Builder().dns(object : Dns {
        override fun lookup(hostname: String) = if (hostname == "127.0.0.1") Dns.SYSTEM.lookup(hostname) else {
            lookups += hostname
            throw UnknownHostException(hostname)
        }
    }).build()
    private val themeManager = mockk<ThemeManager> { every { defaultUaMode } returns flowOf(UserAgentMode.CHROME_MOBILE) }
    private val analyzer = PwaAnalyzer(client)
    private val fetcher = FaviconFetcher(RuntimeEnvironment.getApplication(), themeManager, client)
    private val torApp = WebApp(name = "Tor", url = "http://site.test", isolationId = "iso", useTor = true)
    private val router = SiteRouter(object : TorAccess {
        override suspend fun awaitPort(lease: Any, keepIdentity: Boolean) = site.socksPort
        override fun release(lease: Any) = Unit
    })

    private suspend fun SiteRouter.icon(app: WebApp?, url: String): String? = route(app) { route ->
        fetcher.fetch(analyzer.analyze(url, route, allowHttp = true).bestIconUrl(url), url, "iso", route, allowHttp = true)
    }

    @After
    fun tearDown() = site.close()

    @Test
    fun `a Tor app's page, manifest and icon all go through Tor with unresolved names`() = runBlocking {
        pages["site.test/"] = html("//cdn.test/app.json")
        pages["cdn.test/app.json"] = manifest("http://icons.test/icon.png")
        pages["icons.test/icon.png"] = Response(PNG)

        assertNotNull(router.icon(torApp, "http://site.test"))

        assertEquals(listOf("site.test/", "cdn.test/app.json", "icons.test/icon.png"), site.proxied)
        assertNothingDirect()
    }

    @Test
    fun `redirects and icon addresses that point at the open server stay on Tor`() = runBlocking {
        pages["site.test/"] = Response(redirectTo = "http://${site.serverHost}/home")
        pages["${site.serverHost}/home"] = html("/app.json")
        pages["site.test/app.json"] = Response(redirectTo = "http://${site.serverHost}/moved.json")
        pages["${site.serverHost}/moved.json"] = manifest("http://${site.serverHost}/icon.png")
        pages["${site.serverHost}/icon.png"] = Response(redirectTo = "http://icons.test/real.png")
        pages["icons.test/real.png"] = Response(PNG)

        assertNotNull(router.icon(torApp, "http://site.test"))

        assertEquals("icons.test/real.png", site.proxied.last())
        assertEquals(6, site.proxied.size)
        assertNothingDirect()
    }

    @Test
    fun `a Tor app without an icon does not ask Google for one`() = runBlocking {
        assertNull(router.icon(torApp, "http://site.test"))

        assertTrue(site.proxied.isNotEmpty())
        assertTrue(site.proxied.all { it.startsWith("site.test/") })
        assertNothingDirect()
    }

    @Test
    fun `requests fail instead of going out directly when Tor dies in between`() = runBlocking {
        val url = "http://${site.serverHost}"
        val path = router.route(torApp) { route ->
            site.stopProxy()
            fetcher.fetch(analyzer.analyze(url, route, allowHttp = true).bestIconUrl(url), url, "iso", route, allowHttp = true)
        }

        assertNull(path)
        assertNothingDirect()
    }

    /** Shows that the tests above would notice a direct request, and that other apps are as before. */
    @Test
    fun `an app without Tor is requested directly and falls back to Google`() = runBlocking {
        pages["${site.serverHost}/"] = html("/app.json")

        assertNull(router.icon(torApp.copy(useTor = false), "http://${site.serverHost}"))

        assertTrue("${site.serverHost}/app.json" in site.direct)
        assertEquals(listOf("www.google.com"), lookups)
        assertTrue(site.proxied.isEmpty())
    }

    private fun assertNothingDirect() {
        assertEquals(emptyList<String>(), site.direct)
        assertEquals("host names must be left to Tor", emptyList<String>(), lookups)
    }

    private fun html(manifest: String) = Response("""<html><head><link rel="manifest" href="$manifest"></head></html>""".toByteArray())

    private fun manifest(icon: String) = Response("""{"icons":[{"src":"$icon","sizes":"192x192"}]}""".toByteArray())

    private companion object {
        val PNG: ByteArray = ByteArrayOutputStream().also {
            Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
    }
}
