package io.shellify.app.core.audio

import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.MediaSession

/** Follows and controls the sound of GeckoView sessions through their media session. Main thread only. */
internal class GeckoAudio(onChanged: (PageAudio) -> Unit) : MediaSession.Delegate {
    // What Gecko says about a session arrives in pieces, some of them before anything plays.
    private class Source(val media: MediaSession) {
        var audio = PageAudio.NONE
    }

    private val sources = PageAudioSources<GeckoSession>(onChanged)
    private val known = HashMap<GeckoSession, Source>()

    fun listenTo(session: GeckoSession) {
        // Gecko tells a new delegate again what is already active.
        session.mediaSessionDelegate = this
    }

    /** [session] is closed, or nothing about it matters any more. */
    fun forget(session: GeckoSession) {
        session.mediaSessionDelegate = null
        drop(session)
    }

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

    private fun update(session: GeckoSession, media: MediaSession, change: (PageAudio) -> PageAudio) {
        val source = sourceOf(session, media)
        source.audio = change(source.audio)
        sources.update(session, source.audio)
    }

    private fun sourceOf(session: GeckoSession, media: MediaSession) = known.getOrPut(session) { Source(media) }

    private fun drop(session: GeckoSession) {
        known.remove(session)
        sources.removeIf { it === session }
    }
}
