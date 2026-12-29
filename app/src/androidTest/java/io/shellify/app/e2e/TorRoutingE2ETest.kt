package io.shellify.app.e2e

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.mockk.every
import io.mockk.mockk
import io.shellify.app.ShellifyApplication
import io.shellify.app.core.download.DownloadRequest
import io.shellify.app.core.engine.BrowserEngineCallback
import io.shellify.app.core.engine.GeckoViewEngine
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.WebApp
import io.shellify.app.util.FakeTorNetwork
import io.shellify.app.util.FakeTorNetwork.Route
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.ByteArrayOutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * A Tor app must never reach the network directly, whatever other GeckoView apps do in the same process.
 *
 * The pages poll a local server, and open WebRTC connections, all without a network or a Tor
 * daemon (see [FakeTorNetwork]). Every "nothing went out directly" is paired with proof that the page
 * was trying at that time. Tests skip where the Gecko runtime is not installed. Tor mode lasts until the
 * process ends, so the test that needs a direct connection first has to run first, which its name ensures.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class TorRoutingE2ETest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as ShellifyApplication
    private val network = FakeTorNetwork(::page)
    private val torBeacon = network.StunBeacon()
    private val plainBeacon = network.StunBeacon()
    private val engines = mutableListOf<GeckoViewEngine>()

    @Before
    fun setUp() {
        assumeTrue("GeckoView runtime not installed", app.geckoEngineManager.isInstalled())
        app.injectAndLoadGeckoView()
        runBlocking { assertTrue(app.geckoEngineManager.torRouting.connectTo(network.torPort)) }
    }

    @After
    fun tearDown() {
        engines.toList().forEach(::close)
        listOf(network, torBeacon, plainBeacon).forEach { it.close() }
    }

    @Test
    fun torApp_staysOnTor_whenPlainAppOpensAfterIt() {
        open(TOR, useTor = true)
        awaitRequests("the Tor app through the proxy") { network.count(Route.PROXIED, TOR) }

        open(PLAIN, useTor = false)
        awaitRequests("the plain app") { network.count(Route.PROXIED, PLAIN) + network.count(Route.DIRECT, PLAIN) }
        awaitRequests("the Tor app after the plain app opened") { network.count(Route.PROXIED, TOR) + network.count(Route.DIRECT, TOR) }

        assertTorAppNeverWentOutDirectly()
    }

    @Test
    fun plainAppOnSameHost_sharesTorFromThenOn_evenAfterTheTorAppClosed() {
        assumeFalse("an earlier test put this process on Tor", app.torManager.isSharedByAllApps.value)
        val plain = open(PLAIN, useTor = false)
        awaitRequests("the plain app directly") { network.count(Route.DIRECT, PLAIN) }
        awaitRequests("WebRTC of the plain app") { plainBeacon.packets }

        val tor = open(TOR, useTor = true)
        awaitRequests("the Tor app through the proxy") { network.count(Route.PROXIED, TOR) + network.count(Route.DIRECT, TOR) }
        assertTorAppNeverWentOutDirectly()

        close(tor)
        val direct = network.count(Route.DIRECT, PLAIN)
        SystemClock.sleep(AFTER_CLOSE_MS)
        awaitRequests("the plain app through the proxy") { network.count(Route.PROXIED, PLAIN) }
        assertEquals("requests of the plain app that left Tor", direct, network.count(Route.DIRECT, PLAIN))
        assertTorAppNeverWentOutDirectly()
        close(plain)
    }

    @Test
    fun torApp_downloadsThroughTor_withoutASecondRequest() {
        val offered = LinkedBlockingQueue<DownloadRequest>()
        val callback = mockk<BrowserEngineCallback>(relaxed = true) {
            every { onDownload(any()) } answers { offered += firstArg<DownloadRequest>() }
        }

        open(TOR_DOWNLOAD, useTor = true, callback)
        val request = checkNotNull(offered.poll(TIMEOUT_MS, TimeUnit.MILLISECONDS)) { "the page's download was not offered" }
        val saved = ByteArrayOutputStream()
        runBlocking { request.content.writeTo(saved) }

        assertEquals("file.bin", request.fileName)
        assertEquals(FILE_TEXT, saved.toString())
        assertEquals("requests for the file through the proxy", 1, network.count(Route.PROXIED, TOR_FILE))
        assertTorAppNeverWentOutDirectly()
    }

    private fun assertTorAppNeverWentOutDirectly() {
        assertEquals("requests of the Tor app that bypassed Tor", 0, network.count(Route.DIRECT, TOR))
        assertEquals("UDP packets of the Tor app", 0, torBeacon.packets)
    }

    private fun open(
        path: String,
        useTor: Boolean,
        callback: BrowserEngineCallback = mockk(relaxed = true),
    ): GeckoViewEngine {
        val webApp = WebApp(
            name = path,
            url = network.baseUrl + path,
            engineType = EngineType.GECKOVIEW,
            isolationId = "tor-routing-test$path".replace('/', '-'),
            useTor = useTor,
        )
        val engine = GeckoViewEngine(app, app.geckoEngineManager)
        engines += engine
        instrumentation.runOnMainSync {
            engine.createView(app, webApp, callback)
            engine.loadUrl(webApp.url)
        }
        return engine
    }

    private fun close(engine: GeckoViewEngine) {
        if (engines.remove(engine)) instrumentation.runOnMainSync { engine.destroy() }
    }

    /** Waits for [ENOUGH] more events than there are now. */
    private fun awaitRequests(what: String, timeoutMs: Long = TIMEOUT_MS, count: () -> Int) {
        val target = count() + ENOUGH
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (count() < target && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(POLL_MS)
        assertTrue("too few requests from $what: ${count()} of $target", count() >= target)
    }

    private fun page(path: String): String {
        if (path == TOR_DOWNLOAD) return "<!doctype html><script>onload = () => { location.href = '$TOR_FILE' }</script>"
        if (path == TOR_FILE) return FILE_TEXT
        if (path != TOR && path != PLAIN) return ""
        val beacon = if (path == TOR) torBeacon else plainBeacon
        return """
            <!doctype html><script>
            let n = 0;
            function attempt() {
              n++;
              fetch('$path/poll?' + n, {cache: 'no-store'}).catch(() => {});
              if (n % 4 == 1 && window.RTCPeerConnection) {
                const peer = new RTCPeerConnection({iceServers: [{urls: '${beacon.url}'}]});
                peer.createDataChannel('x');
                peer.createOffer().then(offer => peer.setLocalDescription(offer));
              }
            }
            attempt();
            setInterval(attempt, 500);
            </script>
        """.trimIndent()
    }

    private companion object {
        const val TOR = "/tor"
        const val PLAIN = "/plain"
        const val TOR_DOWNLOAD = "/tor/download"
        const val TOR_FILE = "/tor/file.bin"
        const val FILE_TEXT = "only through Tor"
        const val ENOUGH = 5
        const val POLL_MS = 50L
        const val TIMEOUT_MS = 20_000L

        /** Longer than Gecko keeps a service worker or a connection of a closed page. */
        const val AFTER_CLOSE_MS = 45_000L
    }
}
