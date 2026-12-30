package io.shellify.app.core.engine

import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mozilla.geckoview.GeckoRuntime

@OptIn(ExperimentalCoroutinesApi::class)
class GeckoEngineManagerProxyTest {

    private lateinit var manager: GeckoEngineManager

    @Before
    fun setUp() {
        val context = mockk<android.content.Context>(relaxed = true)
        manager = GeckoEngineManager(context)
        manager.routing = GeckoRouting(FakeGeckoPrefStore(), CoroutineScope(UnconfinedTestDispatcher()))
        // Override the runtimeFactory so tests never call real GeckoRuntime.create().
        manager.runtimeFactory = { mockk<GeckoRuntime>(relaxed = true) }
    }

    @Test
    fun `G1 - getRuntime returns the same single instance on every call`() {
        // GeckoView allows only ONE GeckoRuntime per process, whichever app asks for it.
        assertSame(manager.getRuntime(), manager.getRuntime())
    }

    @Test
    fun `G2 - getRuntime never leaves the Tor route`() = runTest {
        // Every plain app and every return to an app calls getRuntime(). It used to reset the proxy
        // under a running Tor page, which then loaded directly.
        val prefs = FakeGeckoPrefStore()
        val routing = GeckoRouting(prefs, backgroundScope)
        manager.routing = routing
        manager.getRuntime()
        assertTrue(routing.enterTor())
        val writes = prefs.writes.size

        manager.getRuntime()
        testScheduler.advanceUntilIdle()

        assertEquals(writes, prefs.writes.size)
        assertEquals(1, prefs.values["network.proxy.type"])
    }

    @Test
    fun `G3 - creating the runtime states the direct route explicitly`() = runTest {
        val prefs = FakeGeckoPrefStore()
        manager.routing = GeckoRouting(prefs, this)

        manager.getRuntime()
        testScheduler.advanceUntilIdle()

        assertEquals(5, prefs.values["network.proxy.type"])
    }

    @Test
    fun `G3b - a new runtime goes straight to the route of the app that started it`() = runTest {
        val prefs = FakeGeckoPrefStore()
        manager.routing = GeckoRouting(prefs, this)

        manager.getRuntime()
        manager.routing.enterIfFree(GeckoRoute.Tor)
        testScheduler.advanceUntilIdle()

        assertEquals("the direct route must not be set at all", emptyList<Any>(), prefs.writes.filter { it == ("network.proxy.type" to 5) })
        assertEquals(1, prefs.values["network.proxy.type"])
    }

    @Test
    fun `G4 - getRuntime leaves the proxy of the whole Java process alone`() {
        System.setProperty("socksProxyHost", "other")
        try {
            manager.getRuntime()
            assertEquals("other", System.getProperty("socksProxyHost"))
        } finally {
            System.clearProperty("socksProxyHost")
        }
    }

    @Test
    fun `G7 - clearDataForContext does not throw when runtime exists`() {
        manager.getRuntime()
        // GeckoRuntime is a relaxed mock, just assert no exception is thrown.
        manager.clearDataForContext("test-isolation-id")
    }

    @Test
    fun `G8 - clearDataForContext is a no-op when Gecko is not installed`() {
        // No getRuntime() call: runtime is null. Must not throw.
        manager.clearDataForContext("test-isolation-id")
    }
}
