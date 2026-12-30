package io.shellify.app.presentation.webview

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import io.shellify.app.core.download.DownloadRequest

/**
 * Starts downloads for one Activity, asking for the storage permission first on Android 8 and 9.
 * On Android 13 and later it also asks for notifications, which show the progress; downloads do not
 * wait for the answer. Create it before the Activity is started.
 */
internal class DownloadLauncher(
    private val activity: ComponentActivity,
    private val downloads: () -> DownloadController,
) {
    private val waiting = mutableListOf<DownloadRequest>()

    private val permission = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
        val requests = waiting.toList()
        waiting.clear()
        requests.forEach { if (isGranted) downloads().start(it) else downloads().onPermissionDenied(it) }
    }

    private val notificationPermission =
        activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* Later updates check it again. */ }
    private var isNotificationAsked = false

    fun launch(request: DownloadRequest) {
        if (!downloads().isPermissionNeeded) {
            downloads().start(request)
            askForNotifications()
            return
        }
        waiting += request
        if (waiting.size == 1) permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }

    // Once per Activity, and not again after a refusal: a rationale is due exactly then.
    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || isNotificationAsked) return
        val name = Manifest.permission.POST_NOTIFICATIONS
        val isGranted = activity.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED
        if (isGranted || activity.shouldShowRequestPermissionRationale(name)) return
        isNotificationAsked = true
        notificationPermission.launch(name)
    }
}
