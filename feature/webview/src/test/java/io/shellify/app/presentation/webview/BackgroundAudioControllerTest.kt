package io.shellify.app.presentation.webview

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.shellify.app.core.audio.AudioCommand
import io.shellify.app.core.audio.AudioStatus
import io.shellify.app.core.audio.PageAudio
import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.IconSource
import io.shellify.app.domain.model.LockType
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.model.WebApp
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BackgroundAudioControllerTest {

    private class Host(
        override val appId: Long,
        override var app: WebApp = WebApp(name = "Radio $appId", url = "https://radio.test", isolationId = "iso-$appId"),
        override val hasOwnAudioFocus: Boolean = true,
    ) : AudioHost {
        val commands = mutableListOf<AudioCommand>()
        var isInFront = false
        override fun control(command: AudioCommand) { commands += command }
        override fun keepInFront(isKept: Boolean) { isInFront = isKept }
        override fun usesPartition(isolationId: String) = isolationId == app.isolationId
    }

    private val scope = TestScope()
    private var starts = 0
    private var canStart = true
    private val interruptions = mockk<AudioInterruptions>(relaxed = true) { every { onPlaying(any()) } returns true }
    private lateinit var interrupt: () -> Unit
    private lateinit var resume: () -> Unit
    private val controller = BackgroundAudioController(
        scope,
        startService = { starts++; canStart },
        createInterruptions = { onInterrupted, onOver ->
            interrupt = onInterrupted
            resume = onOver
            interruptions
        },
    )
    private val radio = Host(1)
    private val shown get() = controller.session.value

    private val playing = PageAudio(AudioStatus.PLAYING, "Song", "Band", canSkipToNext = true)
    private val paused = playing.copy(status = AudioStatus.PAUSED)

    @Test
    fun `a page that plays is shown, kept in front and gets the service once`() {
        controller.onAudioChanged(radio, playing)
        controller.onAudioChanged(radio, playing.copy(title = "Next song"))
        assertEquals("Next song", shown?.audio?.title)
        assertEquals("Radio 1", shown?.appName)
        assertTrue(radio.isInFront)
        assertEquals(1, starts)
        verify(exactly = 1) { interruptions.onPlaying(needsFocus = false) }
    }

    @Test
    fun `a page that never played shows nothing`() {
        controller.onAudioChanged(radio, paused)
        controller.onAudioChanged(radio, PageAudio.NONE)
        assertNull(shown)
        assertFalse(radio.isInFront)
    }

    @Test
    fun `silence between two tracks changes nothing, but a longer one ends it`() {
        controller.onAudioChanged(radio, playing)
        controller.onAudioChanged(radio, PageAudio.NONE)
        scope.advanceTimeBy(14_000)
        controller.onAudioChanged(radio, playing)
        scope.advanceTimeBy(60_000)
        assertTrue(shown?.isPlaying == true)
        assertEquals(1, starts)

        controller.onAudioChanged(radio, PageAudio.NONE)
        scope.advanceTimeBy(16_000)
        assertNull(shown)
        assertFalse(radio.isInFront)
    }

    @Test
    fun `paused sound can go on for a while`() {
        controller.onAudioChanged(radio, playing)
        controller.onAudioChanged(radio, paused)
        scope.advanceTimeBy(9 * 60_000L)
        assertEquals(AudioStatus.PAUSED, shown?.audio?.status)
        assertTrue(radio.isInFront)
        scope.advanceTimeBy(61_000)
        assertNull(shown)
        verify { interruptions.release() }
    }

    @Test
    fun `private apps show neither name nor title nor icon`() {
        val app = radio.app.copy(iconSource = IconSource.Path("/icon.png"))
        listOf(
            app.copy(lockType = LockType.SYSTEM), app.copy(lockType = LockType.PASSWORD),
            app.copy(alwaysIncognito = true), app.copy(useTor = true),
        ).forEach { private ->
            val session = AudioSession.of(1, private, playing)
            assertEquals(AudioSession(1, isPrivate = true, null, null, PageAudio(AudioStatus.PLAYING)), session)
        }
        assertFalse(AudioSession.of(1, app, playing).isPrivate)
    }

    @Test
    fun `a proxy alone does not make an app private, and is not named`() {
        val app = radio.app.copy(customProxy = CustomProxy(ProxyType.HTTP, "proxy.example", 8080, "alice", "s3cret"))
        val session = AudioSession.of(1, app, playing)
        assertFalse(session.isPrivate)
        assertEquals(app.name, session.appName)
        assertFalse("proxy.example" in session.toString())
    }

    @Test
    fun `an app that gets a lock while it plays is hidden at once`() {
        controller.onAudioChanged(radio, playing)
        radio.app = radio.app.copy(lockType = LockType.SYSTEM)
        controller.onAppChanged(radio)
        assertNull(shown?.audio?.title)
        assertTrue(shown?.isPrivate == true)
    }

    @Test
    fun `a second app takes over and the first one pauses`() {
        val other = Host(2, hasOwnAudioFocus = false)
        controller.onAudioChanged(radio, playing)
        controller.onAudioChanged(other, playing)
        controller.onAudioChanged(radio, paused)
        assertEquals(listOf(AudioCommand.PAUSE), radio.commands)
        assertFalse(radio.isInFront)
        assertEquals(2L, shown?.appId)
        assertTrue(shown?.isPlaying == true)
        verify { interruptions.onPlaying(needsFocus = true) }

        controller.stop(radio)
        assertNotNull(shown)
    }

    @Test
    fun `a late report of the first app does not take the sound back`() {
        val other = Host(2)
        controller.onAudioChanged(radio, playing)
        controller.onAudioChanged(other, playing)
        controller.onAudioChanged(radio, playing.copy(title = "Late title"))
        assertEquals(2L, shown?.appId)
        assertEquals(emptyList<AudioCommand>(), other.commands)

        controller.onAudioChanged(radio, paused)
        controller.onAudioChanged(radio, playing)
        assertEquals(1L, shown?.appId)
        assertEquals(listOf(AudioCommand.PAUSE), other.commands)
    }

    @Test
    fun `an app that was silent when another took over can start again`() {
        listOf(paused, PageAudio.NONE).forEach { silent ->
            controller.onAudioChanged(radio, playing)
            controller.onAudioChanged(radio, silent)
            val other = Host(2)
            controller.onAudioChanged(other, playing)
            controller.onAudioChanged(radio, playing)
            assertEquals(1L, shown?.appId)
        }
    }

    @Test
    fun `a late report after stop does not bring the notification back`() {
        controller.onAudioChanged(radio, playing)
        controller.control(AudioCommand.STOP)
        controller.onAudioChanged(radio, playing.copy(title = "Late title"))
        assertNull(shown)
        controller.onAudioChanged(radio, PageAudio.NONE)
        controller.onAudioChanged(radio, playing)
        assertNotNull(shown)
    }

    @Test
    fun `stop ends it, and a pause by the user is not undone by the end of a call`() {
        controller.onAudioChanged(radio, playing)
        controller.control(AudioCommand.PAUSE)
        verify(exactly = 2) { interruptions.release() } // The first one belongs to the start.
        assertNotNull(shown)
        controller.control(AudioCommand.STOP)
        assertEquals(listOf(AudioCommand.PAUSE, AudioCommand.STOP), radio.commands)
        assertNull(shown)
        controller.control(AudioCommand.PLAY)
        assertEquals(2, radio.commands.size)
    }

    @Test
    fun `an interruption pauses the page and its end lets it go on`() {
        controller.onAudioChanged(radio, playing)
        interrupt()
        resume()
        assertEquals(listOf(AudioCommand.PAUSE, AudioCommand.PLAY), radio.commands)
    }

    @Test
    fun `without the service or the speaker the page pauses`() {
        canStart = false
        controller.onAudioChanged(radio, playing)
        assertEquals(listOf(AudioCommand.PAUSE), radio.commands)
        assertNull(shown)

        canStart = true
        every { interruptions.onPlaying(any()) } returns false
        controller.onAudioChanged(radio, playing)
        assertEquals(2, radio.commands.size)
        assertEquals(1, starts)
        assertNull(shown)
        assertFalse(radio.isInFront)
    }

    @Test
    fun `removing data stops only the app that uses it`() {
        controller.onAudioChanged(radio, playing)
        controller.stopPartition("iso-2")
        assertNotNull(shown)
        controller.stopPartition("iso-1")
        assertNull(shown)
        assertEquals(listOf(AudioCommand.STOP), radio.commands)
    }

    @Test
    fun `once notifications are allowed the service shows what plays again`() {
        controller.onNotificationsAllowed()
        assertEquals("Nothing plays", 0, starts)

        controller.onAudioChanged(Host(1), PageAudio(AudioStatus.PLAYING))
        controller.onNotificationsAllowed()
        assertEquals(2, starts)
    }
}
