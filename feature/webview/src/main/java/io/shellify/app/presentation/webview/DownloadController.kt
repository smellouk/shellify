package io.shellify.app.presentation.webview

import android.content.Context
import android.util.Log
import android.widget.Toast
import androidx.annotation.StringRes
import io.shellify.app.core.download.DownloadRequest
import io.shellify.app.core.download.PublicDownloadStore
import io.shellify.core.ui.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Runs downloads and tells the user how they went. Lives as long as the process, so closing the web
 * app does not cancel a download that no longer needs its page.
 */
class DownloadController(
    context: Context,
    private val store: PublicDownloadStore,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
) {
    private val context = context.applicationContext
    private var toast: Toast? = null
    private val running = MutableStateFlow(0)

    val isPermissionNeeded: Boolean get() = store.isPermissionNeeded

    val isIdle: Boolean get() = running.value == 0

    /** Returns once no download is running, because ending the process would cut it off. */
    suspend fun awaitIdle() {
        running.first { it == 0 }
    }

    fun start(request: DownloadRequest) {
        running.update { it + 1 }
        scope.launch {
            show(R.string.webview_download_started, request.fileName)
            try {
                val savedName = store.save(request)
                show(R.string.webview_download_saved, savedName)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The exception text can contain the address, which must not end up in the log.
                Log.w("DownloadController", "Download failed: ${e.javaClass.simpleName}")
                show(R.string.webview_download_failed, request.fileName)
            }
        }.invokeOnCompletion { running.update { it - 1 } }
    }

    fun onPermissionDenied(request: DownloadRequest) {
        request.discard()
        show(R.string.webview_download_permission_denied, request.fileName)
    }

    // Replaces the previous message; queued toasts would lag behind short downloads.
    private fun show(@StringRes message: Int, fileName: String) {
        toast?.cancel()
        toast = Toast.makeText(context, context.getString(message, fileName), Toast.LENGTH_LONG).also { it.show() }
    }
}
