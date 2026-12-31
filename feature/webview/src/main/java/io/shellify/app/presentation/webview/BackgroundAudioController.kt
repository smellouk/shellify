package io.shellify.app.presentation.webview

import io.shellify.app.core.audio.AudioCommand
import io.shellify.app.core.audio.AudioStatus
import io.shellify.app.core.audio.PageAudio
import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.model.isPrivate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Collections
import java.util.WeakHashMap

/** An open web app whose page can play in the background. */
interface AudioHost {
    val appId: Long
    val app: WebApp

    /** Whether its engine already pauses for other apps and for calls. */
    val hasOwnAudioFocus: Boolean

    fun control(command: AudioCommand)
    fun keepInFront(isKept: Boolean)
    fun usesPartition(isolationId: String): Boolean
}

/** What the notification may show. For a private app that is only whether something plays. */
data class AudioSession(
    val appId: Long,
    val isPrivate: Boolean,
    val appName: String?,
    val iconPath: String?,
    val audio: PageAudio,
) {
    val isPlaying: Boolean get() = audio.status == AudioStatus.PLAYING

    companion object {
        fun of(appId: Long, app: WebApp, audio: PageAudio): AudioSession {
            return if (app.isPrivate) {
                AudioSession(appId, isPrivate = true, appName = null, iconPath = null, PageAudio(audio.status))
            } else {
                AudioSession(appId, isPrivate = false, app.name, app.iconPath, audio)
            }
        }
    }
}

/**
 * Keeps the sound of one web app at a time going while it is out of sight. The page stays in its activity,
 * and [BackgroundAudioService] shows the [session] and keeps the process alive. Used on the main thread only.
 *
 * [startService] returns false if Android does not allow the service now.
 */
class BackgroundAudioController(
    private val scope: CoroutineScope,
    private val startService: () -> Boolean,
    createInterruptions: (onInterrupted: () -> Unit, onOver: () -> Unit) -> AudioInterruptions,
) {
    private val interruptions = createInterruptions(
        { current?.control(AudioCommand.PAUSE) },
        { current?.control(AudioCommand.PLAY) },
    )
    private val _session = MutableStateFlow<AudioSession?>(null)
    val session: StateFlow<AudioSession?> = _session.asStateFlow()

    private var current: AudioHost? = null
    private var ending: Job? = null

    /** What the page of [current] said last. The [session] still shows it as playing between two tracks. */
    private var isCurrentPlaying = false

    /**
     * Were told to be silent while they played and have not confirmed it. Until then they can still report a new
     * title, which must not count as a new start: it would take the sound away from the app that plays now.
     */
    private val silenced: MutableSet<AudioHost> = Collections.newSetFromMap(WeakHashMap())

    fun onAudioChanged(host: AudioHost, audio: PageAudio) {
        if (audio.status != AudioStatus.PLAYING) silenced -= host
        if (host in silenced) return
        if (host === current) isCurrentPlaying = audio.status == AudioStatus.PLAYING
        when {
            audio.status == AudioStatus.PLAYING -> onPlaying(host, audio)
            host !== current -> Unit
            audio.status == AudioStatus.PAUSED -> {
                interruptions.onPaused()
                show(host, audio)
                endAfter(PAUSED_LIMIT_MS)
            }
            // Also between two tracks of a playlist, so nothing changes yet.
            else -> endAfter(SILENCE_LIMIT_MS)
        }
    }

    /** The settings of the app changed, so there may be more or less to hide. */
    fun onAppChanged(host: AudioHost) {
        val audio = _session.value?.audio
        if (host !== current || audio == null) return
        // What a private app plays was never kept, so its title comes back with the next change of the page.
        show(host, audio)
    }

    /** Does what a button of the notification, a headset or the lock screen asks for. */
    fun control(command: AudioCommand) {
        val host = current ?: return
        // The user decided: what was interrupted before must not start again by itself.
        if (command == AudioCommand.PAUSE || command == AudioCommand.STOP) interruptions.release()
        if (command == AudioCommand.STOP) ignoreUntilSilent()
        host.control(command)
        if (command == AudioCommand.STOP) end()
    }

    /** Stops the sound of [host], which may be gone right after. */
    fun stop(host: AudioHost) {
        if (host === current) control(AudioCommand.STOP)
    }

    /** The data in this partition is being removed, so whatever still plays with it has to stop. */
    fun stopPartition(isolationId: String) {
        current?.takeIf { it.usesPartition(isolationId) }?.let(::stop)
    }

    /** What the service showed before the user allowed notifications was dropped, so it has to show it again. */
    fun onNotificationsAllowed() {
        if (current != null) startService()
    }

    /** Without the service Android would freeze the page at some point, in the middle of the sound. */
    fun onServiceRefused() = pauseAndEnd()

    private fun onPlaying(host: AudioHost, audio: PageAudio) {
        val isResumed = host !== current || _session.value?.isPlaying != true
        if (host !== current) {
            ignoreUntilSilent()
            pauseAndEnd()
            current = host
            isCurrentPlaying = true
            host.keepInFront(true)
        }
        ending?.cancel()
        show(host, audio)
        if (isResumed && !(interruptions.onPlaying(needsFocus = !host.hasOwnAudioFocus) && startService())) pauseAndEnd()
    }

    private fun show(host: AudioHost, audio: PageAudio) {
        _session.value = AudioSession.of(host.appId, host.app, audio)
    }

    private fun endAfter(delayMs: Long) {
        ending?.cancel()
        ending = scope.launch {
            delay(delayMs)
            end()
        }
    }

    // A page that is silent already has nothing to confirm, and the user can start it again.
    private fun ignoreUntilSilent() {
        current?.takeIf { isCurrentPlaying }?.let { silenced += it }
    }

    private fun pauseAndEnd() {
        current?.control(AudioCommand.PAUSE)
        end()
    }

    private fun end() {
        ending?.cancel()
        interruptions.release()
        current?.keepInFront(false)
        current = null
        isCurrentPlaying = false
        _session.value = null
    }

    private companion object {
        const val PAUSED_LIMIT_MS = 10 * 60_000L
        const val SILENCE_LIMIT_MS = 15_000L
    }
}
