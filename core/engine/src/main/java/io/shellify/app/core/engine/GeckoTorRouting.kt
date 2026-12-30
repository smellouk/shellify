package io.shellify.app.core.engine

import android.util.Log
import androidx.annotation.MainThread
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

/**
 * Decides how the process-wide Gecko network stack reaches the internet.
 *
 * GeckoView allows one runtime per process and has no proxy setting per session, so all Gecko apps
 * share one route. It starts out direct, and once a Tor app has been let in it is Tor until the
 * process ends, for every app. There is deliberately no way back: a closed Tor app can leave a
 * service worker or an unfinished request behind, which would then go out directly.
 *
 * On Tor, Gecko is pointed at our daemon only while one is connected ([connectTo]). Otherwise another
 * app that opened the same port in the meantime would receive everything.
 */
class GeckoTorRouting internal constructor(
    private val prefs: GeckoPrefStore,
    private val scope: CoroutineScope,
) {
    constructor() : this(GeckoRuntimePrefStore, CoroutineScope(Dispatchers.Main + SupervisorJob()))

    private val switching = Mutex()

    /** Whatever must be out of the way before Gecko goes on Tor. */
    internal interface Guard {
        /** Returns false if it could not get out of the way; Gecko then stays off Tor and the Tor app is refused. */
        suspend fun onEnteringTor(): Boolean

        /** Gecko is not on Tor after all. */
        fun onTorRefused()
    }

    internal var guard: Guard? = null

    // Written under the lock only.
    private var torPort = NO_PORT

    private val _isTor = MutableStateFlow(false)

    /** Whether all Gecko traffic of this process goes through Tor. Never returns to false. */
    val isTor: StateFlow<Boolean> = _isTor.asStateFlow()

    /** States the direct route explicitly for a new runtime. */
    internal fun onRuntimeCreated() {
        scope.launch { switching.withLock { if (!isTor.value) switchTo(ProxyConfig.None) } }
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
     * Sends all Gecko traffic through Tor for the rest of the process. Returns true only once Gecko
     * has confirmed every setting; on false the caller must not open or load anything.
     */
    @MainThread
    suspend fun enter(): Boolean =
        // Not tied to the caller, whose cancellation would leave the settings half applied.
        scope.async(start = CoroutineStart.UNDISPATCHED) { ensureTor() }.await()

    /** Like [enter] for callers without a coroutine. [settledIsTor] already waits for its outcome when this returns. */
    @MainThread
    fun enter(onResult: (Boolean) -> Unit) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) { onResult(ensureTor()) }
    }

    /** [isTor] once every switch that was requested so far has finished. */
    suspend fun settledIsTor(): Boolean = switching.withLock { isTor.value }

    private suspend fun ensureTor(): Boolean = switching.withLock {
        if (!isTor.value) {
            val isClear = guard?.onEnteringTor() ?: true
            _isTor.value = isClear && switchTo(ProxyConfig.Socks5(TOR_HOST, torPort))
            if (!isTor.value) {
                // No Tor app has sent anything yet, and half-applied settings would cut off plain apps.
                switchTo(ProxyConfig.None)
                guard?.onTorRefused()
            }
        }
        isTor.value
    }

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
        private const val TAG = "GeckoTorRouting"
        const val SWITCH_TIMEOUT_MS = 10_000L

        /** Android lets no app listen below 1024, so a connection to this port is always refused. */
        const val NO_PORT = 1

        private const val TOR_HOST = "127.0.0.1"
        private const val SOCKS_PORT = "network.proxy.socks_port"
        private const val PROXY_TYPE = "network.proxy.type"
        private const val PROXY_TYPE_MANUAL = 1
        private const val PROXY_TYPE_SYSTEM = 5
        private const val SOCKS_VERSION = 5

        /** The proxy type goes last into Tor, so the address is never half set while in use. */
        fun geckoPrefsFor(proxy: ProxyConfig): List<Pair<String, Any>> = when (proxy) {
            is ProxyConfig.Socks5 -> listOf(
                "network.proxy.socks" to proxy.host,
                SOCKS_PORT to proxy.port,
                "network.proxy.socks_version" to SOCKS_VERSION,
                // With remote DNS on a manual proxy, Gecko also refuses every local lookup and prefetch.
                "network.proxy.socks_remote_dns" to true,
                "network.proxy.socks5_remote_dns" to true,
                "network.proxy.no_proxies_on" to "",
                // Gecko retries without the proxy when it is down unless told not to.
                "network.proxy.failover_direct" to false,
                "network.proxy.allow_bypass" to false,
            ) + udpPrefs(isAllowed = false) + (PROXY_TYPE to PROXY_TYPE_MANUAL)
            // Gecko's own values for everything the Tor route changes.
            else -> listOf(
                PROXY_TYPE to PROXY_TYPE_SYSTEM,
                "network.proxy.socks" to "",
                SOCKS_PORT to 0,
                "network.proxy.socks_version" to SOCKS_VERSION,
                "network.proxy.socks_remote_dns" to false,
                "network.proxy.socks5_remote_dns" to true,
                "network.proxy.no_proxies_on" to "",
                "network.proxy.failover_direct" to true,
                "network.proxy.allow_bypass" to true,
            ) + udpPrefs(isAllowed = true)
        }

        /** What would reach the internet without the proxy of Gecko, which has all of it on by itself. */
        private fun udpPrefs(isAllowed: Boolean): List<Pair<String, Any>> = listOf(
            // These use UDP, which a SOCKS proxy to Tor cannot carry.
            "media.peerconnection.enabled" to isAllowed,
            "network.webtransport.enabled" to isAllowed,
            "network.http.http3.enable" to isAllowed,
            // Gecko hands the address of an HLS video to ExoPlayer, which is Java and does not know its proxy.
            "media.hls.enabled" to isAllowed,
            // The text goes to the speech engine of the device, another app that may send it to its own server.
            "media.webspeech.synth.enabled" to isAllowed,
        )
    }
}
