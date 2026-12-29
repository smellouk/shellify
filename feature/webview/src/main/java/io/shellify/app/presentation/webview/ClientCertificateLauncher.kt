package io.shellify.app.presentation.webview

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.shellify.app.core.clientcert.ClientCertificateManager
import io.shellify.app.core.clientcert.ClientCertificateRequest
import io.shellify.app.core.clientcert.ClientCertificateSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private const val DEFAULT_HTTPS_PORT = 443

/**
 * Connects the open app to [ClientCertificateManager], which shows Android's certificate chooser over the
 * activity. The session outlives a recreated activity, and so does a question that is still open.
 */
internal class ClientCertificateLauncher(
    private val activity: ComponentActivity,
    private val manager: ClientCertificateManager,
    private val session: ClientCertificateSession,
) {
    /** Lets the chooser open while the app is in front, and never over its lock. */
    fun showWhile(isUnlocked: Flow<Boolean>) {
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                try {
                    isUnlocked.distinctUntilChanged().collect { unlocked ->
                        if (unlocked) manager.attach(session, activity) else manager.detach(session, activity)
                    }
                } finally {
                    manager.detach(session, activity)
                }
            }
        }
    }

    /** The app came to the front, so the engines must forget what other apps answered. */
    fun enter() = manager.enter(session)

    fun request(request: ClientCertificateRequest) = manager.request(session, request)

    fun onConnectionRefused(url: String) {
        val address = Uri.parse(url)
        val host = address.host ?: return
        manager.onConnectionFailed(session, host, address.port.takeIf { it > 0 } ?: DEFAULT_HTTPS_PORT)
    }

    /** Call it once the engine is destroyed, or an answer that arrives late would stay in the engine. */
    fun endSession() = manager.endSession(session)
}
