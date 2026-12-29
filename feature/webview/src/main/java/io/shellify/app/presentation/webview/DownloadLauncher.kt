package io.shellify.app.presentation.webview

import android.Manifest
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import io.shellify.app.core.download.DownloadRequest

/**
 * Starts downloads for one Activity, asking for the storage permission first on Android 8 and 9.
 * Create it before the Activity is started.
 */
internal class DownloadLauncher(
    activity: ComponentActivity,
    private val downloads: () -> DownloadController,
) {
    private val waiting = mutableListOf<DownloadRequest>()

    private val permission = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
        val requests = waiting.toList()
        waiting.clear()
        requests.forEach { if (isGranted) downloads().start(it) else downloads().onPermissionDenied(it) }
    }

    fun launch(request: DownloadRequest) {
        if (!downloads().isPermissionNeeded) {
            downloads().start(request)
            return
        }
        waiting += request
        if (waiting.size == 1) permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }
}
