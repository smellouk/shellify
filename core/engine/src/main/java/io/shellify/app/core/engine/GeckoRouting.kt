package io.shellify.app.core.engine

import android.util.Log
import androidx.annotation.MainThread
import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.model.WebApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** The way to the internet that an app asks for. */
sealed interface GeckoRoute {
    data object Direct : GeckoRoute
    data object Tor : GeckoRoute

    /** Two apps share it only if the login is the same too, because Gecko remembers one login per proxy. */
    data class Proxy(val proxy: CustomProxy) : GeckoRoute
}

val WebApp.geckoRoute: GeckoRoute
    get() = when {
        useTor -> GeckoRoute.Tor
        else -> customProxy?.let(GeckoRoute::Proxy) ?: GeckoRoute.Direct
    }

enum class RouteEntry {
    /** Gecko confirmed every setting: the app may open and load. */
    READY,

    /** This process belongs to another route, which only a new process can change. */
    TAKEN,

    /** Gecko did not accept the settings, or they are unusable. */
    REFUSED,
}

/**
 * Decides how the process-wide Gecko network stack reaches the internet.
 *
 * GeckoView allows one runtime per process and has no proxy setting per session, so all Gecko apps
 * share one route. The first app decides it until the process ends:
 *
 * | Taken by | Direct app | Tor app | App with a proxy |
 * |---|---|---|---|
 * | direct | opens | moves everything to Tor | refused |
 * | Tor | opens, on Tor | opens | refused |
 * | a proxy | refused | refused | opens with the same proxy and login only |
 *
 * There is deliberately no way back: a closed app can leave a service worker or an unfinished request
 * behind, which would then go out on the route of the next one.
 *
 * On Tor, Gecko is pointed at our daemon only while one is connected ([connectTo]). Otherwise another
 * app that opened the same port in the meantime would receive everything.
 */
class GeckoRouting internal constructor(
    private val prefs: GeckoPrefStore,
    private val scope: CoroutineScope,
) {
    constructor() : this(GeckoRuntimePrefStore, CoroutineScope(Dispatchers.Main + SupervisorJob()))

    private val switching = Mutex()

    /** Whatever must be out of the way before Gecko leaves the direct route. */
    internal interface Guard {
        /** Returns false if it could not get out of the way; the app that asked for the route is then refused. */
        suspend fun onLeavingDirect(): Boolean

        /** Gecko is on the direct route after all. */
        fun onStayingDirect()
    }

    internal var guard: Guard? = null

    // Written under the lock only.
    private var torPort = NO_PORT

    // Main thread only. A proxy is named before its first setting is written, so no plain app slips in meanwhile.
    private var taken: GeckoRoute? = null

    // Main thread only. Set while the process is only kept off the direct route for an app that has not come in
    // yet; nothing is taken then, and any app may still decide.
    private var reserved: GeckoRoute? = null

    private val _isTor = MutableStateFlow(false)

    /** Whether all Gecko traffic of this process goes through Tor. Never returns to false. */
    val isTor: StateFlow<Boolean> = _isTor.asStateFlow()

    /** The proxy of the app that this process belongs to, which may be told the login that is stored with it. */
    @get:MainThread
    val appProxy: CustomProxy? get() = (taken as? GeckoRoute.Proxy)?.proxy

    /** States the direct route explicitly for a new runtime. */
    internal fun onRuntimeCreated() {
        scope.launch {
            switching.withLock { if (!isTor.value && taken !is GeckoRoute.Proxy && reserved == null) switchTo(ProxyConfig.None) }
        }
    }

    /**
     * Names the [port] on which our daemon was found to listen. Returns false if Gecko, being on Tor
     * already, did not accept it.
     */
    suspend fun connectTo(port: Int): Boolean = scope.async {
        switching.withLock {
            torPort = port
            !isTor.value || apply(listOf(SOCKS_PORT to port))
        }
    }.await()

    /** Leaves Gecko on Tor, but without a connection, because our daemon no longer holds its port. */
    internal suspend fun disconnect(): Boolean = connectTo(NO_PORT)

    /**
     * Lets an app without a route of its own in. On false it must not even open a session: this process
     * belongs to the proxy of another app, or leaves a route that is only [reserve]d, which [enter] waits for.
     */
    @MainThread
    fun enterDirect(): Boolean {
        if (reserved != null) return false
        if (taken == null) taken = GeckoRoute.Direct
        return taken !is GeckoRoute.Proxy
    }

    /** Whether an app on [route] would be refused, because this process belongs to another one. */
    @MainThread
    fun isTaken(route: GeckoRoute): Boolean = when (val current = taken) {
        null -> false
        is GeckoRoute.Proxy -> current != route
        else -> route is GeckoRoute.Proxy
    }

    /** Takes [route] for the rest of the process. Unless this returns [RouteEntry.READY], open and load nothing. */
    @MainThread
    suspend fun enter(route: GeckoRoute): RouteEntry =
        // Not tied to the caller, whose cancellation would leave the settings half applied.
        scope.async(start = CoroutineStart.UNDISPATCHED) { ensure(route) }.await()

    /** Like [enter] for callers without a coroutine. [settledIsTor] already waits for its outcome when this returns. */
    @MainThread
    fun enter(route: GeckoRoute, onResult: (RouteEntry) -> Unit) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) { onResult(ensure(route)) }
    }

    /**
     * For an app that has just started the runtime but is not unlocked yet, or waits for Tor: Gecko sends requests of
     * its own from the start, and they must not go out directly. Does nothing if another app has decided the route.
     * The app still has to [enter] before it opens anything. Until then nothing of it can be on its way, so another
     * app may take the process back to the direct route, and nobody depends on Tor yet.
     */
    @MainThread
    fun reserve(route: GeckoRoute) {
        if (route == GeckoRoute.Direct || taken != null || isTor.value || reserved == route) return
        reserved = route
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            switching.withLock { if (reserved == route) applyReservation(route) }
        }
    }

    private suspend fun applyReservation(route: GeckoRoute) {
        val proxy = when (route) {
            GeckoRoute.Direct -> ProxyConfig.None
            // Without the port: only [connectTo] knows whether our daemon still holds it, once Tor is entered.
            GeckoRoute.Tor -> ProxyConfig.Socks5(TOR_HOST, NO_PORT)
            is GeckoRoute.Proxy -> route.proxy.takeIf { it.isValid }?.toConfig() ?: ProxyConfig.None
        }
        // If not even that works, it stays reserved, and the next app has to try again before it gets in.
        if (!leaveDirect(proxy) && returnToDirect()) reserved = null
    }

    private suspend fun dropReservation() {
        if (reserved == null) return
        take(if (returnToDirect()) GeckoRoute.Direct else UNUSABLE)
    }

    private fun take(route: GeckoRoute) {
        taken = route
        reserved = null
    }

    /** [isTor] once every switch that was requested so far has finished. */
    suspend fun settledIsTor(): Boolean = switching.withLock { isTor.value }

    private suspend fun ensure(route: GeckoRoute): RouteEntry = when (route) {
        GeckoRoute.Direct -> {
            if (reserved != null) switching.withLock { dropReservation() }
            if (enterDirect()) RouteEntry.READY else RouteEntry.TAKEN
        }
        GeckoRoute.Tor -> switching.withLock { ensureTor() }
        is GeckoRoute.Proxy -> switching.withLock { ensureProxy(route) }
    }

    private suspend fun ensureTor(): RouteEntry {
        if (taken is GeckoRoute.Proxy) return RouteEntry.TAKEN
        if (!isTor.value) {
            _isTor.value = leaveDirect(ProxyConfig.Socks5(TOR_HOST, torPort))
            // Plain apps may have come in meanwhile: they are on Tor now too, or stay where they were.
            if (isTor.value) take(GeckoRoute.Tor) else if (returnToDirect()) reserved = null
        }
        return if (isTor.value) RouteEntry.READY else RouteEntry.REFUSED
    }

    private suspend fun ensureProxy(route: GeckoRoute.Proxy): RouteEntry {
        val current = taken
        return when {
            current == route -> RouteEntry.READY
            current != null -> RouteEntry.TAKEN
            !route.proxy.isValid -> RouteEntry.REFUSED
            else -> {
                take(route)
                if (leaveDirect(route.proxy.toConfig())) return RouteEntry.READY
                // With settings that may still be half applied, no other app must get in either.
                if (returnToDirect()) taken = null else taken = UNUSABLE
                RouteEntry.REFUSED
            }
        }
    }

    private suspend fun leaveDirect(proxy: ProxyConfig): Boolean = (guard?.onLeavingDirect() ?: true) && switchTo(proxy)

    /** Nothing was sent on the new route yet, and half-applied settings would cut off plain apps. */
    private suspend fun returnToDirect(): Boolean = switchTo(ProxyConfig.None).also { guard?.onStayingDirect() }

    private suspend fun switchTo(proxy: ProxyConfig): Boolean = apply(geckoPrefsFor(proxy))

    private suspend fun apply(wanted: List<Pair<String, Any>>): Boolean =
        withTimeoutOrNull(SWITCH_TIMEOUT_MS) {
            try {
                wanted.forEach { (name, value) -> prefs.set(name, value) }
                // Setting a preference reports success even if Gecko ignored it, so read it back.
                wanted.all { (name, value) -> (prefs.get(name) == value).also { if (!it) Log.e(TAG, "$name was not applied") } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Gecko rejected a proxy setting", e)
                false
            }
        } ?: false

    internal companion object {
        private const val TAG = "GeckoRouting"
        const val SWITCH_TIMEOUT_MS = 10_000L

        /** Android lets no app listen below 1024, so a connection to this port is always refused. */
        const val NO_PORT = 1

        /** Equal to no proxy that an app can have, so every app is told to restart Shellify. */
        private val UNUSABLE = GeckoRoute.Proxy(CustomProxy(ProxyType.SOCKS5, host = "", port = 0))

        private const val LOOPBACK = "127.0.0.1"
        private const val TOR_HOST = LOOPBACK
        private const val SOCKS_HOST = "network.proxy.socks"
        private const val SOCKS_PORT = "network.proxy.socks_port"
        private const val HTTP_HOST = "network.proxy.http"
        private const val HTTP_PORT = "network.proxy.http_port"
        private const val TLS_HOST = "network.proxy.ssl"
        private const val TLS_PORT = "network.proxy.ssl_port"
        private const val PROXY_TYPE = "network.proxy.type"
        private const val PROXY_TYPE_MANUAL = 1
        private const val PROXY_TYPE_SYSTEM = 5
        private const val SOCKS_VERSION = 5
        private const val UNSET = 0

        private fun CustomProxy.toConfig(): ProxyConfig = when (type) {
            ProxyType.SOCKS5 -> ProxyConfig.Socks5(host, port)
            ProxyType.HTTP -> ProxyConfig.Http(host, port)
        }

        /** The proxy type goes last into a proxy, so the address is never half set while in use. */
        fun geckoPrefsFor(proxy: ProxyConfig): List<Pair<String, Any>> = when (proxy) {
            is ProxyConfig.Socks5 -> listOf(
                SOCKS_HOST to proxy.host,
                SOCKS_PORT to proxy.port,
                HTTP_HOST to "",
                HTTP_PORT to UNSET,
                TLS_HOST to "",
                TLS_PORT to UNSET,
            ) + manualPrefs()
            is ProxyConfig.Http -> listOf(
                // Gecko uses no SOCKS proxy without a port, but the host makes it refuse local DNS lookups,
                // which it otherwise still does ahead of a request that goes through an HTTP proxy.
                SOCKS_HOST to LOOPBACK,
                SOCKS_PORT to UNSET,
                HTTP_HOST to proxy.host,
                HTTP_PORT to proxy.port,
                // For https and WebSockets.
                TLS_HOST to proxy.host,
                TLS_PORT to proxy.port,
            ) + manualPrefs()
            // Gecko's own values for everything a proxy changes.
            ProxyConfig.None -> listOf(
                PROXY_TYPE to PROXY_TYPE_SYSTEM,
                SOCKS_HOST to "",
                SOCKS_PORT to UNSET,
                HTTP_HOST to "",
                HTTP_PORT to UNSET,
                TLS_HOST to "",
                TLS_PORT to UNSET,
                "network.proxy.socks_version" to SOCKS_VERSION,
                "network.proxy.socks_remote_dns" to false,
                "network.proxy.socks5_remote_dns" to true,
                "network.proxy.no_proxies_on" to "",
                "network.proxy.failover_direct" to true,
                "network.proxy.allow_bypass" to true,
            ) + bypassPrefs(isAllowed = true)
        }

        private fun manualPrefs(): List<Pair<String, Any>> = listOf(
            "network.proxy.socks_version" to SOCKS_VERSION,
            // With remote DNS on a manual proxy, Gecko also refuses every local lookup and prefetch.
            "network.proxy.socks_remote_dns" to true,
            "network.proxy.socks5_remote_dns" to true,
            "network.proxy.no_proxies_on" to "",
            // Gecko retries without the proxy when it is down unless told not to.
            "network.proxy.failover_direct" to false,
            "network.proxy.allow_bypass" to false,
        ) + bypassPrefs(isAllowed = false) + (PROXY_TYPE to PROXY_TYPE_MANUAL)

        /** What would reach the internet without the proxy of Gecko, which has all of it on by itself. */
        private fun bypassPrefs(isAllowed: Boolean): List<Pair<String, Any>> = listOf(
            // Gecko sends UDP to no proxy.
            "media.peerconnection.enabled" to isAllowed,
            "network.webtransport.enabled" to isAllowed,
            "network.http.http3.enable" to isAllowed,
            // Gecko hands the address of an HLS stream to ExoPlayer, which is Java and does not know its proxy.
            // Without it, pages load a stream through Gecko, as in Firefox on a PC.
            "media.hls.enabled" to isAllowed,
            // The text goes to the speech engine of the device, another app that may send it to its own server.
            "media.webspeech.synth.enabled" to isAllowed,
            // Android fetches the certificate that DRM needs by itself. NotificationDelegateFactory refuses DRM anyway.
            "media.eme.enabled" to isAllowed,
        )
    }
}
