package io.shellify.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomProxyTest {

    private val http = CustomProxy(ProxyType.HTTP, "proxy.example", 8080, "alice", "s3cret")

    @Test
    fun `host names and IP addresses are accepted in the form the engines expect`() {
        val accepted = mapOf(
            " Proxy.Example " to "proxy.example",
            "localhost" to "localhost",
            "my_proxy-1.lan" to "my_proxy-1.lan",
            "127.0.0.1" to "127.0.0.1",
            "255.255.255.255" to "255.255.255.255",
            "[FE80::1]" to "fe80::1",
            "::1" to "::1",
            "2001:db8:0:0:0:0:0:1" to "2001:db8:0:0:0:0:0:1",
            "b\u00fccher.example" to "xn--bcher-kva.example",
        )
        accepted.forEach { (raw, expected) -> assertEquals(raw, expected, CustomProxy.normalizeHost(raw)) }
    }

    @Test
    fun `anything that is more or less than a host is refused`() {
        listOf(
            "", " ", "http://proxy.example", "proxy.example/path", "proxy.example:8080", "alice@proxy.example", "a b", "a..b",
            ".example", "256.1.1.1", "1.2.3", "1.2.3.4.", ":::", "1::2::3", "2001:db8", "fe80::1%wlan0", "a".repeat(300), "a;b",
        ).forEach { assertNull(it, CustomProxy.normalizeHost(it)) }
    }

    @Test
    fun `only a complete address is valid`() {
        assertTrue(http.isValid)
        assertTrue(http.copy(port = 1).isValid)
        assertTrue(http.copy(port = 65_535).isValid)
        assertFalse(http.copy(port = 0).isValid)
        assertFalse(http.copy(port = 65_536).isValid)
        assertFalse(http.copy(host = "").isValid)
        assertFalse(http.copy(host = "http://proxy.example").isValid)
    }

    @Test
    fun `only an HTTP proxy has a login`() {
        assertEquals(ProxyLogin("alice", "s3cret"), http.login)
        assertEquals(ProxyLogin("alice", ""), http.copy(password = null).login)
        assertNull(http.copy(username = null).login)
        assertNull(http.copy(type = ProxyType.SOCKS5).login)
    }

    @Test
    fun `an IPv6 address is shown in brackets`() {
        assertEquals("[::1]:8080", http.copy(host = "::1").address)
        assertEquals("proxy.example:8080", http.address)
    }

    @Test
    fun `the login never appears in a text form`() {
        val app = WebApp(name = "Bank", url = "https://bank.example", customProxy = http)
        val texts = listOf(http, http.login, app, listOf(app), SessionPartition("id", isIncognito = false, useTor = false, http))
        texts.map { it.toString() }.forEach {
            assertFalse(it, "s3cret" in it)
            assertFalse(it, "alice" in it)
        }
    }
}
