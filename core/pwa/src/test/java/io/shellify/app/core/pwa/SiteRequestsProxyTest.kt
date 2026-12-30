package io.shellify.app.core.pwa

import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.ProxyLogin
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.model.WebApp
import kotlinx.coroutines.runBlocking
import okhttp3.Credentials
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.UnknownHostException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** Requests of an app with its own proxy really go through one here, so whatever goes around it is seen. */
class SiteRequestsProxyTest {

    private val site = FakeSite { FakeSite.Response("page".toByteArray()) }
    private val http = FakeHttpProxy(Credentials.basic("me", "secret"))
    private val lookups = CopyOnWriteArrayList<String>()
    private val client = OkHttpClient.Builder().dns(object : Dns {
        override fun lookup(hostname: String) = if (hostname == LOOPBACK) Dns.SYSTEM.lookup(hostname) else {
            lookups += hostname
            throw UnknownHostException(hostname)
        }
    }).build()

    @After
    fun tearDown() {
        site.close()
        http.close()
    }

    private fun load(url: String, proxy: CustomProxy): String? = runBlocking {
        SiteRouter().route(WebApp(name = "App", url = url, customProxy = proxy)) { route ->
            client.on(route, allowHttp = true).load(url) { response -> response.takeIf { it.isSuccessful }?.body?.string() }
        }
    }

    private fun socks(port: Int = site.socksPort) = CustomProxy(ProxyType.SOCKS5, LOOPBACK, port)

    private fun httpProxy(password: String? = "secret") =
        CustomProxy(ProxyType.HTTP, LOOPBACK, http.port, username = password?.let { "me" }, password = password)

    private fun assertNothingAroundTheProxy() {
        assertEquals(emptyList<String>(), site.direct)
        assertEquals("host names must be left to the proxy", emptyList<String>(), lookups)
    }

    @Test
    fun `a SOCKS5 proxy gets the request with the unresolved name`() {
        assertEquals("page", load("http://site.test/", socks()))

        assertEquals(listOf("site.test/"), site.proxied)
        assertNothingAroundTheProxy()
    }

    @Test
    fun `an HTTP proxy gets the request with the unresolved name, and its login when it asks`() {
        assertEquals("through the proxy", load("http://site.test/", httpProxy()))

        assertEquals(listOf("GET http://site.test/", "GET http://site.test/"), http.requests)
        assertNothingAroundTheProxy()
    }

    @Test
    fun `an https page is reached through a tunnel, logged in from the start`() {
        assertNull(load("https://site.test/", httpProxy()))

        assertTrue(http.requests.isNotEmpty())
        assertTrue(http.requests.all { it == "CONNECT site.test:443" })
        assertTrue(http.logins.all { it == Credentials.basic("me", "secret") })
        assertNothingAroundTheProxy()
    }

    @Test
    fun `a wrong or missing login fails without going around the proxy`() {
        assertNull(load("http://site.test/", httpProxy(password = "wrong")))
        assertEquals(2, http.requests.size)
        assertNull(load("http://site.test/", httpProxy(password = null)))
        assertEquals(3, http.requests.size)

        assertNothingAroundTheProxy()
    }

    @Test
    fun `without the proxy, or with a damaged one, the site is not contacted`() {
        site.stopProxy()
        assertNull(load("http://${site.serverHost}/", socks()))
        assertNull(load("http://${site.serverHost}/", CustomProxy(ProxyType.HTTP, "", 0)))

        assertNothingAroundTheProxy()
    }

    @Test
    fun `an https site cannot get the login by asking for one itself`() {
        val authenticator = ProxyLoginAuthenticator(ProxyLogin("me", "secret"))
        val page = Request.Builder().url("https://site.test/").build()

        assertNull(authenticator.authenticate(null, page.refused()))
        assertNotNull(authenticator.authenticate(null, page.newBuilder().method("CONNECT", null).build().refused()))
    }

    private fun Request.refused() =
        Response.Builder().request(this).protocol(Protocol.HTTP_1_1).code(407).message("Proxy Authentication Required").build()

    /** Answers plain requests itself once it gets [login], and refuses every tunnel after noting it. */
    private class FakeHttpProxy(private val login: String) : Closeable {
        private val socket = ServerSocket(0, 50, InetAddress.getByName(LOOPBACK))
        val port = socket.localPort
        val requests = CopyOnWriteArrayList<String>()
        val logins = CopyOnWriteArrayList<String?>()

        init {
            thread(isDaemon = true) {
                while (!socket.isClosed) {
                    val client = try { socket.accept() } catch (_: IOException) { break }
                    client.use {
                        val reader = it.getInputStream().bufferedReader()
                        val request = reader.readLine().orEmpty().substringBeforeLast(' ')
                        val headers = generateSequence { reader.readLine()?.takeIf(String::isNotEmpty) }.toList()
                        val given = headers.firstOrNull { line -> line.startsWith("Proxy-Authorization:") }?.substringAfter(": ")
                        requests += request
                        logins += given
                        it.getOutputStream().write(answerTo(request, given).toByteArray())
                    }
                }
            }
        }

        private fun answerTo(request: String, given: String?): String {
            val body = "through the proxy"
            val status = when {
                given != login -> "407 Proxy Authentication Required\r\nProxy-Authenticate: Basic realm=\"proxy\""
                request.startsWith("CONNECT") -> "503 Service Unavailable"
                else -> "200 OK"
            }
            return "HTTP/1.1 $status\r\nConnection: close\r\nContent-Length: ${body.length}\r\n\r\n$body"
        }

        override fun close() = socket.close()
    }

    private companion object {
        const val LOOPBACK = "127.0.0.1"
    }
}
