package io.shellify.app

import android.app.Activity
import android.app.Application
import android.content.Intent
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.shellify.app.core.engine.GeckoInstallState
import io.shellify.app.presentation.MainActivity
import io.shellify.app.presentation.webview.WebViewActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ProcessRestarterTest {

    private val dispatcher = StandardTestDispatcher()
    private val lifecycle = slot<Application.ActivityLifecycleCallbacks>()
    private val installState = MutableStateFlow<GeckoInstallState>(GeckoInstallState.NotInstalled)
    private val app = mockk<ShellifyApplication>(relaxed = true) {
        every { registerActivityLifecycleCallbacks(capture(lifecycle)) } returns Unit
        every { packageName } returns "io.shellify.app"
        every { downloads.isIdle } returns true
        every { backupManager.isIdle } returns true
        every { torExit.isExiting } returns false
        every { geckoEngineManager.installState } returns installState
    }
    private val web = webActivity()
    private val target = Intent("target")
    private var kills = 0
    private var busyMessages = 0

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun webActivity() = mockk<WebViewActivity>(relaxed = true) { every { packageName } returns "io.shellify.app" }

    private fun TestScope.restarter() = ProcessRestarter(app, this, showBusy = { busyMessages++ }) { kills++ }.also { open(web) }

    private fun open(activity: Activity) {
        lifecycle.captured.onActivityCreated(activity, null)
        lifecycle.captured.onActivityStarted(activity)
    }

    @Test
    fun `a restart is unnoticed while nothing else is going on`() = runTest(dispatcher) {
        assertTrue(restarter().isUnnoticed(web))
    }

    @Test
    fun `another open web app makes a restart noticed until it is closed`() = runTest(dispatcher) {
        val restarter = restarter()
        val other = webActivity()
        open(other)
        assertFalse(restarter.isUnnoticed(web))
        lifecycle.captured.onActivityDestroyed(other)
        assertTrue(restarter.isUnnoticed(web))
    }

    @Test
    fun `work in progress makes a restart noticed`() = runTest(dispatcher) {
        val restarter = restarter()
        every { app.downloads.isIdle } returns false
        assertFalse(restarter.isUnnoticed(web))
        every { app.downloads.isIdle } returns true
        every { app.backupManager.isIdle } returns false
        assertFalse(restarter.isUnnoticed(web))
        every { app.backupManager.isIdle } returns true
        installState.value = GeckoInstallState.Installing
        assertFalse(restarter.isUnnoticed(web))
    }

    @Test
    fun `the app is handed over before the process ends, once`() = runTest(dispatcher) {
        val restarter = restarter()
        restarter.restart(web, target)
        restarter.restart(web, target)
        advanceUntilIdle()
        verify(exactly = 1) { web.startActivity(any()) }
        verify(exactly = 0) { web.finish() }
        assertEquals(1, kills)
    }

    @Test
    fun `other web apps are closed, and a running backup is finished first`() = runTest(dispatcher) {
        val backup = CompletableDeferred<Unit>()
        coEvery { app.backupManager.awaitIdle() } coAnswers { backup.await() }
        val other = webActivity()
        every { other.finishAndRemoveTask() } answers {
            lifecycle.captured.onActivityStopped(other)
            lifecycle.captured.onActivityDestroyed(other)
        }
        val restarter = restarter()
        open(other)
        restarter.restart(web, target)
        restarter.restart(web, target)
        advanceTimeBy(20_000)
        verify(exactly = 0) { other.finishAndRemoveTask() }
        // The background service is still needed: the restart may be given up.
        verify(exactly = 0) { app.stopService(any()) }
        assertFalse(restarter.isRestarting)
        assertEquals(0, kills)

        backup.complete(Unit)
        advanceUntilIdle()
        verify(exactly = 1) { other.finishAndRemoveTask() }
        assertEquals(1, kills)
        assertEquals(0, busyMessages)
    }

    @Test
    fun `a backup that does not end is not cut off, and the restart can be asked for again`() = runTest(dispatcher) {
        coEvery { app.backupManager.awaitIdle() } coAnswers { awaitCancellation() }
        val restarter = restarter()
        restarter.restart(web, target)
        advanceUntilIdle()
        assertEquals(1, busyMessages)
        assertFalse(restarter.isRestarting)
        verify(exactly = 0) { app.stopService(any()) }
        verify(exactly = 0) { web.startActivity(any()) }
        assertEquals(0, kills)

        coEvery { app.backupManager.awaitIdle() } returns Unit
        restarter.restart(web, target)
        advanceUntilIdle()
        assertEquals(1, kills)
    }

    @Test
    fun `the background service is told to stay away before it is stopped`() = runTest(dispatcher) {
        val restarter = restarter()
        val states = mutableListOf<Boolean>()
        every { app.stopService(any()) } answers { states += restarter.isRestarting; true }
        restarter.restart(web, target)
        advanceUntilIdle()
        assertEquals(listOf(true), states)
    }

    @Test
    fun `the screen below gets the time to save its state`() = runTest(dispatcher) {
        val main = mockk<MainActivity>(relaxed = true)
        val restarter = restarter()
        open(main)
        restarter.restart(web, target)
        dispatcher.scheduler.advanceTimeBy(500)
        verify(exactly = 0) { web.startActivity(any()) }
        lifecycle.captured.onActivityStopped(main)
        dispatcher.scheduler.runCurrent()
        verify(exactly = 1) { web.startActivity(any()) }
        advanceUntilIdle()
        assertEquals(1, kills)
    }

    @Test
    fun `the process ends although nothing answers`() = runTest(dispatcher) {
        coEvery { app.awaitDatabaseWrites() } coAnswers { awaitCancellation() }
        coEvery { app.torManager.stopAndAwait() } coAnswers { awaitCancellation() }
        coEvery { app.geckoEngineManager.shutdown() } throws IllegalStateException()
        restarter().restart(web, target)
        advanceUntilIdle()
        assertEquals(1, kills)
    }
}
