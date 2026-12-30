package io.shellify.app.core.pwa

import io.shellify.app.core.pwa.FakeSite.Response
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.InetAddress

/** Requests for titles and icons keep to the HTTP switch of their app, also after a redirect. */
class PlainHttpRequestsTest {

    private val pages = mutableMapOf<String, Response>()
    private val site = FakeSite { pages[it] }
    private val port = site.serverHost.substringAfter(':')
    private val client = OkHttpClient.Builder().dns(object : Dns {
        override fun lookup(hostname: String) = listOf(InetAddress.getByName("127.0.0.1"))
    }).build()

    private fun load(url: String, allowHttp: Boolean, route: SiteRoute = SiteRoute.Direct): String? = runBlocking {
        client.on(route, allowHttp).load(url) { response -> response.body?.string()?.takeIf { response.isSuccessful } }
    }

    @After
    fun tearDown() = site.close()

    @Test
    fun `http is requested only when the app allows it`() {
        pages["site.test:$port/"] = page("title")

        assertNull(load("http://site.test:$port", allowHttp = false))
        assertEquals(emptyList<String>(), site.direct)

        assertEquals("title", load("http://site.test:$port", allowHttp = true))
    }

    @Test
    fun `a redirect to http is not followed`() {
        pages["localhost:$port/"] = Response(redirectTo = "http://site.test:$port/icon")
        pages["site.test:$port/icon"] = page("icon")

        assertNull(load("http://localhost:$port", allowHttp = false))
        assertEquals(listOf("localhost:$port/"), site.direct)

        assertEquals("icon", load("http://localhost:$port", allowHttp = true))
    }

    @Test
    fun `through Tor only onion sites may use http`() {
        pages["site.onion/"] = page("onion")
        pages["site.test/"] = page("title")
        val tor = SiteRoute.Tor(site.proxy)

        assertEquals("onion", load("http://site.onion", allowHttp = false, route = tor))
        assertNull(load("http://site.test", allowHttp = false, route = tor))
        assertEquals(listOf("site.onion/"), site.proxied)

        assertEquals("title", load("http://site.test", allowHttp = true, route = tor))
    }

    private fun page(text: String) = Response(text.toByteArray())
}
