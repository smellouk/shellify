package io.shellify.app.core.engine

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.torproject.jni.TorService

@OptIn(ExperimentalCoroutinesApi::class)
class TorManagerTest {

    private val testDispatcher = StandardTestDispatcher()
    private val testScope = TestScope(testDispatcher)

    private val context = mockk<Context>(relaxed = true) { every { bindService(any(), any<ServiceConnection>(), any<Int>()) } returns true }
    private val session = "session"
    private val torProcess = ComponentName("io.shellify.app", "org.torproject.jni.TorService")
    private val prefs = FakeGeckoPrefStore()
    private val routing = GeckoRouting(prefs, testScope)

    private val daemon = FakeDaemon()

    private fun buildManager() = TorManager(context, testScope, routing, daemon)

    private fun TestScope.startedManager(keepIdentity: Boolean = true): TorManager = buildManager().also {
        it.ensureStarted(session, keepIdentity)
        runCurrent()
        it.connect()
    }

    /** A Tor app that was let in and has been closed again. */
    private suspend fun TestScope.managerAfterLastSession(keepIdentity: Boolean = true): TorManager = startedManager(keepIdentity).also {
        assertTrue(routing.enterTor())
        it.release(session)
        runCurrent()
    }

    private fun assertRouteIsTor() = assertEquals(1, prefs.values["network.proxy.type"])

    private fun TorManager.connect() {
        onStatus(TorService.STATUS_STARTING)
        onStatus(TorService.STATUS_ON)
        testScope.runCurrent()
        assertEquals(TorState.Ready, torState.value)
    }

    private fun verifyStarts(count: Int) = verify(exactly = count) { context.bindService(any(), any<ServiceConnection>(), any<Int>()) }

    @Test
    fun `T1 - torState is initially Stopped`() {
        val manager = buildManager()

        assertEquals(TorState.Stopped, manager.torState.value)
    }

    @Test
    fun `T2 - closing the last session keeps daemon and route, however long ago it was`() = testScope.runTest {
        val manager = managerAfterLastSession()

        advanceTimeBy(ONE_DAY_MS)

        assertEquals(TorState.Ready, manager.torState.value)
        assertTrue(manager.isSharedByAllApps.value)
        assertRouteIsTor()
        verify(exactly = 0) { context.unbindService(any()) }
    }

    @Test
    fun `T3 - a session that closes before Gecko was put on Tor takes the daemon with it`() = testScope.runTest {
        val manager = startedManager()

        manager.release(session)
        runCurrent()

        assertEquals(TorState.Stopped, manager.torState.value)
        assertFalse(manager.isSharedByAllApps.value)
    }

    @Test
    fun `T3b - a Tor app that is closed while it is still connecting takes the daemon with it`() = testScope.runTest {
        val manager = buildManager()
        routing.reserve(GeckoRoute.Tor)
        manager.ensureStarted(session)
        runCurrent()
        assertEquals(TorState.Connecting, manager.torState.value)

        manager.release(session)
        runCurrent()

        assertEquals(TorState.Stopped, manager.torState.value)
        assertFalse(manager.isSharedByAllApps.value)
        assertEquals(RouteEntry.READY, routing.enter(GeckoRoute.Direct))
        assertEquals(5, prefs.values["network.proxy.type"])
    }

    @Test
    fun `T4 - a new identity replaces the daemon and stays on Tor meanwhile`() = testScope.runTest {
        val manager = startedManager()
        assertTrue(routing.enterTor())

        manager.newIdentity()

        assertEquals(TorState.Connecting, manager.torState.value)
        assertRouteIsTor()
        verify(exactly = 1) { context.unbindService(any()) }
        runCurrent()
        verifyStarts(2)
        manager.connect()
    }

    @Test
    fun `T4i - the port is only named while our own daemon is connected`() = testScope.runTest {
        val manager = buildManager()
        assertEquals(null, manager.socksPort)
        manager.ensureStarted(session)
        runCurrent()
        manager.connect()
        assertEquals(daemon.port, manager.socksPort)

        manager.newIdentity()

        assertEquals(null, manager.socksPort)
    }

    @Test
    fun `T4g - a new daemon starts only after the old one is gone, and Gecko is cut off before that`() = testScope.runTest {
        val manager = startedManager()
        assertTrue(routing.enterTor())
        val ended = CompletableDeferred<Boolean>()
        var portWhenEnding: Any? = null
        daemon.onEnd = {
            portWhenEnding = prefs.values[SOCKS_PORT]
            ended.await()
        }

        manager.newIdentity()
        advanceTimeBy(ONE_DAY_MS)
        assertEquals(GeckoRouting.NO_PORT, portWhenEnding)
        verifyStarts(1)

        ended.complete(true)
        runCurrent()
        verifyStarts(2)
        manager.connect()
    }

    @Test
    fun `T4h - an old daemon that cannot be ended is reported instead of running a second one`() = testScope.runTest {
        val manager = startedManager()
        daemon.onEnd = { false }

        manager.newIdentity()
        runCurrent()

        assertTrue(manager.torState.value is TorState.Error)
        verifyStarts(1)
    }

    @Test
    fun `T4i - many changes in a row end in one working daemon with all its restarts`() = testScope.runTest {
        val manager = startedManager()
        daemon.onEnd = {
            delay(ENDING_MS)
            true
        }

        repeat(5) {
            manager.newIdentity()
            manager.retry()
            advanceTimeBy(ENDING_MS / 2)
        }
        advanceTimeBy(ENDING_MS * 10)
        verifyStarts(2)
        assertEquals("daemons ended at the same time", 1, daemon.mostAtOnce)
        manager.connect()

        daemon.onEnd = { true }
        repeat(TorManager.MAX_RESTARTS) {
            manager.torServiceConnection.onServiceDisconnected(torProcess)
            assertEquals(TorState.Connecting, manager.torState.value)
            advanceTimeBy(TorManager.RESTART_DELAY_MS * 10)
        }
        manager.connect()
    }

    @Test
    fun `T19 - Gecko follows the port that our daemon reports`() = testScope.runTest {
        daemon.port = 40_001
        val manager = startedManager()
        assertTrue(routing.enterTor())
        assertEquals(40_001, prefs.values[SOCKS_PORT])

        daemon.port = 40_002
        manager.newIdentity()
        runCurrent()
        assertEquals(GeckoRouting.NO_PORT, prefs.values[SOCKS_PORT])
        manager.connect()

        assertEquals(40_002, prefs.values[SOCKS_PORT])
    }

    @Test
    fun `T20 - a daemon that does not confirm its port is never reported as connected`() = testScope.runTest {
        daemon.port = null
        val manager = buildManager()
        val states = mutableListOf<TorState>()
        backgroundScope.launch { manager.torState.collect { states += it } }

        manager.ensureStarted(session)
        repeat(TorManager.MAX_RESTARTS + 1) {
            runCurrent()
            manager.onStatus(TorService.STATUS_STARTING)
            manager.onStatus(TorService.STATUS_ON)
            advanceTimeBy(TorManager.RESTART_DELAY_MS * 10)
        }

        assertTrue(manager.torState.value is TorState.Error)
        assertFalse(TorState.Ready in states)
    }

    @Test
    fun `T21 - whenever the daemon is lost for good, Gecko stays on Tor without a port`() = testScope.runTest {
        val manager = managerAfterLastSession()

        manager.forceStop()
        runCurrent()

        assertRouteIsTor()
        assertEquals(GeckoRouting.NO_PORT, prefs.values[SOCKS_PORT])
    }

    @Test
    fun `T22 - stopAndAwait returns only once the daemon is gone`() = testScope.runTest {
        val manager = startedManager()
        val ended = CompletableDeferred<Boolean>()
        daemon.onEnd = { ended.await() }

        val stopping = async { manager.stopAndAwait() }
        runCurrent()
        assertFalse(stopping.isCompleted)

        ended.complete(true)
        runCurrent()
        assertTrue(stopping.isCompleted)
    }

    @Test
    fun `T4b - without a connected daemon there is no identity to replace`() = testScope.runTest {
        val manager = buildManager()

        manager.newIdentity()
        assertEquals(TorState.Stopped, manager.torState.value)

        manager.ensureStarted(session)
        runCurrent()
        manager.newIdentity()
        runCurrent()
        verifyStarts(1)
    }

    @Test
    fun `T4c - an app that does not keep its identity waits for a new one`() = testScope.runTest {
        val manager = managerAfterLastSession()

        manager.ensureStarted("next", keepIdentity = false)

        // At once, so that the caller cannot mistake the old circuits for its own.
        assertEquals(TorState.Connecting, manager.torState.value)
        runCurrent()
        verifyStarts(2)
    }

    @Test
    fun `T4d - the identity of an app that does not keep it is not passed on to the next one`() = testScope.runTest {
        val manager = managerAfterLastSession(keepIdentity = false)
        verifyStarts(1)

        manager.ensureStarted("next", keepIdentity = true)
        runCurrent()
        verifyStarts(2)

        manager.connect()
        manager.release("next")
        manager.ensureStarted("third", keepIdentity = true)
        runCurrent()
        verifyStarts(2)
    }

    @Test
    fun `T4e - apps that are open are not cut off by another one, nor by coming back themselves`() = testScope.runTest {
        val manager = startedManager()

        manager.ensureStarted("beside", keepIdentity = false)
        manager.ensureStarted("beside", keepIdentity = false)
        runCurrent()

        assertEquals(TorState.Ready, manager.torState.value)
        verifyStarts(1)
    }

    @Test
    fun `T4f - without a new identity nothing is reported as connected`() = testScope.runTest {
        val manager = managerAfterLastSession(keepIdentity = false)
        every { context.bindService(any(), any<ServiceConnection>(), any<Int>()) } returns false

        assertFalse(manager.awaitReady("next", timeoutMs = 5_000L))

        assertTrue(manager.torState.value is TorState.Error)
        assertRouteIsTor()
    }

    @Test
    fun `T5 - torState transitions to Error when TorService process dies unexpectedly`() {
        val manager = buildManager()
        // Simulate an unexpected :tor process crash via the ServiceConnection callback.
        // onServiceDisconnected is called by Android when the remote process dies; it must
        // set TorState.Error so the UI can surface a retry without waiting indefinitely.
        val name = ComponentName("io.shellify.app", "org.torproject.jni.TorService")
        manager.torServiceConnection.onServiceDisconnected(name)

        val state = manager.torState.value
        assertTrue("Expected TorState.Error but got $state", state is TorState.Error)
    }

    @Test
    fun `T6 - ensureStarted emits TorState Error when TorService cannot be bound`() = testScope.runTest {
        val context = mockk<Context>(relaxed = true) {
            every { bindService(any(), any<ServiceConnection>(), any<Int>()) } returns false
        }
        val manager = TorManager(context, testScope, routing, daemon)

        // Act
        manager.ensureStarted("session")
        testDispatcher.scheduler.advanceUntilIdle()

        // Assert: error is surfaced so the UI can show Retry instead of freezing on Connecting.
        val state = manager.torState.value
        assertTrue("Expected TorState.Error after a refused binding but got $state", state is TorState.Error)
    }

    @Test
    fun `T7 - a session that closes while Gecko is still being put on Tor leaves the daemon running`() = testScope.runTest {
        val gate = CompletableDeferred<Unit>()
        prefs.beforeSet = { gate.await() }
        val manager = startedManager()

        routing.enter(GeckoRoute.Tor) {}
        manager.release(session)
        runCurrent()
        gate.complete(Unit)
        runCurrent()

        assertTrue(manager.isSharedByAllApps.value)
        assertEquals(TorState.Ready, manager.torState.value)
    }

    @Test
    fun `T8 - a session that returns later uses the daemon that is still running`() = testScope.runTest {
        val manager = managerAfterLastSession()

        manager.ensureStarted("next")
        runCurrent()

        assertEquals(TorState.Ready, manager.torState.value)
        verifyStarts(1)
    }

    @Test
    fun `T9 - releasing one session twice does not release another one`() = testScope.runTest {
        val manager = startedManager()
        manager.ensureStarted("other")

        repeat(2) { manager.release(session) }
        runCurrent()

        assertEquals(TorState.Ready, manager.torState.value)
    }

    @Test
    fun `T10 - a daemon that dies while a session is open is started again`() = testScope.runTest {
        val manager = startedManager()

        manager.torServiceConnection.onServiceDisconnected(torProcess)
        assertEquals(TorState.Connecting, manager.torState.value)
        advanceTimeBy(TorManager.RESTART_DELAY_MS + 1)

        verifyStarts(2)
        manager.connect()
    }

    @Test
    fun `T11 - a daemon that ends by itself is started again, once per death`() = testScope.runTest {
        val manager = startedManager()

        manager.onStatus(TorService.STATUS_STOPPING)
        manager.onStatus(TorService.STATUS_OFF)
        advanceTimeBy(TorManager.RESTART_DELAY_MS + 1)

        verifyStarts(2)
    }

    @Test
    fun `T12 - the farewell of the previous daemon is not taken for the death of the new one`() = testScope.runTest {
        val manager = buildManager()
        manager.ensureStarted(session)
        runCurrent()

        manager.onStatus(TorService.STATUS_OFF)
        advanceTimeBy(TorManager.RESTART_DELAY_MS * 10)

        verifyStarts(1)
    }

    @Test
    fun `T13 - restarts are limited, and retry starts over`() = testScope.runTest {
        val manager = startedManager()

        repeat(TorManager.MAX_RESTARTS + 1) {
            manager.torServiceConnection.onServiceDisconnected(torProcess)
            advanceTimeBy(TorManager.RESTART_DELAY_MS * 10)
        }
        assertTrue(manager.torState.value is TorState.Error)
        verifyStarts(1 + TorManager.MAX_RESTARTS)

        manager.retry()
        runCurrent()
        assertEquals(TorState.Connecting, manager.torState.value)
    }

    @Test
    fun `T14 - a daemon that ran for a while gets its restarts back`() = testScope.runTest {
        val manager = startedManager()

        repeat(TorManager.MAX_RESTARTS + 2) {
            manager.torServiceConnection.onServiceDisconnected(torProcess)
            advanceTimeBy(TorManager.RESTART_DELAY_MS * 10)
            manager.connect()
            advanceTimeBy(TorManager.STABLE_AFTER_MS + 1)
        }

        assertEquals(TorState.Ready, manager.torState.value)
    }

    @Test
    fun `T15 - without any session left a daemon that dies is still started again, and giving up keeps the route`() = testScope.runTest {
        val manager = managerAfterLastSession()

        repeat(TorManager.MAX_RESTARTS + 1) {
            manager.torServiceConnection.onServiceDisconnected(torProcess)
            advanceTimeBy(TorManager.RESTART_DELAY_MS * 10)
        }
        assertTrue(manager.torState.value is TorState.Error)
        verifyStarts(1 + TorManager.MAX_RESTARTS)
        assertRouteIsTor()

        manager.retry()
        runCurrent()
        manager.connect()
    }

    @Test
    fun `T16 - awaitReady waits for the circuit and gives up on failure or timeout`() = testScope.runTest {
        val manager = buildManager()
        val first = async { manager.awaitReady(session, timeoutMs = 5_000L) }
        runCurrent()
        assertFalse(first.isCompleted)
        manager.connect()
        assertTrue(first.await())

        manager.forceStop()
        assertFalse(manager.awaitReady(session, timeoutMs = 5_000L))
    }

    @Test
    fun `T17 - forceStop does not give up the route`() = testScope.runTest {
        val manager = managerAfterLastSession()

        manager.forceStop()
        advanceTimeBy(ONE_DAY_MS)

        assertEquals(TorState.Stopped, manager.torState.value)
        assertRouteIsTor()
        verifyStarts(1)
    }

    @Test
    fun `T18 - a restart that is already waiting for the lock does not undo a stop`() {
        val scope = CoroutineScope(Dispatchers.IO)
        val manager = TorManager(context, scope, GeckoRouting(prefs, scope), daemon)
        runBlocking { withTimeout(REAL_TIMEOUT_MS) { manager.awaitReadyAfterStart() } }
        manager.torServiceConnection.onServiceDisconnected(torProcess)

        // Held past the delay, so the restart has woken up and stands in line behind the stop.
        synchronized(manager) {
            Thread.sleep(TorManager.RESTART_DELAY_MS + 500L)
            manager.forceStop()
        }
        Thread.sleep(500L)
        scope.cancel()

        assertEquals(TorState.Stopped, manager.torState.value)
        verifyStarts(1)
    }

    private suspend fun TorManager.awaitReadyAfterStart() {
        val bound = CompletableDeferred<Unit>()
        every { context.bindService(any(), any<ServiceConnection>(), any<Int>()) } answers { bound.complete(Unit) }
        ensureStarted(session)
        bound.await()
        onStatus(TorService.STATUS_STARTING)
        onStatus(TorService.STATUS_ON)
        torState.first { it == TorState.Ready }
    }

    private class FakeDaemon : TorDaemonProcess {
        var port: Int? = 9050
        var onEnd: suspend () -> Boolean = { true }
        var mostAtOnce = 0
        private var ending = 0

        override suspend fun end(): Boolean {
            mostAtOnce = maxOf(mostAtOnce, ++ending)
            return try { onEnd() } finally { ending-- }
        }

        override fun socksPort(): Int? = port
    }

    private companion object {
        const val REAL_TIMEOUT_MS = 5_000L
        const val ONE_DAY_MS = 86_400_000L
        const val ENDING_MS = 400L
        const val SOCKS_PORT = "network.proxy.socks_port"
    }
}
