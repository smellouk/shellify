package io.shellify.app.e2e

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.mockk.every
import io.mockk.mockk
import io.shellify.app.ShellifyApplication
import io.shellify.app.core.engine.BrowserEngineCallback
import io.shellify.app.core.engine.GeckoRoute
import io.shellify.app.core.engine.GeckoViewEngine
import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.model.WebApp
import io.shellify.app.util.FakeTorNetwork
import io.shellify.app.util.FakeTorNetwork.Route
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * With a real Gecko: an app with a proxy sends everything through it, names included, and apps on another
 * route send nothing at all while the process belongs to that proxy.
 *
 * The process stays on the proxy until it ends, which would refuse the GeckoView apps of all later tests.
 * So this runs only when it is asked for by name:
 * `-Pandroid.testInstrumentationRunnerArguments.class=io.shellify.app.e2e.ProxyRoutingE2ETest`
 */
@RunWith(AndroidJUnit4::class)
class ProxyRoutingE2ETest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as ShellifyApplication
    private val network = FakeTorNetwork(::page)
    private val beacon = network.StunBeacon()
    private val engines = mutableListOf<GeckoViewEngine>()

    @Before
    fun setUp() {
        val requested = InstrumentationRegistry.getArguments().getString("class").orEmpty()
        assumeTrue("Runs only by name, see above", ProxyRoutingE2ETest::class.java.name in requested)
        assumeTrue("GeckoView runtime not installed", app.geckoEngineManager.isInstalled())
        app.injectAndLoadGeckoView()
    }

    @After
    fun tearDown() {
        instrumentation.runOnMainSync { engines.forEach { it.destroy() } }
        beacon.close()
        network.close()
    }

    @Test
    fun appWithAProxy_usesNothingElse_andOtherRoutesAreRefused() {
        val proxy = CustomProxy(ProxyType.SOCKS5, "127.0.0.1", network.torPort)
        var isTaken = false
        instrumentation.runOnMainSync { isTaken = app.geckoEngineManager.routing.isTaken(GeckoRoute.Proxy(proxy)) }
        assumeFalse("this process already belongs to another route", isTaken)

        open(PROXIED, proxy)
        awaitRequests(PROXIED)
        // No DNS server knows this name, so it only loads if the proxy is asked to resolve it.
        open(REMOTE_NAME, proxy, base = "http://only-the-proxy-knows.invalid")
        awaitRequests(REMOTE_NAME)

        val errors = CopyOnWriteArrayList<Int>()
        val callback = mockk<BrowserEngineCallback>(relaxed = true) {
            every { onError(any(), any()) } answers { errors += firstArg<Int>() }
        }
        open(OTHER, proxy = null, callback = callback)
        open(OTHER, proxy.copy(port = OTHER_PORT), callback = callback)
        await("both other apps to be refused") { errors.size == 2 }
        SystemClock.sleep(QUIET_MS)

        assertEquals(List(2) { GeckoViewEngine.ERROR_ROUTE_TAKEN }, errors)
        assertEquals("requests of the refused apps", 0, network.count(Route.PROXIED, OTHER) + network.count(Route.DIRECT, OTHER))
        assertEquals("requests around the proxy", 0, network.count(Route.DIRECT, "/"))
        assertEquals("UDP packets around the proxy", 0, beacon.packets)
    }

    private fun open(
        path: String,
        proxy: CustomProxy?,
        base: String = network.baseUrl,
        callback: BrowserEngineCallback = mockk(relaxed = true),
    ) {
        val webApp = WebApp(
            name = path,
            url = base + path,
            engineType = EngineType.GECKOVIEW,
            isolationId = "proxy-routing-test$path".replace('/', '-'),
            allowHttp = true,
            customProxy = proxy,
        )
        val engine = GeckoViewEngine(app, app.geckoEngineManager)
        engines += engine
        instrumentation.runOnMainSync {
            engine.createView(app, webApp, callback)
            engine.loadUrl(webApp.url)
        }
    }

    private fun awaitRequests(path: String) = await("$path through the proxy") { network.count(Route.PROXIED, path) >= ENOUGH }

    private fun await(what: String, isDone: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + TIMEOUT_MS
        while (!isDone() && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(POLL_MS)
        assertTrue("waited in vain for $what", isDone())
    }

    private fun page(path: String): String = """
        <!doctype html><script>
        setInterval(() => fetch('$path/poll', {cache: 'no-store'}).catch(() => {}), 500);
        if (window.RTCPeerConnection) {
          const peer = new RTCPeerConnection({iceServers: [{urls: '${beacon.url}'}]});
          peer.createDataChannel('x');
          peer.createOffer().then(offer => peer.setLocalDescription(offer));
        }
        </script>
    """.trimIndent()

    private companion object {
        const val PROXIED = "/proxied"
        const val REMOTE_NAME = "/remote-name"
        const val OTHER = "/other"
        const val OTHER_PORT = 9
        const val ENOUGH = 5
        const val POLL_MS = 50L
        const val QUIET_MS = 3_000L
        const val TIMEOUT_MS = 20_000L
    }
}
