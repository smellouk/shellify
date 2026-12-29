package io.shellify.app.presentation.webview

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.shellify.app.core.engine.TorManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TorExitTest {

    private val isOnTor = MutableStateFlow(true)
    private var hasTorSession = false
    private val host = FakeHost()
    private val torManager = mockk<TorManager> {
        every { isSharedByAllApps } returns isOnTor
        every { hasOpenSessions } answers { hasTorSession }
        coEvery { stopAndAwait() } answers {
            host.steps += "stopTor"
            host.onTorStopped()
        }
        every { retry() } answers { host.steps += "restartTor" }
    }

    private fun TestScope.torExit() = TorExit(torManager, host, this)

    @Test
    fun `the process ends when Shellify was closed and no Tor app is left`() = runTest {
        torExit().exitIfUnused()
        advanceUntilIdle()

        assertEquals(listOf("activitiesClosed", "work", "saved", "stopTor", "gecko", "kill"), host.steps)
    }

    @Test
    fun `the process stays when it was never on Tor`() = runTest {
        isOnTor.value = false

        torExit().exitIfUnused()
        advanceUntilIdle()

        assertFalse("kill" in host.steps)
    }

    @Test
    fun `the process stays while a Tor app runs in the background`() = runTest {
        hasTorSession = true

        torExit().exitIfUnused()
        advanceUntilIdle()

        assertFalse("kill" in host.steps)
    }

    @Test
    fun `the process stays while Shellify is still in the recent apps`() = runTest {
        host.hasTasks = true

        torExit().exitIfUnused()
        advanceUntilIdle()

        assertFalse("kill" in host.steps)
    }

    @Test
    fun `a Tor app that is still closing does not keep the process alive`() = runTest {
        hasTorSession = true
        host.onActivitiesClosed = { hasTorSession = false }

        torExit().exitIfUnused()
        advanceUntilIdle()

        assertTrue("kill" in host.steps)
    }

    @Test
    fun `the process stays when the user comes back while a backup is finishing`() = runTest {
        host.work = CompletableDeferred()
        val exit = torExit()

        exit.exitIfUnused()
        advanceUntilIdle()
        host.hasTasks = true
        host.work.complete(Unit)
        advanceUntilIdle()

        assertFalse("kill" in host.steps)
        assertFalse(exit.isExiting)
    }

    @Test
    fun `on request the process ends although a Tor app is open, but only after a running backup`() = runTest {
        hasTorSession = true
        host.hasTasks = true
        host.work = CompletableDeferred()

        torExit().exitNow { host.steps += "stopService" }
        advanceUntilIdle()
        assertEquals(emptyList<String>(), host.steps)

        host.work.complete(Unit)
        advanceUntilIdle()
        assertEquals(
            listOf("work", "closeTasks", "activitiesClosed", "saved", "stopTor", "stopService", "gecko", "kill"),
            host.steps,
        )
    }

    @Test
    fun `the process ends even if saving fails and Gecko hangs`() = runTest {
        host.onSaved = { error("disk full") }
        host.onQuitGecko = { awaitCancellation() }

        torExit().exitIfUnused()
        advanceUntilIdle()

        assertEquals("kill", host.steps.last())
    }

    @Test
    fun `the process stays when the user comes back while data is being saved`() = runTest {
        host.onSaved = { host.hasTasks = true }
        val exit = torExit()

        exit.exitIfUnused()
        advanceUntilIdle()

        assertEquals(listOf("activitiesClosed", "work", "saved"), host.steps)
        assertFalse(exit.isExiting)
    }

    @Test
    fun `the process stays and Tor starts again when the user comes back while Tor is stopping`() = runTest {
        host.onTorStopped = { host.hasTasks = true }
        val exit = torExit()

        exit.exitIfUnused()
        advanceUntilIdle()

        assertEquals(listOf("activitiesClosed", "work", "saved", "stopTor", "restartTor"), host.steps)
        assertFalse(exit.isExiting)
    }

    @Test
    fun `an app opened after the request keeps the process, but not the background notifications`() = runTest {
        host.hasTasks = true
        host.onSaved = { host.hasTasks = true }
        val exit = torExit()

        exit.exitNow { host.steps += "stopService" }
        advanceUntilIdle()

        assertEquals(listOf("work", "closeTasks", "activitiesClosed", "saved", "stopService"), host.steps)
        assertFalse(exit.isExiting)

        host.onSaved = {}
        exit.exitNow {}
        advanceUntilIdle()
        assertEquals("kill", host.steps.last())
    }

    @Test
    fun `an app opened while the exit waits for a backup is not closed`() = runTest {
        host.hasTasks = true
        host.work = CompletableDeferred()
        val exit = torExit()

        exit.exitNow { host.steps += "stopService" }
        advanceUntilIdle()
        host.hasNewTask = true
        host.work.complete(Unit)
        advanceUntilIdle()

        assertTrue(host.hasOpenTasks())
        assertEquals(listOf("work", "closeTasks", "activitiesClosed", "saved", "stopService"), host.steps)
        assertFalse(exit.isExiting)
    }

    @Test
    fun `a second request changes nothing`() = runTest {
        val exit = torExit()

        exit.exitNow {}
        exit.exitNow {}
        exit.exitIfUnused()
        advanceUntilIdle()

        assertEquals(1, host.steps.count { it == "kill" })
    }

    private class FakeHost : TorExit.Host {
        val steps = mutableListOf<String>()
        var hasTasks = false
        var hasNewTask = false
        private var hasSelectedTasks = false
        var work = CompletableDeferred(Unit)
        var onActivitiesClosed: () -> Unit = {}
        var onSaved: () -> Unit = {}
        var onTorStopped: () -> Unit = {}
        var onQuitGecko: suspend () -> Unit = {}

        override fun hasOpenTasks() = hasTasks || hasNewTask

        override fun selectTasksToClose() {
            hasSelectedTasks = hasTasks
        }

        override fun closeTasks() {
            steps += "closeTasks"
            if (hasSelectedTasks) hasTasks = false
        }

        override suspend fun awaitActivitiesClosed() {
            steps += "activitiesClosed"
            onActivitiesClosed()
        }

        override suspend fun awaitWork() {
            work.await()
            steps += "work"
        }

        override suspend fun awaitSaved() {
            steps += "saved"
            onSaved()
        }

        override suspend fun quitGecko() {
            steps += "gecko"
            onQuitGecko()
        }

        override fun killProcess() {
            steps += "kill"
        }
    }
}
