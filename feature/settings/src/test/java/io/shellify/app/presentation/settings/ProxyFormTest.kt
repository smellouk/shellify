package io.shellify.app.presentation.settings

import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.ProxyType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProxyFormTest {

    private val http = ProxyForm(ProxyType.HTTP, "proxy.test", "3128", "user", "p:w")

    @Test
    fun `an HTTP proxy keeps its login`() =
        assertEquals(CustomProxy(ProxyType.HTTP, "proxy.test", 3128, "user", "p:w"), http.toProxy())

    @Test
    fun `a SOCKS5 proxy drops a login typed for an HTTP proxy, whatever it is`() {
        val expected = CustomProxy(ProxyType.SOCKS5, "proxy.test", 3128)
        assertEquals(expected, http.copy(type = ProxyType.SOCKS5).toProxy())
        assertEquals(expected, http.copy(type = ProxyType.SOCKS5, username = "a:b").toProxy())
        assertFalse(http.copy(type = ProxyType.SOCKS5).hasLogin)
    }

    @Test
    fun `an empty login is none`() =
        assertEquals(CustomProxy(ProxyType.HTTP, "proxy.test", 3128), http.copy(username = "", password = "").toProxy())

    @Test
    fun `a login GeckoView could not send is refused`() {
        assertEquals(ProxyForm.UsernameError.COLON, http.copy(username = "a:b").usernameError)
        assertEquals(ProxyForm.UsernameError.MISSING, http.copy(username = "").usernameError)
        assertNull(http.copy(username = "a:b").toProxy())
        assertNull(http.copy(username = "").toProxy())
    }

    @Test
    fun `the port must be a port`() {
        listOf("", "0", "-1", "65536", "80a", "99999999999").forEach {
            assertFalse(it, http.copy(port = it).isPortValid)
            assertNull(it, http.copy(port = it).toProxy())
        }
        assertTrue(http.copy(port = " 65535 ").isPortValid)
    }

    @Test
    fun `the host must be only a host`() = listOf("", "http://proxy.test", "proxy.test:3128", "proxy.test/x", "a b").forEach {
        assertFalse(it, http.copy(host = it).isHostValid)
        assertNull(it, http.copy(host = it).toProxy())
    }

    @Test
    fun `the login is not part of its text`() {
        val text = http.copy(password = "secret").toString()
        assertFalse(text, "secret" in text || "user" in text)
    }
}
