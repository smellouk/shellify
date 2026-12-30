package io.shellify.app.presentation.webview

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.session.MediaSession
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationManagerCompat
import io.shellify.app.core.audio.AudioCommand
import io.shellify.core.ui.R

internal enum class AudioButton(val command: AudioCommand, @DrawableRes val icon: Int, @StringRes val label: Int) {
    PREVIOUS(AudioCommand.PREVIOUS, R.drawable.ic_audio_previous, R.string.webview_audio_previous),
    PLAY(AudioCommand.PLAY, R.drawable.ic_audio_play, R.string.webview_audio_play),
    PAUSE(AudioCommand.PAUSE, R.drawable.ic_audio_pause, R.string.webview_audio_pause),
    NEXT(AudioCommand.NEXT, R.drawable.ic_audio_next, R.string.webview_audio_next),
    STOP(AudioCommand.STOP, R.drawable.ic_audio_stop, R.string.webview_audio_stop),
    ;

    companion object {
        fun of(session: AudioSession): List<AudioButton> = listOfNotNull(
            PREVIOUS.takeIf { session.audio.canSkipToPrevious },
            if (session.isPlaying) PAUSE else PLAY,
            NEXT.takeIf { session.audio.canSkipToNext },
            STOP,
        )
    }
}

/** The notification of [BackgroundAudioService]. */
internal class BackgroundAudioNotifications(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun show(session: AudioSession, icon: Bitmap?, token: MediaSession.Token) =
        manager.notify(idOf(session), build(session, icon, token))

    fun build(session: AudioSession, icon: Bitmap?, token: MediaSession.Token): Notification {
        createChannel()
        val buttons = AudioButton.of(session)
        val builder = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_app_logo_fg)
            .setContentTitle(titleOf(context, session))
            .setContentIntent(openApp(session.appId))
            .setDeleteIntent(intentFor(AudioCommand.STOP))
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setOngoing(session.isPlaying)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
        // Android 12 and later would otherwise wait up to 10 seconds before they show it.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        buttons.forEach { builder.addAction(actionFor(it)) }
        if (session.isPrivate) {
            // No media style: Android shows those on the lock screen, whatever the visibility says.
            builder.setVisibility(Notification.VISIBILITY_SECRET)
        } else {
            builder.setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentText(artistOf(session))
                .setLargeIcon(icon)
                .setStyle(
                    Notification.MediaStyle()
                        .setMediaSession(token)
                        .setShowActionsInCompactView(*buttons.indices.take(COMPACT_BUTTONS).toIntArray()),
                )
        }
        return builder.build()
    }

    private fun createChannel() = NotificationManagerCompat.from(context).createNotificationChannel(
        NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManager.IMPORTANCE_LOW)
            .setName(context.getString(R.string.settings_background_audio))
            .setShowBadge(false)
            .build(),
    )

    private fun actionFor(button: AudioButton): Notification.Action = Notification.Action.Builder(
        Icon.createWithResource(context, button.icon),
        context.getString(button.label),
        intentFor(button.command),
    ).build()

    private fun intentFor(command: AudioCommand): PendingIntent = PendingIntent.getService(
        context,
        command.ordinal,
        BackgroundAudioService.intentFor(context, command),
        PendingIntent.FLAG_IMMUTABLE,
    )

    /** Like a tap on a site notification: brings the open web app forward, or starts it and asks for its lock. */
    private fun openApp(appId: Long): PendingIntent = PendingIntent.getActivity(
        context,
        (appId and Int.MAX_VALUE.toLong()).toInt(),
        WebViewActivity.launchIntent(context, appId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val CHANNEL_ID = "shellify_background_audio"
        private const val ID = 0x06_5E_57_1F
        private const val PRIVATE_ID = 0x06_5E_57_20
        private const val COMPACT_BUTTONS = 3

        /**
         * Two ids, so that Android removes one kind when the service changes to the other. Without the permission
         * for notifications it still shows the media kind but not the private one, and the last title would stay.
         */
        fun idOf(session: AudioSession): Int = if (session.isPrivate) PRIVATE_ID else ID

        fun titleOf(context: Context, session: AudioSession): String = when {
            !session.isPrivate -> session.audio.title ?: session.appName.orEmpty()
            session.isPlaying -> context.getString(R.string.webview_audio_playing)
            else -> context.getString(R.string.webview_audio_paused)
        }

        /** The name of the app stands in for a missing artist, unless it is the title already. */
        fun artistOf(session: AudioSession): String? =
            session.audio.artist ?: session.appName.takeIf { session.audio.title != null }
    }
}
