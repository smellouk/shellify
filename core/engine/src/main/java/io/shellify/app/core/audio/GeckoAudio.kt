package io.shellify.app.core.audio

import io.shellify.app.core.video.FullScreenVideo
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.MediaSession

/**
 * Follows and controls the sound and the full screen video of GeckoView sessions through their media session.
 * One class for both, because a session has room for one delegate. Main thread only.
 */
internal class GeckoAudio(
    onChanged: (PageAudio) -> Unit,
    private val onVideoChanged: (GeckoSession, FullScreenVideo?) -> Unit = { _, _ -> },
) : MediaSession.Delegate {
    // What Gecko says about a session arrives in pieces, some of them before anything plays.
    private class Source(val media: MediaSession) {
        var audio = PageAudio.NONE
    }

    private val sources = PageAudioSources<GeckoSession>(onChanged)
    private val known = HashMap<GeckoSession, Source>()

    // Not in Source: Gecko can end the media session of a paused video that still fills the screen.
    private val videoSizes = HashMap<GeckoSession, Size>()
    private val videos = HashMap<GeckoSession, FullScreenVideo>()

    private class Size(val width: Int, val height: Int)

    /** Whether sound is reported and controlled. The video is followed either way. */
    var isReported = false
        set(value) {
            if (field == value) return
            field = value
            if (value) known.forEach { (session, source) -> sources.update(session, source.audio) } else sources.removeIf { true }
        }

    fun listenTo(session: GeckoSession) {
        session.mediaSessionDelegate = this
    }

    /** [session] is closed, or nothing about it matters any more. */
    fun forget(session: GeckoSession) {
        session.mediaSessionDelegate = null
        videoSizes.remove(session)
        drop(session)
    }

    /** Gecko says this through the media session too, but not when that has already ended. */
    fun onFullScreenLeft(session: GeckoSession) {
        videoSizes.remove(session)
        reportVideo(session)
    }

    fun pauseAll() = known.values.forEach { it.media.pause() }

    fun control(command: AudioCommand) = sources.targetsOf(command).forEach { session ->
        val media = known[session]?.media ?: return@forEach
        when (command) {
            AudioCommand.PLAY -> media.play()
            AudioCommand.PAUSE -> media.pause()
            AudioCommand.STOP -> media.stop()
            AudioCommand.NEXT -> media.nextTrack()
            AudioCommand.PREVIOUS -> media.previousTrack()
        }
    }

    override fun onActivated(session: GeckoSession, mediaSession: MediaSession) {
        sourceOf(session, mediaSession)
    }

    override fun onDeactivated(session: GeckoSession, mediaSession: MediaSession) = drop(session)

    override fun onMetadata(session: GeckoSession, mediaSession: MediaSession, meta: MediaSession.Metadata) =
        update(session, mediaSession) { it.copy(title = meta.title.toLabel(), artist = meta.artist.toLabel()) }

    override fun onFeatures(session: GeckoSession, mediaSession: MediaSession, features: Long) =
        update(session, mediaSession) {
            it.copy(
                canSkipToNext = features and MediaSession.Feature.NEXT_TRACK != 0L,
                canSkipToPrevious = features and MediaSession.Feature.PREVIOUS_TRACK != 0L,
            )
        }

    override fun onPlay(session: GeckoSession, mediaSession: MediaSession) =
        update(session, mediaSession) { it.copy(status = AudioStatus.PLAYING) }

    override fun onPause(session: GeckoSession, mediaSession: MediaSession) =
        update(session, mediaSession) { it.copy(status = AudioStatus.PAUSED) }

    override fun onStop(session: GeckoSession, mediaSession: MediaSession) =
        update(session, mediaSession) { it.copy(status = AudioStatus.NONE) }

    override fun onFullscreen(
        session: GeckoSession,
        mediaSession: MediaSession,
        enabled: Boolean,
        meta: MediaSession.ElementMetadata?,
    ) {
        if (!enabled) return onFullScreenLeft(session)
        // Each frame around the player reports too, without a video, and in any order.
        if (meta == null || meta.width <= 0 || meta.height <= 0) return
        videoSizes[session] = Size(meta.width.toInt(), meta.height.toInt())
        sourceOf(session, mediaSession)
        reportVideo(session)
    }

    private fun update(session: GeckoSession, media: MediaSession, change: (PageAudio) -> PageAudio) {
        val source = sourceOf(session, media)
        source.audio = change(source.audio)
        if (isReported) sources.update(session, source.audio)
        reportVideo(session)
    }

    private fun sourceOf(session: GeckoSession, media: MediaSession) = known.getOrPut(session) { Source(media) }

    private fun drop(session: GeckoSession) {
        known.remove(session)
        sources.removeIf { it === session }
        reportVideo(session)
    }

    private fun reportVideo(session: GeckoSession) {
        val isPlaying = known[session]?.audio?.status == AudioStatus.PLAYING
        val video = videoSizes[session]?.let { FullScreenVideo(it.width, it.height, isPlaying) }
        if (videos[session] == video) return
        if (video == null) videos.remove(session) else videos[session] = video
        onVideoChanged(session, video)
    }
}
