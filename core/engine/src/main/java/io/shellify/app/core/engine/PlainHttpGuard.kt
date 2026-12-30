package io.shellify.app.core.engine

import io.shellify.app.domain.model.isPlainHttpBlocked

/** Keeps the pages, popups and downloads of one engine from using plain HTTP, unless its app allows it. */
internal class PlainHttpGuard {

    // Read on the engine's own threads, while the user changes the switch.
    @Volatile
    var isAllowed = false

    /** The page the user asked for last, if it was not opened. The page before it is still loaded. */
    var blockedUrl: String? = null
        private set

    fun isBlocked(url: String): Boolean = isPlainHttpBlocked(url, isAllowed)

    /** Returns true if the page at [url] must not open. The user is then told through [callback]. */
    fun stops(url: String, callback: BrowserEngineCallback?): Boolean {
        if (!isBlocked(url)) return false
        blockedUrl = url
        // Without the address: descriptions can end up in a log.
        callback?.onError(BrowserEngine.ERROR_HTTP_BLOCKED, "Plain HTTP is not allowed for this app")
        return true
    }

    /** Whether going back means returning to [currentUrl], which the blocked page never replaced. */
    fun hasPageBehind(currentUrl: String?): Boolean {
        val blocked = blockedUrl ?: return false
        return !currentUrl.isNullOrBlank() && currentUrl != "about:blank" && currentUrl != blocked && !isBlocked(currentUrl)
    }

    /** Another page starts, or the user went back. A blank page says nothing: engines show one in between. */
    fun onPageStarted(url: String?) {
        if (url?.startsWith("about:") != true) blockedUrl = null
    }

    fun leave(callback: BrowserEngineCallback?) {
        blockedUrl = null
        callback?.onBlockedPageLeft()
    }
}
