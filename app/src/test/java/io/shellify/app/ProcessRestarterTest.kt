package io.shellify.app

import android.app.Activity
import android.app.Application
import android.content.Intent
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.mockk.verifyOrder
import io.shellify.app.core.audio.AudioCommand
import io.shellify.app.core.audio.AudioStatus
import io.shellify.app.core.audio.PageAudio
import io.shellify.app.core.engine.GeckoInstallState
import io.shellify.app.presentation.MainActivity
import io.shellify.app.presentation.webview.AudioSession
import io.shellify.app.presentation.webview.BackgroundAudioService
import io.shellify.app.presentation.webview.WebViewActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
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
    private val audio = MutableStateFlow<AudioSession?>(null)
    private val app = mockk<ShellifyApplication>(relaxed = true) {
        every { registerActivityLifecycleCallbacks(capture(lifecycle)) } returns Unit
        every { packageName } returns "io.shellify.app"
        every { downloads.isIdle } returns true
        every { backupManager.isIdle } returns true
        every { torExit.isExiting } returns false
        every { geckoEngineManager.installState } returns installState
        every { backgroundAudio.session } returns audio
        every { backgroundAudio.control(AudioCommand.STOP) } answers { audio.value = null }
    }
    private val web = webActivity()
    private val target = Intent("target")
    private var kills = 0

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun webActivity() = mockk<WebViewActivity>(relaxed = true) { every { packageName } returns "io.shellify.app" }

    private fun TestScope.restarter() = ProcessRestarter(app, this) { kills++ }.also { open(web) }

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
    fun `background audio makes a restart noticed until it ends, also while it is paused`() = runTest(dispatcher) {
        val restarter = restarter()
        listOf(AudioStatus.PLAYING, AudioStatus.PAUSED).forEach {
            audio.value = session(it)
            assertFalse("$it", restarter.isUnnoticed(web))
        }
        audio.value = null
        assertTrue(restarter.isUnnoticed(web))
    }

    @Test
    fun `a requested restart ends background audio, but not before a running backup is finished`() = runTest(dispatcher) {
        val backup = CompletableDeferred<Unit>()
        coEvery { app.backupManager.awaitIdle() } coAnswers { backup.await() }
        val radio = webActivity()
        every { radio.finishAndRemoveTask() } answers {
            lifecycle.captured.onActivityStopped(radio)
            lifecycle.captured.onActivityDestroyed(radio)
        }
        val restarter = restarter()
        open(radio)
        audio.value = session(AudioStatus.PLAYING)
        restarter.restart(web, target)
        advanceUntilIdle()
        assertTrue(audio.value?.isPlaying == true)

        backup.complete(Unit)
        advanceUntilIdle()
        verifyOrder {
            app.backgroundAudio.control(AudioCommand.STOP)
            app.stopService(match { it.component?.className == BackgroundAudioService::class.java.name })
            radio.finishAndRemoveTask()
            web.startActivity(any())
        }
        assertEquals(1, kills)
    }

    private fun session(status: AudioStatus) =
        AudioSession(appId = 7, isPrivate = false, appName = "Radio", iconPath = null, audio = PageAudio(status))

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
        advanceUntilIdle()
        verify(exactly = 0) { other.finishAndRemoveTask() }
        assertEquals(0, kills)

        backup.complete(Unit)
        advanceUntilIdle()
        verify(exactly = 1) { other.finishAndRemoveTask() }
        assertEquals(1, kills)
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
