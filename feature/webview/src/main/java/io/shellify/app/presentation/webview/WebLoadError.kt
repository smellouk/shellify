package io.shellify.app.presentation.webview

import io.shellify.app.core.engine.BrowserEngine
import io.shellify.app.core.engine.GeckoViewEngine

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
    data class Generic(val description: String) : WebLoadError()

    companion object {
        fun from(errorCode: Int, description: String): WebLoadError {
            val d = description.lowercase()
            return when {
                errorCode == BrowserEngine.ERROR_HTTP_BLOCKED -> HttpBlocked
                errorCode == GeckoViewEngine.ERROR_TOR_ROUTING -> TorUnavailable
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
