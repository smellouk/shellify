package io.shellify.app.core.engine

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.ProxyLogin
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.model.WebApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GeckoRoutingTest {

    private val prefs = FakeGeckoPrefStore()

    private fun TestScope.routing() = GeckoRouting(prefs, this)
    private fun isOnTor() = prefs.values["network.proxy.type"] == 1

    @Test
    fun `entering applies every Tor setting and switches the proxy on last`() = runTest {
        val routing = routing()
        assertTrue(routing.connectTo(9050))
        assertTrue(prefs.writes.isEmpty())

        assertTrue(routing.enterTor())

        val wanted = GeckoRouting.geckoPrefsFor(ProxyConfig.Socks5("127.0.0.1", 9050))
        assertEquals(wanted, prefs.writes)
        assertEquals("network.proxy.type" to 1, prefs.writes.last())
        assertEquals("127.0.0.1", prefs.values["network.proxy.socks"])
        assertEquals(9050, prefs.values["network.proxy.socks_port"])
        assertEquals(true, prefs.values["network.proxy.socks_remote_dns"])
        assertEquals(false, prefs.values["network.proxy.failover_direct"])
        unproxied.forEach { assertEquals(it, false, prefs.values[it]) }
    }

    @Test
    fun `an app is refused if anything that would go around its route stays on`() = runTest {
        listOf(GeckoRoute.Tor, GeckoRoute.Proxy(socks), GeckoRoute.Proxy(http)).forEach { route ->
            unproxied.forEach { name ->
                // Gecko's own value, which it then keeps.
                prefs.values[name] = true
                prefs.ignored = name
                val routing = routing()

                assertEquals("$name on $route", RouteEntry.REFUSED, routing.enter(route))
                assertFalse(name, routing.isTor.value)
                assertFalse(name, isOnTor())
            }
        }
    }

    @Test
    fun `the guard is asked before the proxy is touched`() = runTest {
        val routing = routing()
        var writesBefore = -1
        routing.guard = guard { writesBefore = prefs.writes.size; true }

        assertTrue(routing.enterTor())

        assertEquals(0, writesBefore)
    }

    @Test
    fun `a guard that refuses keeps the Tor app closed`() = runTest {
        val routing = routing()
        var refusals = 0
        routing.guard = guard(onRefused = { refusals++ }) { false }

        assertFalse(routing.enterTor())

        assertFalse(routing.isTor.value)
        assertFalse(isOnTor())
        assertEquals(1, refusals)
    }

    private fun guard(onRefused: () -> Unit = {}, onEntering: () -> Boolean) = object : GeckoRouting.Guard {
        override suspend fun onLeavingDirect() = onEntering()
        override fun onStayingDirect() = onRefused()
    }

    @Test
    fun `without a connected daemon Gecko is given a port that no app can open`() = runTest {
        val routing = routing()
        assertTrue(routing.enterTor())
        assertEquals(1, prefs.values["network.proxy.socks_port"])

        assertTrue(routing.connectTo(40_001))
        assertEquals(40_001, prefs.values["network.proxy.socks_port"])

        assertTrue(routing.disconnect())
        assertEquals(1, prefs.values["network.proxy.socks_port"])
        assertTrue(isOnTor())
    }

    @Test
    fun `a port that Gecko does not accept is reported, and the route stays Tor`() = runTest {
        val routing = routing()
        assertTrue(routing.enterTor())
        prefs.ignored = "network.proxy.socks_port"

        assertFalse(routing.connectTo(40_001))

        assertTrue(routing.isTor.value)
        assertTrue(isOnTor())
    }

    @Test
    fun `a setting that Gecko ignores refuses the session`() = runTest {
        prefs.ignored = "network.proxy.socks_remote_dns"

        val routing = routing()

        assertFalse(routing.enterTor())
        assertFalse(routing.isTor.value)
    }

    @Test
    fun `a setting that Gecko rejects once refuses the session and restores the direct route`() = runTest {
        prefs.rejected = "network.proxy.allow_bypass"
        prefs.isRejectedOnce = true
        val routing = routing()

        assertFalse(routing.enterTor())
        assertFalse(routing.settledIsTor())
        assertEquals(original, prefs.values)

        prefs.rejected = null
        assertTrue(routing.enterTor())
    }

    @Test
    fun `a Gecko that never answers refuses the session instead of waiting forever`() = runTest {
        prefs.unanswered = "network.proxy.socks"

        assertFalse(routing().enterTor())
    }

    @Test
    fun `the callback variant reports the outcome, which is awaited from then on`() = runTest {
        val results = mutableListOf<RouteEntry>()
        val routing = routing()

        routing.enter(GeckoRoute.Tor) { results += it }

        assertTrue(routing.settledIsTor())
        assertEquals(listOf(RouteEntry.READY), results)
    }

    @Test
    fun `a caller that goes away does not leave the settings half applied`() = runTest {
        val gate = CompletableDeferred<Unit>()
        prefs.beforeSet = { gate.await() }
        val routing = GeckoRouting(prefs, backgroundScope)
        val caller = launch { routing.enterTor() }
        runCurrent()

        caller.cancel()
        gate.complete(Unit)

        assertTrue(routing.settledIsTor())
        assertTrue(isOnTor())
    }

    @Test
    fun `once on Tor nothing leads back, not even much later or after a failure`() = runTest {
        val routing = routing()
        assertTrue(routing.enterTor())
        val writes = prefs.writes.size
        prefs.rejected = "network.proxy.type"

        advanceTimeBy(ONE_DAY_MS)
        routing.onRuntimeCreated()
        advanceUntilIdle()
        assertTrue(routing.enterTor())

        assertTrue(routing.isTor.value)
        assertTrue(isOnTor())
        assertEquals("the settings were touched again", writes, prefs.writes.size)
    }

    @Test
    fun `a new runtime does not undo a Tor route that was requested first`() = runTest {
        val routing = routing()
        routing.onRuntimeCreated()
        assertTrue(routing.enterTor())
        advanceUntilIdle()

        assertTrue(isOnTor())
    }

    @Test
    fun `a SOCKS5 proxy gets everything, including the lookups of names`() = runTest {
        assertEquals(RouteEntry.READY, routing().enter(GeckoRoute.Proxy(socks)))

        assertEquals("proxy.home", prefs.values["network.proxy.socks"])
        assertEquals(1080, prefs.values["network.proxy.socks_port"])
        assertEquals("", prefs.values["network.proxy.http"])
        assertNeverAroundTheProxy()
    }

    @Test
    fun `an HTTP proxy gets everything, and no name is looked up on the device`() = runTest {
        val routing = routing()
        assertEquals(RouteEntry.READY, routing.enter(GeckoRoute.Proxy(http)))

        listOf("http", "ssl").forEach {
            assertEquals("10.0.0.2", prefs.values["network.proxy.$it"])
            assertEquals(3128, prefs.values["network.proxy.${it}_port"])
        }
        // Gecko refuses local lookups only with a SOCKS host, and uses no SOCKS proxy without a port.
        assertEquals("127.0.0.1", prefs.values["network.proxy.socks"])
        assertEquals(0, prefs.values["network.proxy.socks_port"])
        assertEquals(ProxyLogin("me", "secret"), routing.appProxy?.login)
        assertNeverAroundTheProxy()
    }

    private fun assertNeverAroundTheProxy() {
        assertEquals("network.proxy.type" to 1, prefs.writes.last())
        assertEquals(5, prefs.values["network.proxy.socks_version"])
        assertEquals("", prefs.values["network.proxy.no_proxies_on"])
        listOf("network.proxy.socks_remote_dns", "network.proxy.socks5_remote_dns").forEach { assertEquals(it, true, prefs.values[it]) }
        (unproxied + listOf("network.proxy.failover_direct", "network.proxy.allow_bypass"))
            .forEach { assertEquals(it, false, prefs.values[it]) }
    }

    @Test
    fun `next to a proxy only the same proxy with the same login gets in`() = runTest {
        val routing = routing()
        routing.enter(GeckoRoute.Proxy(http))
        val writes = prefs.writes.size

        assertEquals(RouteEntry.READY, routing.enter(GeckoRoute.Proxy(http.copy())))
        listOf(
            GeckoRoute.Direct,
            GeckoRoute.Tor,
            GeckoRoute.Proxy(socks),
            GeckoRoute.Proxy(http.copy(port = 3129)),
            GeckoRoute.Proxy(http.copy(password = "other")),
            GeckoRoute.Proxy(http.copy(username = null, password = null)),
        ).forEach { assertEquals("$it", RouteEntry.TAKEN, routing.enter(it)) }
        assertFalse(routing.enterDirect())
        routing.onRuntimeCreated()
        advanceUntilIdle()

        assertFalse(routing.isTor.value)
        assertEquals("the settings were touched again", writes, prefs.writes.size)
    }

    @Test
    fun `no proxy gets in once a plain app or a Tor app is there`() = runTest {
        val direct = routing()
        assertTrue(direct.enterDirect())
        assertEquals(RouteEntry.TAKEN, direct.enter(GeckoRoute.Proxy(socks)))
        assertTrue(prefs.writes.isEmpty())
        assertNull(direct.appProxy)

        val tor = routing()
        tor.enterTor()
        assertEquals(RouteEntry.TAKEN, tor.enter(GeckoRoute.Proxy(socks)))
        assertEquals("127.0.0.1", prefs.values["network.proxy.socks"])
    }

    @Test
    fun `a plain app that comes while a Tor app is entering keeps a proxy out, also if Tor is refused`() = runTest {
        val gate = CompletableDeferred<Unit>()
        prefs.beforeSet = { gate.await() }
        prefs.rejected = "network.proxy.allow_bypass"
        prefs.isRejectedOnce = true
        val routing = routing()
        val entries = mutableListOf<RouteEntry>()
        routing.enter(GeckoRoute.Tor) { entries += it }

        assertTrue(routing.enterDirect())
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf(RouteEntry.REFUSED), entries)
        assertEquals(RouteEntry.TAKEN, routing.enter(GeckoRoute.Proxy(socks)))
    }

    @Test
    fun `the first app keeps Gecko off the direct route before it opens anything`() = runTest {
        val proxied = routing()
        proxied.reserve(GeckoRoute.Proxy(socks))
        advanceUntilIdle()
        assertEquals("proxy.home", prefs.values["network.proxy.socks"])
        assertNeverAroundTheProxy()
        assertEquals(RouteEntry.READY, proxied.enter(GeckoRoute.Proxy(socks)))
        assertFalse(proxied.enterDirect())

        val tor = routing()
        assertTrue(tor.connectTo(9050))
        tor.reserve(GeckoRoute.Tor)
        advanceUntilIdle()
        assertNeverAroundTheProxy()
        assertEquals("nothing may be sent before the app is let in", GeckoRouting.NO_PORT, prefs.values["network.proxy.socks_port"])
        assertFalse("nobody depends on Tor yet", tor.settledIsTor())

        assertTrue(tor.enterTor())
        assertEquals(9050, prefs.values["network.proxy.socks_port"])
    }

    @Test
    fun `an app that never came in does not decide for the next one`() = runTest {
        listOf(GeckoRoute.Tor, GeckoRoute.Proxy(http)).forEach { route ->
            val routing = routing()
            var stays = 0
            routing.guard = guard(onRefused = { stays++ }) { true }
            routing.onRuntimeCreated()
            routing.reserve(route)
            assertFalse("$route must be left first", routing.enterDirect())

            assertEquals("$route", RouteEntry.READY, routing.enter(GeckoRoute.Direct))
            advanceUntilIdle()

            assertEquals("$route", original, prefs.values)
            assertEquals(1, stays)
            assertTrue(routing.enterDirect())
            assertEquals(RouteEntry.TAKEN, routing.enter(GeckoRoute.Proxy(socks)))
            assertTrue("a Tor app that is unlocked later still moves everything to Tor", routing.enterTor())
        }
    }

    @Test
    fun `another route can be entered over a reserved one`() = runTest {
        val routing = routing()
        routing.reserve(GeckoRoute.Tor)
        assertFalse(routing.isTaken(GeckoRoute.Proxy(socks)))
        assertEquals(RouteEntry.READY, routing.enter(GeckoRoute.Proxy(socks)))
        assertEquals(1080, prefs.values["network.proxy.socks_port"])

        val other = routing()
        other.reserve(GeckoRoute.Proxy(http))
        assertNull(other.appProxy)
        assertTrue(other.enterTor())
        assertEquals("", prefs.values["network.proxy.http"])
        assertNeverAroundTheProxy()
    }

    @Test
    fun `a plain app does not get in while the route of a reserved app cannot be left`() = runTest {
        val routing = routing()
        routing.reserve(GeckoRoute.Tor)
        advanceUntilIdle()
        prefs.rejected = "network.proxy.type"

        assertEquals(RouteEntry.TAKEN, routing.enter(GeckoRoute.Direct))
        assertFalse(routing.enterDirect())
        assertTrue(routing.isTaken(GeckoRoute.Direct))
    }

    @Test
    fun `an app that is only being opened changes nothing for the apps that are there`() = runTest {
        val direct = routing()
        direct.enterDirect()
        direct.reserve(GeckoRoute.Tor)
        direct.reserve(GeckoRoute.Proxy(socks))
        routing().reserve(GeckoRoute.Direct)
        advanceUntilIdle()
        assertTrue(direct.enterDirect())
        assertTrue(prefs.writes.isEmpty())
    }

    @Test
    fun `an app whose early try failed can still enter`() = runTest {
        prefs.rejected = "network.proxy.allow_bypass"
        prefs.isRejectedOnce = true
        val routing = routing()
        routing.reserve(GeckoRoute.Proxy(socks))
        advanceUntilIdle()
        assertEquals(original, prefs.values)
        assertEquals(RouteEntry.READY, routing.enter(GeckoRoute.Proxy(socks)))
    }

    @Test
    fun `no plain app gets in while a proxy is being set`() = runTest {
        val gate = CompletableDeferred<Unit>()
        prefs.beforeSet = { gate.await() }
        val routing = routing()
        val entries = mutableListOf<RouteEntry>()
        routing.enter(GeckoRoute.Proxy(socks)) { entries += it }

        assertFalse(routing.enterDirect())
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf(RouteEntry.READY), entries)
    }

    @Test
    fun `a proxy that Gecko does not accept is refused, and other apps can go on`() = runTest {
        prefs.rejected = "network.proxy.allow_bypass"
        prefs.isRejectedOnce = true
        val routing = routing()
        var stays = 0
        routing.guard = guard(onRefused = { stays++ }) { true }

        assertEquals(RouteEntry.REFUSED, routing.enter(GeckoRoute.Proxy(socks)))

        assertEquals(original, prefs.values)
        assertEquals(1, stays)
        assertNull(routing.appProxy)
        assertTrue(routing.enterDirect())
    }

    @Test
    fun `with half applied settings that cannot be undone nobody gets in`() = runTest {
        prefs.rejected = "network.proxy.allow_bypass"
        val routing = routing()

        assertEquals(RouteEntry.REFUSED, routing.enter(GeckoRoute.Proxy(socks)))

        assertFalse(routing.enterDirect())
        assertEquals(RouteEntry.TAKEN, routing.enter(GeckoRoute.Proxy(socks)))
        assertEquals(RouteEntry.TAKEN, routing.enter(GeckoRoute.Tor))
    }

    @Test
    fun `a route that would be refused is known in advance`() = runTest {
        val proxy = GeckoRoute.Proxy(http)
        val routing = routing()
        assertFalse(routing.isTaken(proxy))

        routing.enter(proxy)
        assertFalse(routing.isTaken(proxy))
        listOf(GeckoRoute.Direct, GeckoRoute.Tor, GeckoRoute.Proxy(socks), GeckoRoute.Proxy(http.copy(password = "other")))
            .forEach { assertTrue("$it", routing.isTaken(it)) }

        val direct = routing().apply { enterDirect() }
        assertTrue(direct.isTaken(proxy))
        assertFalse(direct.isTaken(GeckoRoute.Direct))
        assertFalse(direct.isTaken(GeckoRoute.Tor))
    }

    @Test
    fun `a damaged proxy is refused and never replaced by the direct route`() = runTest {
        assertEquals(RouteEntry.REFUSED, routing().enter(GeckoRoute.Proxy(socks.copy(host = ""))))
        assertTrue(prefs.writes.isEmpty())
    }

    @Test
    fun `the route of an app follows its settings, and Tor comes first`() {
        val app = WebApp(name = "App", url = "https://example.com")
        assertEquals(GeckoRoute.Direct, app.geckoRoute)
        assertEquals(GeckoRoute.Tor, app.copy(useTor = true, customProxy = socks).geckoRoute)
        assertEquals(GeckoRoute.Proxy(socks), app.copy(customProxy = socks).geckoRoute)
        assertFalse("secret" in GeckoRoute.Proxy(http).toString())
    }

    private companion object {
        val socks = CustomProxy(ProxyType.SOCKS5, "proxy.home", 1080)
        val http = CustomProxy(ProxyType.HTTP, "10.0.0.2", 3128, "me", "secret")

        const val ONE_DAY_MS = 86_400_000L

        val unproxied = listOf(
            "media.peerconnection.enabled",
            "network.webtransport.enabled",
            "network.http.http3.enable",
            "media.hls.enabled",
            "media.webspeech.synth.enabled",
            "media.eme.enabled",
        )

        // Read from an untouched GeckoView 140 runtime, the last three from its lists of defaults.
        val original = mapOf<String, Any>(
            "network.proxy.type" to 5,
            "network.proxy.socks" to "",
            "network.proxy.socks_port" to 0,
            "network.proxy.http" to "",
            "network.proxy.http_port" to 0,
            "network.proxy.ssl" to "",
            "network.proxy.ssl_port" to 0,
            "network.proxy.socks_version" to 5,
            "network.proxy.socks_remote_dns" to false,
            "network.proxy.socks5_remote_dns" to true,
            "network.proxy.no_proxies_on" to "",
            "network.proxy.failover_direct" to true,
            "network.proxy.allow_bypass" to true,
            "media.peerconnection.enabled" to true,
            "network.webtransport.enabled" to true,
            "network.http.http3.enable" to true,
            "media.hls.enabled" to true,
            "media.webspeech.synth.enabled" to true,
            "media.eme.enabled" to true,
        )
    }
}
