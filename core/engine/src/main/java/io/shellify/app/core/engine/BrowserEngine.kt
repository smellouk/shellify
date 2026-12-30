package io.shellify.app.core.engine

import android.content.Context
import android.view.View
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.UserAgentMode
import io.shellify.app.domain.model.WebApp

interface BrowserEngine {
    val engineType: EngineType
    fun createView(context: Context, app: WebApp, callback: BrowserEngineCallback): View

    /**
     * Sets the user agent for this app's page and popups, from the next load on.
     * Returns true if it differs from the current one, so a page already open needs a reload.
     */
    fun setUserAgent(mode: UserAgentMode): Boolean = false

    /**
     * Takes over the ad-block switches of [app], for requests from now on. To be called whenever the app
     * comes to the front and whenever the user changes a switch.
     */
    fun applyAdBlock(app: WebApp) {}

    /** Takes over whether [app] may use plain HTTP, for requests from now on. */
    fun applyAllowHttp(app: WebApp) {}

    fun loadUrl(url: String)
    fun evaluateJavascript(script: String, resultCallback: ((String?) -> Unit)? = null)
    fun canGoBack(): Boolean
    fun goBack()
    fun reload()
    fun stopLoading()
    fun getCurrentUrl(): String?
    fun getView(): View?

    /**
     * Whether a downward drag belongs to the page: something under the finger can still scroll up,
     * or the page handles the touch itself. The host must not start pull-to-refresh while true.
     */
    fun canScrollUp(): Boolean = getView()?.canScrollVertically(-1) ?: false

    /**
     * Searches the page for [query] and highlights the matches. Upper and lower case are the same.
     * [onResult] is called for this search and again after each [findNext], until [clearFind].
     */
    fun findInPage(query: String, onResult: (FindInPageResult) -> Unit) {}

    /** Goes to the next or the previous match of the last [findInPage], and from one end of the page to the other. */
    fun findNext(isForward: Boolean) {}

    /** Ends the search and removes the highlights. */
    fun clearFind() {}

    /** The host became visible. Called every time, also after another app was in front. */
    fun onHostStarted() {}

    fun destroy()
    fun clearCache(includeDiskFiles: Boolean = true)

    /**
     * Closes the most recently opened popup window (window.open() / OAuth), tearing down its
     * session and firing [BrowserEngineCallback.onClosePopup] so the host detaches the overlay.
     * Returns true if a popup was closed, false if none were open. Default: no popup support.
     */
    fun closeTopPopup(): Boolean = false

    companion object {
        /** Reported when a page was not opened because it uses plain HTTP and the app does not allow that. */
        const val ERROR_HTTP_BLOCKED = -10_002
    }
}
