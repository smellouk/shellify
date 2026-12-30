package io.shellify.app.domain.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlainHttpTest {

    @Test
    fun `plain http is blocked unless the app allows it`() {
        listOf("http://example.com", "HTTP://Example.com/a?b#c", " http://192.168.1.5:8080/", "http://user@example.com").forEach {
            assertTrue(it, isPlainHttpBlocked(it, allowHttp = false))
            assertFalse(it, isPlainHttpBlocked(it, allowHttp = true))
        }
    }

    @Test
    fun `other schemes are not affected`() {
        listOf("https://example.com", "about:blank", "data:text/html,x", "blob:http://example.com/1", "tel:123", "").forEach {
            assertFalse(it, isPlainHttpBlocked(it, allowHttp = false))
        }
    }

    @Test
    fun `this device and the emulator host are always allowed`() {
        listOf("http://localhost:8080/app", "http://LOCALHOST", "http://app.localhost", "http://127.0.0.1/", "http://10.0.2.2:3000").forEach {
            assertFalse(it, isPlainHttpBlocked(it, allowHttp = false))
        }
    }

    @Test
    fun `onion services are always allowed`() {
        listOf("http://site.onion", "http://Site.Onion:80/a", "http://site.onion./", "http://user@a_b.onion/").forEach {
            assertFalse(it, isPlainHttpBlocked(it, allowHttp = false))
        }
    }

    @Test
    fun `an address that only looks local or like an onion service is blocked`() {
        listOf(
            "http://localhost.example.com",
            "http://notlocalhost",
            "http://site.onion.example.com",
            "http://example.com/site.onion",
            "http://localhost@example.com",
            "http://localhost:80@example.com",
            "http://example.com?@localhost",
            "http://example.com#@site.onion",
            "http://localhost\\@example.com",
            "http://example.com\\@localhost",
            "http://example.com%2f.onion",
            "http:example.com",
            "http://",
            "http:///localhost",
        ).forEach { assertTrue(it, isPlainHttpBlocked(it, allowHttp = false)) }
    }
}
