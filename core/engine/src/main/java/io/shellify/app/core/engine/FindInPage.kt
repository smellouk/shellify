package io.shellify.app.core.engine

import android.util.Log
import android.webkit.WebView
import org.mozilla.geckoview.GeckoSession

/**
 * Where a search in the page stands. [current] is the selected match, counted from 1, or 0 without one.
 * With [hasMore] the engine stopped counting at [total].
 */
data class FindInPageResult(val current: Int, val total: Int, val hasMore: Boolean = false)

/** [BrowserEngine.findInPage] and its companions for the System WebView. */
internal class WebViewPageFinder(private val webView: () -> WebView?) {

    fun find(query: String, onResult: (FindInPageResult) -> Unit) {
        val view = webView() ?: return
        // Until the count is done, WebView reports numbers that still grow.
        view.setFindListener { ordinal, count, isDone ->
            if (isDone) onResult(FindInPageResult(current = if (count == 0) 0 else ordinal + 1, total = count))
        }
        view.findAllAsync(query)
    }

    fun findNext(isForward: Boolean) {
        webView()?.findNext(isForward)
    }

    fun clear() {
        val view = webView() ?: return
        view.setFindListener(null)
        view.clearMatches()
    }
}

/** The same for GeckoView. It asks for the session each time, because a crash replaces it. */
internal class GeckoPageFinder(private val session: () -> GeckoSession?) {

    private var onResult: ((FindInPageResult) -> Unit)? = null

    fun find(query: String, onResult: (FindInPageResult) -> Unit) {
        this.onResult = onResult
        search(query, GeckoSession.FINDER_FIND_FORWARD)
    }

    // Without a text, Gecko goes on with the last one.
    fun findNext(isForward: Boolean) =
        search(null, if (isForward) GeckoSession.FINDER_FIND_FORWARD else GeckoSession.FINDER_FIND_BACKWARDS)

    fun clear() {
        onResult = null
        session()?.finder?.clear()
    }

    private fun search(query: String?, direction: Int) {
        val finder = session()?.finder ?: return
        finder.find(query, direction).accept(
            { result ->
                val report = onResult
                if (result != null && report != null) {
                    // A page has nothing to highlight with before its first search, and forgets a flag set earlier.
                    if (query != null) finder.displayFlags = GeckoSession.FINDER_DISPLAY_HIGHLIGHT_ALL
                    report(result.toFindInPageResult())
                }
            },
            // The message could contain the searched text.
            { error -> Log.w(TAG, "Find in page failed: ${error?.javaClass?.simpleName}") },
        )
    }

    private fun GeckoSession.FinderResult.toFindInPageResult(): FindInPageResult = when {
        !found -> FindInPageResult(current = 0, total = 0)
        total < 0 -> FindInPageResult(current, GECKO_MATCH_LIMIT, hasMore = true)
        else -> FindInPageResult(current, total)
    }

    private companion object {
        const val TAG = "GeckoPageFinder"

        // Gecko gives no total for a text that occurs more often (preference accessibility.typeaheadfind.matchesCountLimit).
        const val GECKO_MATCH_LIMIT = 1000
    }
}
