package io.shellify.app.core.engine

import android.webkit.WebView
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.SessionFinder

class FindInPageTest {

    private val results = mutableListOf<FindInPageResult>()

    // ── System WebView ────────────────────────────────────────────────────────

    private val webView = mockk<WebView>(relaxed = true)
    private val webViewFinder = WebViewPageFinder { webView }

    private fun startWebViewSearch(): WebView.FindListener {
        val listener = slot<WebView.FindListener>()
        every { webView.setFindListener(capture(listener)) } returns Unit
        webViewFinder.find("shell", results::add)
        return listener.captured
    }

    @Test
    fun webView_reportsMatchesCountedFromOne_onceTheCountIsDone() {
        val listener = startWebViewSearch()
        listener.onFindResultReceived(0, 1, false)
        listener.onFindResultReceived(0, 7, true)
        listener.onFindResultReceived(6, 7, true)
        assertEquals(listOf(FindInPageResult(1, 7), FindInPageResult(7, 7)), results)
        verify { webView.findAllAsync("shell") }
    }

    @Test
    fun webView_withoutMatches_hasNoCurrentOne() {
        startWebViewSearch().onFindResultReceived(0, 0, true)
        assertEquals(listOf(FindInPageResult(0, 0)), results)
    }

    @Test
    fun webView_movesInBothDirections_andClears() {
        webViewFinder.findNext(isForward = true)
        webViewFinder.findNext(isForward = false)
        webViewFinder.clear()
        verifyOrder {
            webView.findNext(true)
            webView.findNext(false)
            webView.setFindListener(null)
            webView.clearMatches()
        }
    }

    // ── GeckoView ─────────────────────────────────────────────────────────────

    private val finder = mockk<SessionFinder>(relaxed = true)
    private val session = mockk<GeckoSession> { every { finder } returns this@FindInPageTest.finder }
    private val geckoFinder = GeckoPageFinder { session }

    /** Makes every search wait for an answer, and returns the answers to give, in the order of the searches. */
    private fun captureGeckoSearches(): List<GeckoResult.Consumer<GeckoSession.FinderResult>> {
        val answers = mutableListOf<GeckoResult.Consumer<GeckoSession.FinderResult>>()
        val pending = mockk<GeckoResult<GeckoSession.FinderResult>>()
        every { pending.accept(capture(answers), any()) } returns mockk()
        every { finder.find(any(), any()) } returns pending
        return answers
    }

    @Test
    fun gecko_reportsTheMatch_andHighlightsAllOfThem() {
        val answers = captureGeckoSearches()
        geckoFinder.find("shell", results::add)
        verify(exactly = 0) { finder.displayFlags = any() }

        answers.single().accept(finderResult(found = true, current = 2, total = 9))
        assertEquals(listOf(FindInPageResult(2, 9)), results)
        verify { finder.find("shell", GeckoSession.FINDER_FIND_FORWARD) }
        verify(exactly = 1) { finder.displayFlags = GeckoSession.FINDER_DISPLAY_HIGHLIGHT_ALL }
    }

    @Test
    fun gecko_withoutMatches_reportsNone() {
        val answers = captureGeckoSearches()
        geckoFinder.find("shell", results::add)
        answers.single().accept(finderResult(found = false, current = 0, total = 0))
        assertEquals(listOf(FindInPageResult(0, 0)), results)
    }

    @Test
    fun gecko_saysThereAreMore_whenItStoppedCounting() {
        val answers = captureGeckoSearches()
        geckoFinder.find("e", results::add)
        answers.single().accept(finderResult(found = true, current = 1, total = -1))
        assertEquals(listOf(FindInPageResult(1, 1000, hasMore = true)), results)
    }

    @Test
    fun gecko_movesInBothDirections_withTheLastText() {
        val answers = captureGeckoSearches()
        geckoFinder.find("shell", results::add)
        geckoFinder.findNext(isForward = true)
        geckoFinder.findNext(isForward = false)
        verifyOrder {
            finder.find("shell", GeckoSession.FINDER_FIND_FORWARD)
            finder.find(null, GeckoSession.FINDER_FIND_FORWARD)
            finder.find(null, GeckoSession.FINDER_FIND_BACKWARDS)
        }
        answers.last().accept(finderResult(found = true, current = 3, total = 3))
        assertEquals(listOf(FindInPageResult(3, 3)), results)
    }

    @Test
    fun gecko_reportsNothingAfterClear() {
        val answers = captureGeckoSearches()
        geckoFinder.find("shell", results::add)
        geckoFinder.clear()
        answers.single().accept(finderResult(found = true, current = 1, total = 1))
        assertTrue(results.isEmpty())
        verify { finder.clear() }
        verify(exactly = 0) { finder.displayFlags = any() }
    }

    @Test
    fun withoutAPage_nothingHappens() {
        val noWebView = WebViewPageFinder { null }
        val noSession = GeckoPageFinder { null }
        noWebView.find("shell", results::add)
        noWebView.findNext(isForward = true)
        noWebView.clear()
        noSession.find("shell", results::add)
        noSession.findNext(isForward = true)
        noSession.clear()
        assertTrue(results.isEmpty())
    }

    /** Only GeckoView can fill in a result, so its final fields are set by reflection. */
    private fun finderResult(found: Boolean, current: Int, total: Int): GeckoSession.FinderResult {
        val result = object : GeckoSession.FinderResult() {}
        mapOf("found" to found, "current" to current, "total" to total).forEach { (name, value) ->
            GeckoSession.FinderResult::class.java.getField(name).apply { isAccessible = true }.set(result, value)
        }
        return result
    }
}
