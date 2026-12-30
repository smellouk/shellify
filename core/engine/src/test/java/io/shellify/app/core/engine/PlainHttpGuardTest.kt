package io.shellify.app.core.engine

import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlainHttpGuardTest {

    private val guard = PlainHttpGuard()
    private val callback = mockk<BrowserEngineCallback>(relaxed = true)

    @Test
    fun `an http page is stopped and reported until the app allows it`() {
        assertTrue(guard.stops(HTTP_PAGE, callback))
        assertEquals(HTTP_PAGE, guard.blockedUrl)
        verify(exactly = 1) { callback.onError(BrowserEngine.ERROR_HTTP_BLOCKED, match { HTTP_PAGE !in it }) }

        guard.isAllowed = true
        assertFalse(guard.stops(HTTP_PAGE, callback))
        verify(exactly = 1) { callback.onError(any(), any()) }
    }

    @Test
    fun `an https page passes`() {
        assertFalse(guard.stops(PAGE, callback))
        assertNull(guard.blockedUrl)
        verify(exactly = 0) { callback.onError(any(), any()) }
    }

    @Test
    fun `a blocked link leaves its page behind it, a blocked first page does not`() {
        assertFalse("nothing is blocked", guard.hasPageBehind(PAGE))
        guard.stops(HTTP_PAGE, callback)

        assertTrue(guard.hasPageBehind(PAGE))
        listOf(null, "", "about:blank", HTTP_PAGE, "http://other.example.com").forEach { assertFalse(it, guard.hasPageBehind(it)) }
    }

    @Test
    fun `the blocked page is forgotten when another one starts, but not for a blank one`() {
        guard.stops(HTTP_PAGE, callback)
        guard.onPageStarted("about:blank")
        assertEquals(HTTP_PAGE, guard.blockedUrl)

        guard.onPageStarted(PAGE)
        assertNull(guard.blockedUrl)
    }

    @Test
    fun `leaving the blocked page tells the host`() {
        guard.stops(HTTP_PAGE, callback)
        guard.leave(callback)

        assertNull(guard.blockedUrl)
        verify(exactly = 1) { callback.onBlockedPageLeft() }
    }

    private companion object {
        const val PAGE = "https://example.com/"
        const val HTTP_PAGE = "http://example.com/page"
    }
}
