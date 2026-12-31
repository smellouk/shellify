package io.shellify.app.core.engine

import io.mockk.mockk
import io.mockk.verify
import io.shellify.app.core.audio.AudioCommand
import io.shellify.app.core.audio.AudioStatus
import io.shellify.app.core.audio.GeckoAudio
import io.shellify.app.core.audio.PageAudio
import io.shellify.app.core.video.FullScreenVideo
import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.model.WebApp
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.MediaSession

class GeckoViewEngineAudioTest {

    private val session = mockk<GeckoSession>(relaxed = true)
    private val media = mockk<MediaSession>(relaxed = true)
    private val reported = mutableListOf<PageAudio>()
    private val videos = mutableListOf<FullScreenVideo?>()
    private val audio = GeckoAudio({ reported += it }) { _, video -> videos += video }.apply { isReported = true }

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
    fun `playing in the background neither opens nor loads anything, so an app stays on its route`() {
        val proxy = CustomProxy(ProxyType.SOCKS5, "proxy.example", 1080)
        val radio = WebApp(name = "Radio", url = "https://radio.test/", engineType = EngineType.GECKOVIEW, backgroundAudioEnabled = true)
        listOf(radio.copy(customProxy = proxy), radio.copy(useTor = true)).forEach { app ->
            val manager = mockk<GeckoEngineManager>(relaxed = true)
            val engine = GeckoViewEngine(mockk(relaxed = true), manager)
            engine.set("session", session)
            engine.set("lastApp", app)

            engine.applyBackgroundAudio(app)
            engine.keepInFront(true)
            AudioCommand.entries.forEach(engine::controlAudio)
            engine.keepInFront(false)

            verify(exactly = 0) { session.open(any()) }
            verify(exactly = 0) { session.load(any()) }
            verify(exactly = 0) { session.loadUri(any<String>()) }
            verify(exactly = 0) { manager.routing }
        }
    }

    private fun GeckoViewEngine.set(name: String, value: Any) =
        GeckoViewEngine::class.java.getDeclaredField(name).apply { isAccessible = true }.set(this, value)

    @Test
    fun `sound is reported only while the option is on, also what already plays`() {
        audio.isReported = false
        audio.onPlay(session, media)
        audio.control(AudioCommand.PAUSE)
        assertEquals(emptyList<PageAudio>(), reported)
        verify(exactly = 0) { media.pause() }

        audio.isReported = true
        audio.isReported = false
        assertEquals(listOf(PageAudio(AudioStatus.PLAYING), PageAudio.NONE), reported)
    }

    private fun metadata(width: Long, height: Long) = MediaSession.ElementMetadata("", 0.0, width, height, 1, 1)

    private fun video(isPlaying: Boolean) = FullScreenVideo(1920, 1080, isPlaying)

    @Test
    fun `full screen video is followed without background audio`() {
        audio.isReported = false
        audio.onPlay(session, media)
        audio.onFullscreen(session, media, true, metadata(1920, 1080))
        // The page around the frame of a player, which has no video itself.
        audio.onFullscreen(session, media, true, metadata(0, 0))
        audio.onPause(session, media)
        audio.onPlay(session, media)
        audio.onFullscreen(session, media, false, null)

        assertEquals(listOf(video(true), video(false), video(true), null), videos)
        assertEquals(emptyList<PageAudio>(), reported)
    }

    @Test
    fun `full screen without a video, like a game, is none`() {
        audio.onPlay(session, media)
        audio.onFullscreen(session, media, true, metadata(0, 0))
        audio.onFullscreen(session, media, true, null)
        assertEquals(emptyList<FullScreenVideo?>(), videos)
    }

    @Test
    fun `video survives the end of its media session, but not the end of full screen`() {
        audio.onPlay(session, media)
        audio.onFullscreen(session, media, true, metadata(1920, 1080))
        audio.onDeactivated(session, media)
        audio.onPlay(session, media)
        audio.onDeactivated(session, media)
        audio.onFullScreenLeft(session)
        audio.onPlay(session, media)
        assertEquals(listOf(video(true), video(false), video(true), video(false), null), videos)
    }

    @Test
    fun `everything can be paused without background audio`() {
        audio.isReported = false
        audio.onPlay(session, media)
        audio.pauseAll()
        verify(exactly = 1) { media.pause() }
    }

    @Test
    fun `engine passes on the video of its page, but not of a popup`() {
        val callback = mockk<BrowserEngineCallback>(relaxed = true)
        val engine = GeckoViewEngine(mockk(relaxed = true), mockk(relaxed = true))
        engine.set("session", session)
        engine.set("callback", callback)
        val delegate = GeckoViewEngine::class.java.getDeclaredField("audio").apply { isAccessible = true }.get(engine) as GeckoAudio

        val popup = mockk<GeckoSession>(relaxed = true)
        delegate.onFullscreen(popup, media, true, metadata(1920, 1080))
        verify(exactly = 0) { callback.onFullScreenVideoChanged(any()) }
        delegate.onFullscreen(session, media, true, metadata(1920, 1080))
        verify(exactly = 1) { callback.onFullScreenVideoChanged(video(false)) }
    }
}
