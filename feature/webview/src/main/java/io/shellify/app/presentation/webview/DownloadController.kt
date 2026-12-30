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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** [total] is null when the site did not say how large the file is. Sizes are in bytes. */
data class RunningDownload(val id: Int, val fileName: String, val written: Long = 0, val total: Long? = null)

/**
 * Runs downloads and tells the user how they went. Lives as long as the process, so closing the web
 * app does not cancel a download that no longer needs its page.
 */
class DownloadController(
    context: Context,
    private val store: PublicDownloadStore,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    private val notifications: DownloadNotifications = DownloadNotifications(context),
    private val keepAlive: () -> Unit = { DownloadService.start(context.applicationContext) },
) {
    private val context = context.applicationContext
    private var toast: Toast? = null
    private var lastId = 0
    private val _running = MutableStateFlow(emptyList<RunningDownload>())

    /** What [DownloadService] shows. */
    val running: StateFlow<List<RunningDownload>> = _running.asStateFlow()

    val isPermissionNeeded: Boolean get() = store.isPermissionNeeded

    val isIdle: Boolean get() = _running.value.isEmpty()

    /** Returns once no download is running, because ending the process would cut it off. */
    suspend fun awaitIdle() {
        _running.first { it.isEmpty() }
    }

    fun start(request: DownloadRequest) {
        val id = ++lastId
        _running.update { it + RunningDownload(id, request.fileName) }
        keepAlive()
        scope.launch {
            show(R.string.webview_download_started, request.fileName)
            try {
                val savedName = store.save(request) { written, total -> onProgress(id, written, total) }
                show(R.string.webview_download_saved, savedName)
                notifications.showSaved(savedName)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The exception text can contain the address, which must not end up in the log.
                Log.w("DownloadController", "Download failed: ${e.javaClass.simpleName}")
                show(R.string.webview_download_failed, request.fileName)
                notifications.showFailed(request.fileName)
            }
        }.invokeOnCompletion { _running.update { all -> all.filter { it.id != id } } }
    }

    private fun onProgress(id: Int, written: Long, total: Long?) =
        _running.update { all -> all.map { if (it.id == id) it.copy(written = written, total = total) else it } }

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
