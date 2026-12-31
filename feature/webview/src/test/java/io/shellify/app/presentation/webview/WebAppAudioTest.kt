package io.shellify.app.presentation.webview

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import io.shellify.app.core.audio.AudioCommand
import io.shellify.app.core.audio.AudioStatus
import io.shellify.app.core.audio.PageAudio
import io.shellify.app.core.engine.BrowserEngine
import io.shellify.app.domain.model.LockType
import io.shellify.app.domain.model.WebApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebAppAudioTest {

    private val engine = mockk<BrowserEngine>(relaxed = true)
    private val controller = mockk<BackgroundAudioController>(relaxed = true)
    private val app = WebApp(id = 5, name = "Radio", url = "https://radio.test", isolationId = "iso", backgroundAudioEnabled = true)
    private var requests = 0
    private val audio = WebAppAudio(engine, controller, appId = 5, app, sessionIsolationId = "cat_1") { requests++ }
    private val playing = PageAudio(AudioStatus.PLAYING)

    @Test
    fun `sound is reported until the web app closes`() {
        audio.onAudioChanged(playing)
        audio.close()
        audio.onAudioChanged(playing)
        verify(exactly = 1) { controller.onAudioChanged(audio, playing) }
        verify(exactly = 1) { controller.stop(audio) }
    }

    @Test
    fun `only a private app that plays asks for notifications, also when it became private later`() {
        audio.onAudioChanged(playing)
        assertEquals(0, requests)

        audio.onAppChanged(app.copy(alwaysIncognito = true))
        audio.onAudioChanged(PageAudio(AudioStatus.PAUSED))
        assertEquals(0, requests)

        audio.onAudioChanged(playing)
        assertEquals(1, requests)

        audio.close()
        audio.onAudioChanged(playing)
        assertEquals(1, requests)
    }

    @Test
    fun `switching the option off stops the sound before the engine forgets it`() {
        val off = app.copy(backgroundAudioEnabled = false)
        audio.onAppChanged(off)
        verifyOrder {
            controller.stop(audio)
            engine.applyBackgroundAudio(off)
        }
        verify(exactly = 0) { engine.loadUrl(any()) }
    }

    @Test
    fun `the page gets the stop command before it is closed or no longer listened to`() {
        val interruptions = mockk<AudioInterruptions>(relaxed = true) { every { onPlaying(any()) } returns true }
        val real = BackgroundAudioController(mockk(relaxed = true), startService = { true }) { _, _ -> interruptions }
        fun play() = WebAppAudio(engine, real, appId = 5, app, sessionIsolationId = "iso") {}.also { it.onAudioChanged(playing) }

        val off = app.copy(backgroundAudioEnabled = false)
        play().onAppChanged(off)
        verifyOrder {
            engine.controlAudio(AudioCommand.STOP)
            engine.applyBackgroundAudio(off)
        }
        play().close()
        verify(exactly = 2) { engine.controlAudio(AudioCommand.STOP) }
        assertNull(real.session.value)
    }

    @Test
    fun `a new lock reaches the notification`() {
        val locked = app.copy(lockType = LockType.SYSTEM)
        audio.onAppChanged(locked)
        assertEquals(locked, audio.app)
        verify { controller.onAppChanged(audio) }
        verify(exactly = 0) { controller.stop(any()) }
    }

    @Test
    fun `a deleted app falls silent, popups included, whatever its option was`() {
        every { engine.closeTopPopup() } returnsMany listOf(true, true, false)
        assertFalse(audio.isAppDeleted)
        audio.onAppChanged(null)
        assertTrue(audio.isAppDeleted)
        verify { controller.stop(audio) }
        verify(exactly = 3) { engine.closeTopPopup() }
        verify { engine.loadUrl("about:blank") }
    }

    @Test
    fun `a closed page is left alone, whatever happens to its app`() {
        audio.close()
        audio.onAppChanged(app.copy(backgroundAudioEnabled = false))
        audio.onAppChanged(null)
        verify(exactly = 0) { engine.applyBackgroundAudio(any()) }
        verify(exactly = 0) { engine.loadUrl(any()) }
    }

    @Test
    fun `uses the partition of its session and the one of the app`() {
        assertTrue(audio.usesPartition("cat_1"))
        assertTrue(audio.usesPartition("iso"))
        assertFalse(audio.usesPartition("cat_2"))
    }
}
