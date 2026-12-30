package io.shellify.app.presentation.webview

import android.Manifest
import android.app.DownloadManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.Formatter
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.shellify.core.ui.R
import java.util.UUID

private const val PERCENT = 100

/**
 * The progress of all running downloads in one notification, and one for each download that ended.
 * For private apps they do not name the file and stay off the lock screen.
 */
class DownloadNotifications(context: Context) {
    private val context = context.applicationContext
    private val manager = NotificationManagerCompat.from(this.context)

    fun progress(downloads: List<RunningDownload>): Notification {
        val written = downloads.sumOf { it.written }
        val total = if (downloads.any { it.total == null }) null else downloads.sumOf { it.total ?: 0 }
        val isPrivate = downloads.any { it.isPrivate }
        val title = downloads.singleOrNull()?.takeUnless { isPrivate }?.fileName
            ?: context.resources.getQuantityString(R.plurals.webview_download_count, downloads.size, downloads.size)
        val builder = builder(title, isPrivate)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setOngoing(true)
            // Android 12 and later would otherwise wait up to 10 seconds before they show it.
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (total == null) {
            builder.setProgress(0, 0, true).setContentText(sizeOf(written))
        } else {
            val percent = (written * PERCENT / total.coerceAtLeast(1)).toInt().coerceIn(0, PERCENT)
            builder.setProgress(PERCENT, percent, false)
                .setContentText(context.getString(R.string.webview_download_progress, sizeOf(written), sizeOf(total)))
        }
        return builder.build()
    }

    fun showProgress(downloads: List<RunningDownload>) = notify(tag = null, PROGRESS_ID, progress(downloads))

    fun showSaved(fileName: String, isPrivate: Boolean) {
        val openDownloads = PendingIntent.getActivity(
            context,
            0,
            Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        )
        showEnd(fileName, isPrivate, R.string.webview_download_notification_saved, openDownloads)
    }

    fun showFailed(fileName: String, isPrivate: Boolean) =
        showEnd(fileName, isPrivate, R.string.webview_download_notification_failed, tapIntent = null)

    private fun showEnd(fileName: String, isPrivate: Boolean, textRes: Int, tapIntent: PendingIntent?) {
        val text = context.getString(textRes)
        val builder = if (isPrivate) builder(text, isPrivate) else builder(fileName, isPrivate).setContentText(text)
        notify(
            // Names in the Downloads folder are unique, so files do not replace each other here.
            // Apps that may read notifications see the tag too.
            tag = if (isPrivate) UUID.randomUUID().toString() else fileName,
            END_ID,
            builder.setContentIntent(tapIntent).setAutoCancel(true).build(),
        )
    }

    private fun builder(title: String, isPrivate: Boolean): NotificationCompat.Builder {
        val channel = NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManager.IMPORTANCE_LOW)
            .setName(context.getString(R.string.webview_download_channel))
            .build()
        manager.createNotificationChannel(channel)
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_app_logo_fg)
            .setContentTitle(title)
            .setOnlyAlertOnce(true)
            .setVisibility(if (isPrivate) NotificationCompat.VISIBILITY_SECRET else NotificationCompat.VISIBILITY_PRIVATE)
    }

    private fun sizeOf(bytes: Long): String = Formatter.formatShortFileSize(context, bytes)

    @Suppress("MissingPermission") // Lint does not follow isAllowed.
    private fun notify(tag: String?, id: Int, notification: Notification) {
        val isAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (isAllowed) manager.notify(tag, id, notification)
    }

    companion object {
        const val CHANNEL_ID = "shellify_downloads"
        const val PROGRESS_ID = 0x06_5E_57_1D
        const val END_ID = 0x06_5E_57_1E
    }
}
