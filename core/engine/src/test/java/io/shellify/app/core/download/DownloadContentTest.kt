package io.shellify.app.core.download

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class DownloadContentTest {

    private val servers = mutableListOf<Closeable>()
    private val cookies = FakeCookies()

    @After
    fun tearDown() = servers.forEach { it.close() }

    // ── HTTP ────────────────────────────────────────────────────────────────────

    @Test
    fun `http sends the profile's cookies, user agent and referer`() {
        val site = TestSite { "HTTP/1.1 200 OK\r\nContent-Length: 4\r\n\r\nfile" }
        cookies.jar[site.url] = "session=abc"

        assertEquals("file", http(site.url + "/f.bin", page = site.url + "/page?q=1").read())

        val request = site.requests.single()
        assertEquals("session=abc", request["cookie"])
        assertEquals("Agent/1.0", request["user-agent"])
        assertEquals(site.url + "/page?q=1", request["referer"])
    }

    @Test
    fun `redirect to another site does not carry the first site's cookies`() {
        val target = TestSite { "HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok" }
        val first = TestSite {
            "HTTP/1.1 302 Found\r\nSet-Cookie: token=1\r\nLocation: ${target.url}/real\r\nContent-Length: 0\r\n\r\n"
        }
        cookies.jar[first.url] = "session=secret"

        assertEquals("ok", http(first.url + "/f", page = first.url + "/private/page").read())

        assertNull(target.requests.single()["cookie"])
        assertEquals("${first.url}/", target.requests.single()["referer"])
        assertEquals(listOf(first.url + "/f" to "token=1"), cookies.stored)
    }

    @Test
    fun `endless redirects fail`() {
        val site = TestSite { "HTTP/1.1 302 Found\r\nLocation: /again\r\nContent-Length: 0\r\n\r\n" }
        assertFails(http(site.url + "/f"))
        assertEquals(11, site.requests.size)
    }

    @Test
    fun `redirect to a local file is refused`() {
        val site = TestSite { "HTTP/1.1 302 Found\r\nLocation: file:///etc/hosts\r\nContent-Length: 0\r\n\r\n" }
        assertFails(http(site.url + "/f"))
    }

    @Test
    fun `a blocked address is not requested, not even after a redirect`() {
        val blocked = TestSite { "HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok" }
        val first = TestSite { "HTTP/1.1 302 Found\r\nLocation: ${blocked.url}/f\r\nContent-Length: 0\r\n\r\n" }
        val isBlocked = { url: String -> url.startsWith(blocked.url) }

        assertFails(http(blocked.url + "/f", isBlocked = isBlocked))
        assertFails(http(first.url + "/f", isBlocked = isBlocked))

        assertEquals(1, first.requests.size)
        assertEquals(0, blocked.requests.size)
    }

    @Test
    fun `http error is a failure`() =
        assertFails(http(TestSite { "HTTP/1.1 403 Forbidden\r\nContent-Length: 2\r\n\r\nno" }.url))

    @Test
    fun `truncated body is a failure`() =
        assertFails(http(TestSite { "HTTP/1.1 200 OK\r\nContent-Length: 100\r\n\r\nshort" }.url))

    @Test
    fun `login page instead of the file is a failure`() {
        val site = TestSite { "HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: 5\r\n\r\nlogin" }
        assertFails(http(site.url, mimeType = "application/pdf"))
        assertEquals("login", http(site.url, mimeType = "text/html").read())
    }

    @Test
    fun `referer follows the browsers' default policy`() {
        val page = "https://example.com/inbox?id=1#part"
        assertEquals("https://example.com/inbox?id=1", refererFor(page, "https://example.com/file"))
        assertEquals("https://example.com/inbox?id=1", refererFor(page, "https://example.com:443/file"))
        assertEquals("https://example.com/", refererFor(page, "https://cdn.example.net/file"))
        assertNull(refererFor(page, "http://example.com/file"))
        assertNull(refererFor("about:blank", "https://example.com/file"))
        assertNull(refererFor(null, "https://example.com/file"))
        assertEquals("https://example.com/", refererFor("https://user:pw@example.com", "https://example.com/file"))
    }

    // ── data: and engine streams ────────────────────────────────────────────────

    @Test
    fun `data urls are decoded`() {
        assertEquals("a,b c", DataUrlContent("data:text/csv,a%2Cb%20c").read())
        assertEquals("hello", DataUrlContent("data:text/plain;charset=utf-8;base64,aGVsbG8=").read())
        assertEquals("hello", DataUrlContent("data:text/plain;base64,aGVsbG8%3D").read())
        assertFails(DataUrlContent("data:nothing"))
        assertFails(DataUrlContent("data:;base64,a"))
    }

    @Test
    fun `engine stream is copied completely`() {
        val bytes = ByteArray(200_000) { it.toByte() }
        val out = ByteArrayOutputStream()
        runBlocking { StreamContent(ByteArrayInputStream(bytes), 200, bytes.size.toLong()).writeTo(out) }
        assertArrayEquals(bytes, out.toByteArray())
        assertEquals("blob", StreamContent("blob".byteInputStream(), statusCode = 0).read())
    }

    @Test
    fun `engine stream without a body, with an error or cut short is a failure`() {
        assertFails(StreamContent(null, 200))
        assertFails(StreamContent("gone".byteInputStream(), 404))
        assertFails(StreamContent("short".byteInputStream(), 200, expectedLength = 10))
    }

    @Test
    fun `size is known only when the server names it`() {
        val known = http(TestSite { "HTTP/1.1 200 OK\r\nContent-Length: 4\r\n\r\nfile" }.url)
        assertNull(known.expectedSize)
        known.read()
        assertEquals(4L, known.expectedSize)

        val unknown = http(TestSite { "HTTP/1.1 200 OK\r\nConnection: close\r\n\r\nfile" }.url)
        unknown.read()
        assertNull(unknown.expectedSize)

        assertEquals(4L, StreamContent("file".byteInputStream(), 200, expectedLength = 4).expectedSize)
        assertNull(StreamContent("file".byteInputStream(), 200).expectedSize)
    }

    @Test
    fun `written bytes are counted`() {
        val target = ByteArrayOutputStream()
        val counts = mutableListOf<Long>()
        CountingOutputStream(target) { counts += it }.apply {
            write("abc".toByteArray())
            write('d'.code)
            write("xefx".toByteArray(), 1, 2)
        }
        assertEquals("abcdef", target.toString())
        assertEquals(listOf(3L, 4L, 6L), counts)
    }

    // ── Helpers ─────────────────────────────────────────────────────────────────

    private fun http(url: String, page: String? = null, mimeType: String? = null, isBlocked: (String) -> Boolean = { false }) =
        HttpContent(url, "Agent/1.0", page, mimeType, cookies, isBlocked)

    private fun DownloadContent.read(): String {
        val out = ByteArrayOutputStream()
        runBlocking { writeTo(out) }
        return out.toString()
    }

    private fun assertFails(content: DownloadContent) {
        assertThrows(IOException::class.java) { content.read() }
    }

    private class FakeCookies : DownloadCookies {
        val jar = mutableMapOf<String, String>()
        val stored = mutableListOf<Pair<String, String>>()
        override fun cookiesFor(url: String) = jar.entries.firstOrNull { url.startsWith(it.key) }?.value
        override fun store(url: String, setCookie: String) {
            stored += url to setCookie
        }
    }

    private inner class TestSite(private val respond: () -> String) : Closeable {
        private val socket = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        val url = "http://127.0.0.1:${socket.localPort}"
        val requests = CopyOnWriteArrayList<Map<String, String>>()

        init {
            servers += this
            thread(isDaemon = true) {
                while (true) {
                    val client = try { socket.accept() } catch (_: IOException) { break }
                    client.use {
                        val lines = it.getInputStream().bufferedReader().lineSequence().takeWhile(String::isNotEmpty).toList()
                        requests += lines.drop(1).associate { line ->
                            line.substringBefore(':').lowercase() to line.substringAfter(':').trim()
                        }
                        it.getOutputStream().write(respond().toByteArray())
                    }
                }
            }
        }

        override fun close() = socket.close()
    }
}
