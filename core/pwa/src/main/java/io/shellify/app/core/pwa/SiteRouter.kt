package io.shellify.app.core.pwa

import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.WebApp
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy

/** How requests about a site leave the device. */
sealed interface SiteRoute {
    data object Direct : SiteRoute

    /** Through [proxy], which also resolves the host names. */
    data class Tor(val proxy: Proxy) : SiteRoute

    /** Through the proxy of the app, which also resolves the host names. */
    data class Custom(val proxy: CustomProxy) : SiteRoute
}

/** Lends the SOCKS port of a connected Tor daemon. */
interface TorAccess {
    /** Waits a limited time for Tor. Returns null if it is not connected by then. [lease] stays open either way. */
    suspend fun awaitPort(lease: Any, keepIdentity: Boolean): Int?

    fun release(lease: Any)
}

/** Nothing was requested, because the app uses Tor and Tor is not connected. */
class TorUnavailableException : IOException("Tor is not connected")

/**
 * Chooses the route for what Shellify itself requests about an app's site. A site whose app uses Tor
 * or a proxy is never contacted directly: that would show the user's address to exactly the site it is hidden from.
 *
 * @param tor without it, nothing is requested for apps that use Tor.
 */
class SiteRouter(private val tor: TorAccess? = null) {

    /**
     * Runs [requests] with the route for [app], or null for an app that is not saved yet.
     *
     * @throws TorUnavailableException without having called [requests], if [app] uses Tor and it is not connected.
     */
    suspend fun <T> route(app: WebApp?, requests: suspend (SiteRoute) -> T): T {
        val proxy = app?.customProxy
        if (app?.useTor != true) return requests(if (proxy == null) SiteRoute.Direct else SiteRoute.Custom(proxy))
        val access = tor ?: throw TorUnavailableException()
        val lease = Any()
        try {
            val port = access.awaitPort(lease, app.preserveTorIdentity) ?: throw TorUnavailableException()
            return requests(SiteRoute.Tor(Proxy(Proxy.Type.SOCKS, InetSocketAddress(LOOPBACK, port))))
        } finally {
            access.release(lease)
        }
    }

    private companion object {
        const val LOOPBACK = "127.0.0.1"
    }
}
