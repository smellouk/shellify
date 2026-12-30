package io.shellify.app.presentation.webview

import io.shellify.app.core.engine.BrowserEngine
import io.shellify.app.core.engine.GeckoViewEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mozilla.geckoview.WebRequestError

class WebLoadErrorTest {

    @Test
    fun `from maps ERR_INTERNET_DISCONNECTED to NoInternet`() {
        assertEquals(WebLoadError.NoInternet, WebLoadError.from(-2, "net::ERR_INTERNET_DISCONNECTED"))
    }

    @Test
    fun `from maps ERR_NETWORK_CHANGED to NoInternet`() {
        assertEquals(WebLoadError.NoInternet, WebLoadError.from(-21, "net::ERR_NETWORK_CHANGED"))
    }

    @Test
    fun `from maps ERR_NAME_NOT_RESOLVED to CannotReach`() {
        assertEquals(WebLoadError.CannotReach, WebLoadError.from(-2, "net::ERR_NAME_NOT_RESOLVED"))
    }

    @Test
    fun `from maps ERR_ADDRESS_UNREACHABLE to CannotReach`() {
        assertEquals(WebLoadError.CannotReach, WebLoadError.from(-15, "net::ERR_ADDRESS_UNREACHABLE"))
    }

    @Test
    fun `from maps ERR_CONNECTION_REFUSED to CannotReach`() {
        assertEquals(WebLoadError.CannotReach, WebLoadError.from(-102, "net::ERR_CONNECTION_REFUSED"))
    }

    @Test
    fun `from maps ERR_CONNECTION_RESET to CannotReach`() {
        assertEquals(WebLoadError.CannotReach, WebLoadError.from(-101, "net::ERR_CONNECTION_RESET"))
    }

    @Test
    fun `from maps ERR_TIMED_OUT to Timeout`() {
        assertEquals(WebLoadError.Timeout, WebLoadError.from(-7, "net::ERR_TIMED_OUT"))
    }

    @Test
    fun `from maps ERR_CONNECTION_TIMED_OUT to Timeout`() {
        assertEquals(WebLoadError.Timeout, WebLoadError.from(-118, "net::ERR_CONNECTION_TIMED_OUT"))
    }

    @Test
    fun `from maps ERR_SSL_PROTOCOL_ERROR to SslError`() {
        assertEquals(WebLoadError.SslError, WebLoadError.from(-107, "net::ERR_SSL_PROTOCOL_ERROR"))
    }

    @Test
    fun `from maps errorCode minus11 to SslError`() {
        assertEquals(WebLoadError.SslError, WebLoadError.from(-11, "SSL handshake failed"))
    }

    @Test
    fun `from maps unknown description to Generic`() {
        val error = WebLoadError.from(-1, "net::ERR_FAILED")
        assertTrue(error is WebLoadError.Generic)
        assertEquals("net::ERR_FAILED", (error as WebLoadError.Generic).description)
    }

    @Test
    fun `from matching is case-insensitive`() {
        assertEquals(WebLoadError.NoInternet, WebLoadError.from(-2, "Net::ERR_INTERNET_DISCONNECTED"))
    }

    @Test
    fun `a refused Tor route is recognised by its code`() {
        assertEquals(WebLoadError.TorUnavailable, WebLoadError.from(GeckoViewEngine.ERROR_TOR_ROUTING, "any"))
    }

    @Test
    fun `a taken route is recognised by its code`() {
        assertEquals(WebLoadError.RouteTaken, WebLoadError.from(GeckoViewEngine.ERROR_ROUTE_TAKEN, "any"))
    }

    @Test
    fun `a missing or refused proxy login is recognised by its code`() {
        assertEquals(WebLoadError.ProxyLogin, WebLoadError.from(GeckoViewEngine.ERROR_PROXY_LOGIN, "any"))
    }

    @Test
    fun `an unusable proxy is only reported for an app that has one`() {
        val codes = listOf(
            GeckoViewEngine.ERROR_PROXY_ROUTING,
            WebRequestError.ERROR_PROXY_CONNECTION_REFUSED,
            WebRequestError.ERROR_UNKNOWN_PROXY_HOST,
        )
        codes.forEach {
            assertEquals(WebLoadError.ProxyUnavailable, WebLoadError.from(it, "any", isProxied = true))
            assertEquals(WebLoadError.Generic("any"), WebLoadError.from(it, "any"))
        }
    }

    @Test
    fun `blocked plain HTTP is recognised by its code`() {
        assertEquals(WebLoadError.HttpBlocked, WebLoadError.from(BrowserEngine.ERROR_HTTP_BLOCKED, "any"))
    }
}
