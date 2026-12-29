package io.shellify.app

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.shellify.app.core.engine.GeckoInstallState
import io.shellify.app.core.engine.TorManager
import io.shellify.app.presentation.webview.TorExit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

/** Stopping Tor from the notification while a backup is running, which leaves the user time to open an app. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TorExitHostTest {

    private val openTasks = mutableListOf<Int>()
    private val backup = CompletableDeferred<Unit>()
    private val lifecycle = slot<Application.ActivityLifecycleCallbacks>()
    private var isKilled = false
    private var isTorStopped = false

    private val app = mockk<ShellifyApplication>(relaxed = true) {
        every { registerActivityLifecycleCallbacks(capture(lifecycle)) } returns Unit
        every { getSystemService(ActivityManager::class.java) } returns mockk {
            every { appTasks } answers { openTasks.map(::task) }
        }
        coEvery { backupManager.awaitIdle() } coAnswers { backup.await() }
        every { downloads.isIdle } returns true
        every { geckoEngineManager.installState } returns MutableStateFlow(GeckoInstallState.NotInstalled)
    }
    private val torManager = mockk<TorManager> {
        every { isSharedByAllApps } returns MutableStateFlow(true)
        every { hasOpenSessions } returns false
        coEvery { stopAndAwait() } answers { isTorStopped = true }
    }

    private fun TestScope.torExit(): TorExit {
        val realHost = TorExitHost(app)
        val host = object : TorExit.Host by realHost {
            override suspend fun quitGecko() = Unit

            override fun killProcess() {
                isKilled = true
            }
        }
        return TorExit(torManager, host, this)
    }

    @Test
    fun `everything closes and the process ends when nothing is opened`() = runTest {
        openTasks += listOf(1, 2)

        torExit().exitNow {}
        advanceUntilIdle()
        assertEquals(listOf(1, 2), openTasks)

        backup.complete(Unit)
        advanceUntilIdle()

        assertEquals(emptyList<Int>(), openTasks)
        assertTrue(isKilled)
    }

    @Test
    fun `a task opened after the request survives and the process stays on Tor`() = runTest {
        openTasks += 1
        val exit = torExit()

        exit.exitNow {}
        openTasks += 2
        start(taskId = 2)
        backup.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf(2), openTasks)
        assertStaysOnTor(exit)
    }

    @Test
    fun `a task the user returns to after the request survives and the process stays on Tor`() = runTest {
        openTasks += listOf(1, 2)
        val exit = torExit()

        exit.exitNow {}
        start(taskId = 1)
        backup.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf(1), openTasks)
        assertStaysOnTor(exit)
    }

    private fun assertStaysOnTor(exit: TorExit) {
        assertFalse(isKilled)
        assertFalse(isTorStopped)
        assertFalse(exit.isExiting)
    }

    private fun start(taskId: Int) {
        val activity = mockk<Activity> { every { this@mockk.taskId } returns taskId }
        lifecycle.captured.onActivityStarted(activity)
    }

    @Suppress("DEPRECATION")
    private fun task(id: Int) = mockk<ActivityManager.AppTask> {
        every { taskInfo } returns ActivityManager.RecentTaskInfo().apply { persistentId = id }
        every { finishAndRemoveTask() } answers { openTasks -= id }
    }
}
