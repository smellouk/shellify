package io.shellify.app.presentation.webview

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

/**
 * Asks for the notification permission of Android 13 and later when something in one Activity needs a
 * notification to be seen. Nothing waits for the answer. Create it before the Activity is started.
 */
internal class NotificationPermissionRequest(private val activity: ComponentActivity, onGranted: () -> Unit) {
    private val launcher =
        activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted -> if (isGranted) onGranted() }
    private var isAsked = false

    /** Once per Activity, and not again after a refusal: a rationale is due exactly then. */
    fun askOnce() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || isAsked) return
        val name = Manifest.permission.POST_NOTIFICATIONS
        val isGranted = activity.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED
        if (isGranted || activity.shouldShowRequestPermissionRationale(name)) return
        isAsked = true
        launcher.launch(name)
    }
}
