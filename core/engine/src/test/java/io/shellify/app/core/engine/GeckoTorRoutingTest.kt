package io.shellify.app.core.engine

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GeckoTorRoutingTest {

    private val prefs = FakeGeckoPrefStore()

    private fun TestScope.routing() = GeckoTorRouting(prefs, this)
    private fun isOnTor() = prefs.values["network.proxy.type"] == 1

    @Test
    fun `entering applies every Tor setting and switches the proxy on last`() = runTest {
        val routing = routing()
        assertTrue(routing.connectTo(9050))
        assertTrue(prefs.writes.isEmpty())

        assertTrue(routing.enter())

        val wanted = GeckoTorRouting.geckoPrefsFor(ProxyConfig.Socks5("127.0.0.1", 9050))
        assertEquals(wanted, prefs.writes)
        assertEquals("network.proxy.type" to 1, prefs.writes.last())
        assertEquals("127.0.0.1", prefs.values["network.proxy.socks"])
        assertEquals(9050, prefs.values["network.proxy.socks_port"])
        assertEquals(true, prefs.values["network.proxy.socks_remote_dns"])
        assertEquals(false, prefs.values["network.proxy.failover_direct"])
        assertEquals(false, prefs.values["media.peerconnection.enabled"])
    }

    @Test
    fun `the guard is asked before the proxy is touched`() = runTest {
        val routing = routing()
        var writesBefore = -1
        routing.guard = guard { writesBefore = prefs.writes.size; true }

        assertTrue(routing.enter())

        assertEquals(0, writesBefore)
    }

    @Test
    fun `a guard that refuses keeps the Tor app closed`() = runTest {
        val routing = routing()
        var refusals = 0
        routing.guard = guard(onRefused = { refusals++ }) { false }

        assertFalse(routing.enter())

        assertFalse(routing.isTor.value)
        assertFalse(isOnTor())
        assertEquals(1, refusals)
    }

    private fun guard(onRefused: () -> Unit = {}, onEntering: () -> Boolean) = object : GeckoTorRouting.Guard {
        override suspend fun onEnteringTor() = onEntering()
        override fun onTorRefused() = onRefused()
    }

    @Test
    fun `without a connected daemon Gecko is given a port that no app can open`() = runTest {
        val routing = routing()
        assertTrue(routing.enter())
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
        assertTrue(routing.enter())
        prefs.ignored = "network.proxy.socks_port"

        assertFalse(routing.connectTo(40_001))

        assertTrue(routing.isTor.value)
        assertTrue(isOnTor())
    }

    @Test
    fun `a setting that Gecko ignores refuses the session`() = runTest {
        prefs.ignored = "network.proxy.socks_remote_dns"

        val routing = routing()

        assertFalse(routing.enter())
        assertFalse(routing.isTor.value)
    }

    @Test
    fun `everything that would go around the proxy is off on Tor`() = runTest {
        assertTrue(routing().enter())

        unproxied.forEach { assertEquals(it, false, prefs.values[it]) }
    }

    @Test
    fun `a session is refused if anything that would go around the proxy stays on`() = runTest {
        unproxied.forEach { name ->
            // Gecko's own value, which it then keeps.
            prefs.values[name] = true
            prefs.ignored = name
            val routing = routing()

            assertFalse(name, routing.enter())
            assertFalse(name, routing.isTor.value)
            assertFalse(name, isOnTor())
        }
    }

    @Test
    fun `a setting that Gecko rejects once refuses the session and restores the direct route`() = runTest {
        prefs.rejected = "network.proxy.allow_bypass"
        prefs.isRejectedOnce = true
        val routing = routing()

        assertFalse(routing.enter())
        assertFalse(routing.settledIsTor())
        assertEquals(original, prefs.values)

        prefs.rejected = null
        assertTrue(routing.enter())
    }

    @Test
    fun `a Gecko that never answers refuses the session instead of waiting forever`() = runTest {
        prefs.unanswered = "network.proxy.socks"

        assertFalse(routing().enter())
    }

    @Test
    fun `the callback variant reports the outcome, which is awaited from then on`() = runTest {
        val results = mutableListOf<Boolean>()
        val routing = routing()

        routing.enter { results += it }

        assertTrue(routing.settledIsTor())
        assertEquals(listOf(true), results)
    }

    @Test
    fun `a caller that goes away does not leave the settings half applied`() = runTest {
        val gate = CompletableDeferred<Unit>()
        prefs.beforeSet = { gate.await() }
        val routing = GeckoTorRouting(prefs, backgroundScope)
        val caller = launch { routing.enter() }
        runCurrent()

        caller.cancel()
        gate.complete(Unit)

        assertTrue(routing.settledIsTor())
        assertTrue(isOnTor())
    }

    @Test
    fun `once on Tor nothing leads back, not even much later or after a failure`() = runTest {
        val routing = routing()
        assertTrue(routing.enter())
        val writes = prefs.writes.size
        prefs.rejected = "network.proxy.type"

        advanceTimeBy(ONE_DAY_MS)
        routing.onRuntimeCreated()
        advanceUntilIdle()
        assertTrue(routing.enter())

        assertTrue(routing.isTor.value)
        assertTrue(isOnTor())
        assertEquals("the settings were touched again", writes, prefs.writes.size)
    }

    @Test
    fun `a new runtime does not undo a Tor route that was requested first`() = runTest {
        val routing = routing()
        routing.onRuntimeCreated()
        assertTrue(routing.enter())
        advanceUntilIdle()

        assertTrue(isOnTor())
    }

    private companion object {
        const val ONE_DAY_MS = 86_400_000L

        val unproxied = listOf(
            "media.peerconnection.enabled",
            "network.webtransport.enabled",
            "network.http.http3.enable",
            "media.hls.enabled",
            "media.webspeech.synth.enabled",
        )

        // Read from an untouched GeckoView 140 runtime, the last two from its StaticPrefList.yaml.
        val original = mapOf<String, Any>(
            "network.proxy.type" to 5,
            "network.proxy.socks" to "",
            "network.proxy.socks_port" to 0,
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
        )
    }
}
