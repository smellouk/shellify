package io.shellify.app.core.pwa

import android.graphics.Bitmap
import io.mockk.every
import io.mockk.mockk
import io.shellify.app.core.pwa.FakeSite.Response
import io.shellify.app.core.theme.ThemeManager
import io.shellify.app.domain.model.UserAgentMode
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.CopyOnWriteArrayList

/** Every name but Google's resolves to the fake site here, so an onion address would really be contacted. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OnionGuardTest {

    private val pages = mutableMapOf<String, Response>()
    private val site = FakeSite { pages[it] }
    private val port = site.serverHost.substringAfter(':')
    private val lookups = CopyOnWriteArrayList<String>()
    private val client = OkHttpClient.Builder().dns(object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            lookups += hostname
            if (hostname == GOOGLE) throw UnknownHostException(hostname)
            return listOf(InetAddress.getByName("127.0.0.1"))
        }
    }).build()
    private val themeManager = mockk<ThemeManager> { every { defaultUaMode } returns flowOf(UserAgentMode.CHROME_MOBILE) }

    private suspend fun icon(url: String, client: OkHttpClient = this.client, route: SiteRoute = SiteRoute.Direct): String? {
        val iconUrl = PwaAnalyzer(client).analyze(url, route, allowHttp = true).bestIconUrl(url)
        return FaviconFetcher(RuntimeEnvironment.getApplication(), themeManager, client).fetch(iconUrl, url, "iso", route, allowHttp = true)
    }

    @After
    fun tearDown() = site.close()

    @Test
    fun `a typed onion address is neither looked up nor requested, nor shown to Google`() = runBlocking {
        listOf("http://site.onion", "https://site.onion", "http://SITE.Onion", "http://site.onion.", "http://user@a_b.onion").forEach {
            assertNull(it, icon("$it:$port/start"))
        }

        assertEquals(emptyList<String>(), lookups)
        assertEquals(emptyList<String>(), site.direct)
    }

    @Test
    fun `a redirect to an onion address is not followed`() = runBlocking {
        listOf("", "/favicon.ico", "/apple-touch-icon.png", "/apple-touch-icon-precomposed.png").forEach { path ->
            pages["site.test:$port${path.ifEmpty { "/" }}"] = Response(redirectTo = "http://site.onion:$port$path")
        }

        assertNull(icon("http://site.test:$port"))

        assertEquals(4, site.direct.size)
        assertNoOnion()
    }

    @Test
    fun `a manifest icon on an onion address is skipped for the site's own icon`() = runBlocking {
        pages["site.test:$port/"] = Response("""<link rel="manifest" href="/app.json">""".toByteArray())
        pages["site.test:$port/app.json"] = Response("""{"icons":[{"src":"http://site.onion:$port/icon.png"}]}""".toByteArray())
        pages["site.test:$port/favicon.ico"] = Response(PNG)

        assertNotNull(icon("http://site.test:$port"))

        assertEquals(listOf("/", "/app.json", "/favicon.ico").map { "site.test:$port$it" }, site.direct)
        assertNoOnion()
    }

    @Test
    fun `a proxy of the network does not see onion addresses either`() = runBlocking {
        val throughProxy = client.newBuilder().proxySelector(object : ProxySelector() {
            override fun select(uri: URI) = listOf(site.proxy)
            override fun connectFailed(uri: URI, address: SocketAddress, failure: IOException) = Unit
        }).build()

        assertNull(icon("http://site.onion", throughProxy))
        assertNull(icon("http://a_b.onion", throughProxy))
        assertEquals(emptyList<String>(), site.proxied)

        assertNull(icon("http://site.test", throughProxy))
        assertTrue("site.test/" in site.proxied)
        assertEquals(emptyList<String>(), lookups)
    }

    @Test
    fun `an onion address still loads through Tor`() = runBlocking {
        pages["site.onion/favicon.ico"] = Response(PNG)

        assertNotNull(icon("http://site.onion", route = SiteRoute.Tor(site.proxy)))

        assertEquals(listOf("site.onion/", "site.onion/favicon.ico"), site.proxied)
        assertEquals(emptyList<String>(), lookups)
    }

    @Test
    fun `other hosts are requested as before and still fall back to Google`() = runBlocking {
        listOf("onion", "onion.test", "site.onion.test", "myonion").forEach { host ->
            assertNull(icon("http://$host:$port"))
            assertTrue(host, "$host:$port/" in site.direct)
        }

        assertEquals(4, lookups.count { it == GOOGLE })
    }

    private fun assertNoOnion() {
        assertFalse(lookups.toString(), lookups.any(::isOnionHost))
        assertFalse(site.direct.toString(), site.direct.any { "onion" in it })
    }

    private companion object {
        const val GOOGLE = "www.google.com"
        val PNG: ByteArray = ByteArrayOutputStream().also {
            Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
    }
}
