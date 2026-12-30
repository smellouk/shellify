package io.shellify.app.presentation.webview

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Shows the progress of the downloads that [DownloadController] runs. As a foreground service it also
 * keeps Android from freezing or ending the process while the user is in another app.
 */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val notifications by lazy { DownloadNotifications(this) }
    private var updates: Job? = null
    private var lastStartId = 0

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        val controller = (application as? WebViewServiceProvider)?.downloads
        val running = controller?.running?.value.orEmpty()
        if (controller == null || running.isEmpty() || !enterForeground(running)) {
            stopSelf(startId)
        } else if (updates == null) {
            updates = scope.launch { follow(controller) }
        }
        return START_NOT_STICKY
    }

    private suspend fun follow(controller: DownloadController) {
        controller.running.collect { running ->
            // With the id, so that a download that started just now keeps the service.
            if (running.isEmpty()) stopSelf(lastStartId) else notifications.showProgress(running)
            // Android drops updates that come too often. Values in between are skipped.
            delay(UPDATE_INTERVAL_MS)
        }
    }

    private fun enterForeground(running: List<RunningDownload>): Boolean = try {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        ServiceCompat.startForeground(this, DownloadNotifications.PROGRESS_ID, notifications.progress(running), type)
        true
    } catch (e: IllegalStateException) {
        // Not allowed from the background. The download itself goes on.
        Log.w(TAG, "No foreground service: ${e.javaClass.simpleName}")
        false
    }

    // Android 15 and later allow 6 hours a day and crash the app if the service does not stop then.
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "DownloadService"
        private const val UPDATE_INTERVAL_MS = 500L

        /**
         * Not startForegroundService(): that one crashes the app if the download ends before the
         * service is up. Downloads start from a visible web app, where startService() is allowed.
         */
        fun start(context: Context) {
            try {
                context.startService(Intent(context, DownloadService::class.java))
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Not started: ${e.javaClass.simpleName}")
            }
        }
    }
}
