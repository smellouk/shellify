package io.shellify.app.domain.usecase

import io.shellify.app.domain.model.WebLinkResult
import org.junit.Assert.assertEquals
import org.junit.Test

class ParseWebLinkUseCaseTest {

    private val parse = ParseWebLinkUseCase()

    private fun assertValid(expected: String, input: String) =
        assertEquals(input, WebLinkResult.Valid(expected), parse(input))

    @Test
    fun `http and https links are kept as typed`() {
        listOf(
            "https://example.com",
            "http://example.com/a?b=c#d",
            "https://example.com:8443/path",
            "https://user@example.com/",
            "https://example.com/#/spa/route",
            "http://intranet/wiki",
            "http://[::1]:3000/",
            "https://bücher.example/",
        ).forEach { assertValid(it, it) }
    }

    @Test
    fun `scheme is lower-cased and the rest is untouched`() {
        assertValid("https://Example.com/Path", "HTTPS://Example.com/Path")
    }

    @Test
    fun `https is added when no scheme is given`() {
        assertValid("https://example.com", "example.com")
        assertValid("https://example.com/a:b", "example.com/a:b")
        assertValid("https://example.com:8080/x", "example.com:8080/x")
        assertValid("https://localhost:3000", "localhost:3000")
        assertValid("https://192.168.1.5:3000", "192.168.1.5:3000")
        assertValid("https://example.com?next=http://other.com", "example.com?next=http://other.com")
    }

    @Test
    fun `bare onion host gets http like in the add form`() {
        assertValid("http://abc.onion/x", "abc.onion/x")
    }

    @Test
    fun `surrounding whitespace and invisible marks are removed`() {
        assertValid("https://example.com", "  https://example.com\n")
        assertValid("https://example.com", "\u200F\uFEFFexample.com\u200B")
    }

    @Test
    fun `every other scheme is rejected`() {
        listOf(
            "javascript:alert(1)",
            "JaVaScRiPt:alert(1)",
            " javascript:alert(1)",
            "\u200Bjavascript:alert(1)",
            "javascript://example.com/%0aalert(1)",
            "file:///data/data/io.shellify.app/files/x",
            "intent://example.com#Intent;scheme=https;end",
            "data:text/html,<script>alert(1)</script>",
            "blob:https://example.com/1",
            "about:blank",
            "content://media/1",
            "view-source:https://example.com",
            "shellify://add",
            "ftp://example.com",
            "tel:123",
            "resource://android/assets/x",
        ).forEach { assertEquals(it, WebLinkResult.UnsupportedScheme, parse(it)) }
    }

    @Test
    fun `a scheme split by an invisible character is not loaded`() {
        assertEquals(WebLinkResult.Invalid, parse("java\u200Bscript:alert(1)"))
        assertEquals(WebLinkResult.Invalid, parse("java\nscript:alert(1)"))
        assertEquals(WebLinkResult.Invalid, parse("https://exa\u202Emple.com"))
    }

    @Test
    fun `text that is not an address is invalid`() {
        listOf(
            "",
            "   ",
            "hello",
            "hello world",
            "https://",
            "https:///path",
            "https:example.com",
            "//example.com",
            "https://exa mple.com",
            "https://example.com:99999",
            "https://example.com:abc",
            "https://ex%61mple.com",
            "https://[zz]/",
            "https://...",
        ).forEach { assertEquals(it, WebLinkResult.Invalid, parse(it)) }
    }
}
