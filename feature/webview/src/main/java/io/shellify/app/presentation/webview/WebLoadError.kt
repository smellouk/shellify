package io.shellify.app.presentation.webview

import io.shellify.app.core.engine.BrowserEngine
import io.shellify.app.core.engine.GeckoViewEngine
import org.mozilla.geckoview.WebRequestError

sealed class WebLoadError {
    object NoInternet : WebLoadError()
    object CannotReach : WebLoadError()
    object SslError : WebLoadError()
    object Timeout : WebLoadError()
    object TorUnavailable : WebLoadError()

    /** A plain app has no connection because it shares the Tor route of an app that was used earlier. */
    object SharedTorDown : WebLoadError()

    /** The page was not opened: it uses plain HTTP, and the app does not allow that. */
    object HttpBlocked : WebLoadError()

    /** The process belongs to the route of another app, so this one opens only after a restart. */
    object RouteTaken : WebLoadError()
    object ProxyUnavailable : WebLoadError()

    /** The proxy wants a login that the app does not have, or refused the one it has. */
    object ProxyLogin : WebLoadError()
    data class Generic(val description: String) : WebLoadError()

    companion object {
        private val PROXY_FAILURES = setOf(
            GeckoViewEngine.ERROR_PROXY_ROUTING,
            WebRequestError.ERROR_PROXY_CONNECTION_REFUSED,
            WebRequestError.ERROR_UNKNOWN_PROXY_HOST,
        )

        /** @param isProxied whether the app has a proxy of its own. Tor's proxy fails with the same codes. */
        fun from(errorCode: Int, description: String, isProxied: Boolean = false): WebLoadError {
            val d = description.lowercase()
            return when {
                errorCode == BrowserEngine.ERROR_HTTP_BLOCKED -> HttpBlocked
                errorCode == GeckoViewEngine.ERROR_ROUTE_TAKEN -> RouteTaken
                errorCode == GeckoViewEngine.ERROR_TOR_ROUTING -> TorUnavailable
                errorCode == GeckoViewEngine.ERROR_PROXY_LOGIN -> ProxyLogin
                isProxied && errorCode in PROXY_FAILURES -> ProxyUnavailable
                "err_internet_disconnected" in d || "err_network_changed" in d ||
                    "err_network_io_suspended" in d -> NoInternet
                "err_name_not_resolved" in d || "err_address_unreachable" in d ||
                    "err_connection_refused" in d || "err_connection_reset" in d -> CannotReach
                "err_timed_out" in d || "err_connection_timed_out" in d -> Timeout
                "err_ssl" in d || errorCode == -11 -> SslError
                else -> Generic(description)
            }
        }
    }
}
