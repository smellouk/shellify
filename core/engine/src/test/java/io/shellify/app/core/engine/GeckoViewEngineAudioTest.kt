package io.shellify.app.core.engine

import io.mockk.mockk
import io.mockk.verify
import io.shellify.app.core.audio.AudioCommand
import io.shellify.app.core.audio.AudioStatus
import io.shellify.app.core.audio.GeckoAudio
import io.shellify.app.core.audio.PageAudio
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.WebApp
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.MediaSession

class GeckoViewEngineAudioTest {

    private val session = mockk<GeckoSession>(relaxed = true)
    private val media = mockk<MediaSession>(relaxed = true)
    private val reported = mutableListOf<PageAudio>()
    private val audio = GeckoAudio { reported += it }

    @Test
    fun `sound of a session is reported with the buttons its page supports`() {
        audio.onActivated(session, media)
        audio.onFeatures(session, media, MediaSession.Feature.NEXT_TRACK or MediaSession.Feature.SEEK_TO)
        assertEquals(emptyList<PageAudio>(), reported)

        audio.onPlay(session, media)
        audio.onPause(session, media)
        assertEquals(
            listOf(AudioStatus.PLAYING, AudioStatus.PAUSED).map { PageAudio(it, canSkipToNext = true) },
            reported,
        )
        audio.onDeactivated(session, media)
        assertEquals(PageAudio.NONE, reported.last())
    }

    @Test
    fun `commands reach the media session until it ends`() {
        audio.onPlay(session, media)
        audio.control(AudioCommand.PAUSE)
        audio.control(AudioCommand.PREVIOUS)
        audio.control(AudioCommand.STOP)
        audio.forget(session)
        audio.control(AudioCommand.PLAY)

        verify(exactly = 1) { media.pause() }
        verify(exactly = 1) { media.previousTrack() }
        verify(exactly = 1) { media.stop() }
        verify(exactly = 0) { media.play() }
    }

    @Test
    fun `engine listens only while the option is on`() {
        val app = WebApp(name = "Radio", url = "https://radio.test/", engineType = EngineType.GECKOVIEW)
        val engine = GeckoViewEngine(mockk(relaxed = true), mockk(relaxed = true))
        fun set(name: String, value: Any) =
            GeckoViewEngine::class.java.getDeclaredField(name).apply { isAccessible = true }.set(engine, value)
        set("session", session)
        set("lastApp", app)

        engine.applyBackgroundAudio(app)
        verify(exactly = 0) { session.mediaSessionDelegate = any() }
        engine.applyBackgroundAudio(app.copy(backgroundAudioEnabled = true))
        verify(exactly = 1) { session.mediaSessionDelegate = any<GeckoAudio>() }
        engine.applyBackgroundAudio(app)
        verify(exactly = 1) { session.mediaSessionDelegate = null }
    }
}
