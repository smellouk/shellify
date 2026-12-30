package io.shellify.app.presentation.webview

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import io.shellify.app.core.audio.AudioCommand
import io.shellify.core.ui.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Shows what [BackgroundAudioController] plays, with buttons in the notification and for headsets. As a
 * foreground service it also keeps Android from freezing or ending the process while the page is out of sight.
 */
class BackgroundAudioService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val notifications by lazy { BackgroundAudioNotifications(this) }
    private val media by lazy { createMediaSession() }
    private val controller get() = (application as? WebViewServiceProvider)?.backgroundAudio
    private var updates: Job? = null
    private var lastStartId = 0
    private var isPrivateShown = false

    private var icon: Bitmap? = null
    private var iconPath: String? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        val controller = controller
        AudioCommand.entries.find { it.action == intent?.action }?.let { controller?.control(it) }
        val session = controller?.session?.value
        if (controller == null || session == null) {
            stopSelf(startId)
        } else if (!enterForeground(session)) {
            controller.onServiceRefused()
            stopSelf(startId)
        } else if (updates == null) {
            updates = scope.launch { follow(controller) }
        }
        return START_NOT_STICKY
    }

    private suspend fun follow(controller: BackgroundAudioController) {
        controller.session.collect { session ->
            if (session == null) {
                media.isActive = false
                // With the id, so that a page that started to play just now keeps the service.
                stopSelf(lastStartId)
            } else {
                loadIcon(session.iconPath)
                showInMediaSession(session)
                if (session.isPrivate == isPrivateShown) {
                    notifications.show(session, icon, media.sessionToken)
                } else if (!enterForeground(session)) {
                    controller.onServiceRefused()
                }
            }
            // A page can change its title as often as it likes. Values in between are skipped.
            delay(UPDATE_INTERVAL_MS)
        }
    }

    private fun enterForeground(session: AudioSession): Boolean = try {
        showInMediaSession(session)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        val shownIcon = icon.takeIf { iconPath == session.iconPath }
        ServiceCompat.startForeground(
            this, BackgroundAudioNotifications.idOf(session), notifications.build(session, shownIcon, media.sessionToken), type,
        )
        isPrivateShown = session.isPrivate
        true
    } catch (e: IllegalStateException) {
        Log.w(TAG, "No foreground service: ${e.javaClass.simpleName}")
        false
    }

    private suspend fun loadIcon(path: String?) {
        if (path == iconPath) return
        icon = path?.let { withContext(Dispatchers.IO) { BitmapFactory.decodeFile(it) } }
        iconPath = path
    }

    private fun createMediaSession() = MediaSession(this, TAG).apply {
        setCallback(object : MediaSession.Callback() {
            override fun onPlay() = control(AudioCommand.PLAY)
            override fun onPause() = control(AudioCommand.PAUSE)
            override fun onStop() = control(AudioCommand.STOP)
            override fun onSkipToNext() = control(AudioCommand.NEXT)
            override fun onSkipToPrevious() = control(AudioCommand.PREVIOUS)
            override fun onCustomAction(action: String, extras: Bundle?) {
                if (action == AudioCommand.STOP.action) onStop()
            }
        })
    }

    private fun control(command: AudioCommand) {
        controller?.control(command)
    }

    private fun showInMediaSession(session: AudioSession) {
        val metadata = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, BackgroundAudioNotifications.titleOf(this, session))
            .putString(MediaMetadata.METADATA_KEY_ARTIST, BackgroundAudioNotifications.artistOf(session))
        media.setMetadata(metadata.build())
        val state = if (session.isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        var actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP
        if (session.audio.canSkipToNext) actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT
        if (session.audio.canSkipToPrevious) actions = actions or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        media.setPlaybackState(
            PlaybackState.Builder()
                .setState(state, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                .setActions(actions)
                // Android 13 and later take the buttons from here and have none for stop.
                .addCustomAction(AudioCommand.STOP.action, getString(R.string.webview_audio_stop), R.drawable.ic_audio_stop)
                .build(),
        )
        media.isActive = true
    }

    /** Swiping the web app away ends it. This does not wait for its activity to be destroyed. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val playing = controller?.session?.value?.appId ?: return
        if (rootIntent != null && WebViewActivity.appIdOf(rootIntent) == playing) control(AudioCommand.STOP)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        media.release()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "BackgroundAudioService"
        private const val UPDATE_INTERVAL_MS = 200L

        internal fun intentFor(context: Context, command: AudioCommand): Intent =
            Intent(context, BackgroundAudioService::class.java).setAction(command.action)

        /**
         * Not startForegroundService(): that one crashes the app if the sound ends before the service is up.
         * Returns false if Android does not allow it, which is so once the app is in the background.
         */
        fun start(context: Context): Boolean = try {
            context.startService(Intent(context, BackgroundAudioService::class.java)) != null
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Not started: ${e.javaClass.simpleName}")
            false
        }
    }
}
