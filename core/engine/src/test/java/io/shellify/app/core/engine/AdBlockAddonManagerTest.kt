package io.shellify.app.core.engine

import io.shellify.app.core.engine.AdBlockAddon.UBLOCK_ORIGIN
import io.shellify.app.core.engine.AdBlockAddonState.Failure
import io.shellify.app.core.engine.AdBlockAddonState.Work
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AdBlockAddonManagerTest {

    private class FakeRecord(
        override var choice: AdBlockAddon? = null,
        override var installed: Map<AdBlockAddon, String> = emptyMap(),
        override var unfinished: AdBlockAddon? = null,
        override var missing: AdBlockAddon? = null,
    ) : AdBlockAddonRecord {
        var profile: Set<AdBlockAddon> = emptySet()
        override fun inProfile() = profile
    }

    private class FakeStore : AdBlockAddonStore {
        override var isAccepted: () -> Boolean = { true }
        val addons = mutableMapOf<AdBlockAddon, InstalledAddon>()
        val changes = mutableListOf<Pair<AdBlockAddon, Boolean>>()
        var gate: CompletableDeferred<Unit>? = null
        var installGate: CompletableDeferred<Unit>? = null
        var failure: Exception? = null
        var installFailure: Exception? = null
        var newer: InstalledAddon? = null
        var isStuck = false
        var maxOn = 0

        val on get() = addons.filterValues { it.isEnabled }.keys

        private suspend fun pass() {
            gate?.await()
            failure?.let { throw it }
        }

        private fun put(addon: AdBlockAddon, value: InstalledAddon): InstalledAddon {
            addons[addon] = value
            maxOn = maxOf(maxOn, on.size)
            return value
        }

        override suspend fun list() = addons.toMap()

        override suspend fun install(addon: AdBlockAddon): InstalledAddon {
            pass()
            check(isAccepted())
            installGate?.await()
            installFailure?.let { throw it }
            return put(addon, InstalledAddon("1.0", true))
        }

        override fun cancelInstall() {
            installGate?.completeExceptionally(IllegalStateException("cancelled"))
        }

        override suspend fun update(addon: AdBlockAddon): InstalledAddon? {
            pass()
            return newer?.let { put(addon, it) }
        }

        override suspend fun setEnabled(addon: AdBlockAddon, isEnabled: Boolean): InstalledAddon {
            pass()
            changes += addon to isEnabled
            return if (isStuck) addons.getValue(addon) else put(addon, addons.getValue(addon).copy(isEnabled = isEnabled))
        }

        override suspend fun remove(addon: AdBlockAddon) {
            pass()
            addons -= addon
        }
    }

    private val record = FakeRecord()
    private val store = FakeStore()

    private fun TestScope.manager() = AdBlockAddonManager(store, record, CoroutineScope(StandardTestDispatcher(testScheduler)))

    private fun installed(addon: AdBlockAddon = UBLOCK_ORIGIN, isEnabled: Boolean = true, isChosen: Boolean = true) {
        record.installed += addon to "1.0"
        if (isChosen) record.choice = addon
        store.addons[addon] = InstalledAddon("1.0", isEnabled)
    }

    @Test
    fun `without an add-on a page loads at once and Gecko is not asked`() = runTest {
        val manager = manager()
        var loads = 0
        manager.follow(false)
        manager.whenSettled { loads++ }
        assertEquals(1, loads)
        assertTrue(store.changes.isEmpty())
        assertNull(manager.state.value.choice)
    }

    @Test
    fun `choosing a missing add-on installs it, and it follows the app in front`() = runTest {
        val manager = manager()
        manager.follow(false)
        manager.choose(UBLOCK_ORIGIN)
        assertEquals(Work(UBLOCK_ORIGIN, AdBlockTask.INSTALL), manager.state.value.work)
        assertNull("not in use before it is installed", manager.state.value.choice)
        advanceUntilIdle()
        assertEquals(AdBlockAddonState(UBLOCK_ORIGIN, mapOf(UBLOCK_ORIGIN to "1.0")), manager.state.value)
        assertEquals(UBLOCK_ORIGIN, record.choice)
        assertNull(record.unfinished)
        assertTrue(store.on.isEmpty())
    }

    @Test
    fun `a failed installation keeps the ad blocker from before`() = runTest {
        store.installFailure = AdBlockAddonException(AdBlockFailure.NETWORK)
        val manager = manager()
        manager.choose(UBLOCK_ORIGIN)
        advanceUntilIdle()
        assertEquals(Failure(UBLOCK_ORIGIN, AdBlockFailure.NETWORK), manager.state.value.failure)
        assertNull(manager.state.value.choice)

        store.installFailure = null
        manager.choose(UBLOCK_ORIGIN)
        advanceUntilIdle()
        assertNull(manager.state.value.failure)
        assertEquals(setOf(UBLOCK_ORIGIN), store.on)
    }

    @Test
    fun `a cancelled installation keeps the ad blocker from before and is not a failure`() = runTest {
        val manager = manager()
        store.installGate = CompletableDeferred()
        manager.choose(UBLOCK_ORIGIN)
        runCurrent()
        manager.cancelInstall()
        advanceUntilIdle()
        assertEquals(AdBlockAddonState(), manager.state.value)
        assertTrue(store.on.isEmpty())
    }

    @Test
    fun `an installation cancelled before its download began does not start`() = runTest {
        val manager = manager()
        store.gate = CompletableDeferred()
        manager.choose(UBLOCK_ORIGIN)
        runCurrent()
        manager.cancelInstall()
        store.gate?.complete(Unit)
        advanceUntilIdle()
        assertEquals(AdBlockAddonState(), manager.state.value)
        assertTrue(store.addons.isEmpty())

        store.gate = null
        manager.choose(UBLOCK_ORIGIN)
        advanceUntilIdle()
        assertEquals(UBLOCK_ORIGIN, manager.state.value.choice)
    }

    @Test
    fun `an installation cut off by the end of the process is reported`() = runTest {
        record.unfinished = UBLOCK_ORIGIN
        assertEquals(Failure(UBLOCK_ORIGIN, AdBlockFailure.INTERRUPTED), manager().state.value.failure)
    }

    @Test
    fun `an add-on left on by a cut-off installation is turned off and shown as installed`() = runTest {
        record.unfinished = UBLOCK_ORIGIN
        store.addons[UBLOCK_ORIGIN] = InstalledAddon("2.0", true)
        val manager = manager()
        manager.follow(true)
        advanceUntilIdle()
        assertTrue(store.on.isEmpty())
        assertEquals(mapOf(UBLOCK_ORIGIN to "2.0"), manager.state.value.installed)
        assertNull(record.unfinished)
    }

    @Test
    fun `the first page waits for the state of its app`() = runTest {
        installed()
        val manager = manager()
        store.gate = CompletableDeferred()
        var loads = 0
        manager.follow(false)
        manager.whenSettled { loads++ }
        runCurrent()
        assertEquals(0, loads)

        store.gate!!.complete(Unit)
        runCurrent()
        assertEquals(1, loads)
        assertTrue(store.on.isEmpty())
    }

    @Test
    fun `a page loads after the timeout when Gecko does not answer`() = runTest {
        installed()
        val manager = manager()
        store.gate = CompletableDeferred()
        var loads = 0
        manager.follow(false)
        manager.whenSettled { loads++ }
        advanceTimeBy(AdBlockAddonManager.MAX_WAIT_MS - 1)
        assertEquals(0, loads)
        advanceTimeBy(2)
        assertEquals(1, loads)
    }

    @Test
    fun `a page loads when Gecko fails`() = runTest {
        installed()
        val manager = manager()
        store.failure = IllegalStateException("broken")
        var loads = 0
        manager.follow(false)
        manager.whenSettled { loads++ }
        runCurrent()
        assertEquals(1, loads)
    }

    @Test
    fun `after quick switching the last app in front decides`() = runTest {
        for (last in listOf(true, false)) {
            installed()
            val manager = manager()
            val gate = CompletableDeferred<Unit>()
            store.gate = gate
            repeat(5) { manager.follow(it % 2 == 0) }
            manager.follow(!last)
            manager.follow(last)
            gate.complete(Unit)
            advanceUntilIdle()
            assertEquals(last, UBLOCK_ORIGIN in store.on)
        }
    }

    @Test
    fun `the state is not set again when it is right`() = runTest {
        installed()
        val manager = manager()
        repeat(3) { manager.follow(true) }
        advanceUntilIdle()
        assertTrue(store.changes.isEmpty())
    }

    @Test
    fun `an update reports a new version or that there is none`() = runTest {
        installed()
        val manager = manager()
        manager.update(UBLOCK_ORIGIN)
        advanceUntilIdle()
        assertEquals(UBLOCK_ORIGIN, manager.state.value.nothingNewer)

        store.newer = InstalledAddon("1.1", true)
        manager.update(UBLOCK_ORIGIN)
        advanceUntilIdle()
        assertEquals("1.1", manager.state.value.installed[UBLOCK_ORIGIN])
        assertEquals("1.1", record.installed[UBLOCK_ORIGIN])
        assertNull(manager.state.value.nothingNewer)
    }

    @Test
    fun `a refused update keeps the installed version running and says so`() = runTest {
        installed()
        val manager = manager()
        store.failure = AdBlockAddonException(AdBlockFailure.NEW_PERMISSIONS)
        manager.update(UBLOCK_ORIGIN)
        advanceUntilIdle()
        store.failure = null
        manager.follow(true)
        advanceUntilIdle()
        assertEquals(Failure(UBLOCK_ORIGIN, AdBlockFailure.NEW_PERMISSIONS), manager.state.value.failure)
        assertEquals("1.0", manager.state.value.installed[UBLOCK_ORIGIN])
        assertEquals(setOf(UBLOCK_ORIGIN), store.on)
    }

    @Test
    fun `removing the one in use goes back to the built-in ad blocker`() = runTest {
        installed()
        val manager = manager()
        manager.remove(UBLOCK_ORIGIN)
        advanceUntilIdle()
        assertEquals(AdBlockAddonState(), manager.state.value)
        assertNull(record.choice)
        assertTrue(store.on.isEmpty())
    }

    @Test
    fun `an add-on that Gecko keeps off is not shown as working`() = runTest {
        installed(isEnabled = false)
        store.isStuck = true
        val manager = manager()
        manager.follow(true)
        advanceUntilIdle()
        assertEquals(Failure(UBLOCK_ORIGIN, AdBlockFailure.INCOMPATIBLE), manager.state.value.failure)
    }

    @Test
    fun `an add-on that Gecko has lost is not in use any more`() = runTest {
        installed()
        store.addons.clear()
        val manager = manager()
        manager.follow(true)
        advanceUntilIdle()
        assertEquals(AdBlockAddonState(), manager.state.value)
        assertFalse(manager.hasAddons)
    }

    @Test
    fun `Tor turns everything off and keeps it off`() = runTest {
        installed(isChosen = false)
        val manager = manager()
        assertTrue(manager.onLeavingDirect())
        assertTrue(store.on.isEmpty())

        manager.follow(true)
        manager.choose(UBLOCK_ORIGIN)
        advanceUntilIdle()
        assertTrue(store.on.isEmpty())
        assertTrue(manager.state.value.isPausedByRoute)
        assertEquals("used after the next start", UBLOCK_ORIGIN, record.choice)
    }

    @Test
    fun `Tor is refused when the add-on stays on`() = runTest {
        installed()
        store.isStuck = true
        assertFalse(manager().onLeavingDirect())
    }

    @Test
    fun `Tor is refused when Gecko does not answer`() = runTest {
        installed()
        store.gate = CompletableDeferred()
        assertFalse(manager().onLeavingDirect())
    }

    @Test
    fun `Tor waits for the end of a running update`() = runTest {
        installed(isEnabled = false)
        val manager = manager()
        val gate = CompletableDeferred<Unit>()
        store.gate = gate
        manager.update(UBLOCK_ORIGIN)
        runCurrent()
        val entering = async { manager.onLeavingDirect() }
        runCurrent()
        assertFalse(entering.isCompleted)
        assertFalse(store.isAccepted())

        gate.completeExceptionally(IllegalStateException("cancelled"))
        store.gate = null
        assertTrue(entering.await())
    }

    @Test
    fun `under Tor nothing is downloaded, and removal still works`() = runTest {
        installed()
        val manager = manager()
        manager.onLeavingDirect()
        manager.update(UBLOCK_ORIGIN)
        assertEquals(Failure(UBLOCK_ORIGIN, AdBlockFailure.ROUTE_ACTIVE), manager.state.value.failure)
        manager.remove(UBLOCK_ORIGIN)
        advanceUntilIdle()
        manager.choose(UBLOCK_ORIGIN)
        assertEquals(Failure(UBLOCK_ORIGIN, AdBlockFailure.ROUTE_ACTIVE), manager.state.value.failure)
        assertTrue(store.addons.isEmpty())
    }

    @Test
    fun `it returns when the Tor route was refused`() = runTest {
        installed()
        val manager = manager()
        manager.onLeavingDirect()
        manager.onStayingDirect()
        advanceUntilIdle()
        assertEquals(setOf(UBLOCK_ORIGIN), store.on)
        assertFalse(manager.state.value.isPausedByRoute)
    }

    @Test
    fun `the record follows the files in Gecko's profile`() = runTest {
        installed()
        manager().run {
            checkProfile()
            assertEquals("the profile was deleted", AdBlockAddonState(), state.value)
            assertFalse(hasAddons)
        }

        record.profile = setOf(UBLOCK_ORIGIN)
        val manager = manager()
        manager.checkProfile()
        assertTrue("an add-on without a record is not overlooked", manager.hasAddons)
        assertTrue(manager.onLeavingDirect())
        assertTrue(store.on.isEmpty())
    }

    @Test
    fun `a restored choice is used when the add-on is installed`() = runTest {
        installed(isEnabled = false, isChosen = false)
        record.profile = setOf(UBLOCK_ORIGIN)
        val manager = manager()
        manager.restore(UBLOCK_ORIGIN)
        assertEquals(UBLOCK_ORIGIN, manager.state.value.choice)
        assertTrue("Gecko is not asked yet", store.changes.isEmpty())
        manager.follow(true)
        advanceUntilIdle()
        assertEquals(setOf(UBLOCK_ORIGIN), store.on)

        manager.restore(null)
        manager.follow(true)
        advanceUntilIdle()
        assertTrue(store.on.isEmpty())
    }

    @Test
    fun `a restored choice without the add-on is shown as missing and not downloaded`() = runTest {
        val manager = manager()
        manager.restore(UBLOCK_ORIGIN)
        manager.follow(true)
        advanceUntilIdle()
        val missing = AdBlockAddonState(failure = Failure(UBLOCK_ORIGIN, AdBlockFailure.NOT_RESTORED))
        assertEquals(missing, manager.state.value)
        assertTrue(store.addons.isEmpty())
        assertEquals("also after a restart", missing, manager().state.value)
        assertEquals("and in the next backup", UBLOCK_ORIGIN, manager.savedChoice)

        manager.choose(null)
        assertEquals(AdBlockAddonState(), manager().state.value)
    }
}
