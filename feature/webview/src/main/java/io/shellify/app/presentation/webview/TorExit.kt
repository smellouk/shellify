package io.shellify.app.presentation.webview

import android.util.Log
import io.shellify.app.core.engine.TorManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Ends the process once Tor is no longer wanted. That is the only way to give the other GeckoView apps
 * a direct connection again, because the route is never switched back in a running process.
 *
 * @param scope must outlive the service that asks for the exit, because that service stops on the way.
 */
class TorExit(
    private val torManager: TorManager,
    private val host: Host,
    private val scope: CoroutineScope,
) {
    /** What only the application can see or do. */
    interface Host {
        /** Whether Shellify is open or still listed in the recent apps. Tasks closed by [closeTasks] do not count. */
        fun hasOpenTasks(): Boolean

        /** Remembers the open tasks for [closeTasks]. A task the user returns to afterwards is left out again. */
        fun selectTasksToClose()
        fun closeTasks()

        /** Waits a moment for closing activities, which still hold their Tor sessions. */
        suspend fun awaitActivitiesClosed()

        /** Waits for work that must not be cut off, such as a backup. */
        suspend fun awaitWork()

        /** Waits for what the activities wrote to reach the disk. */
        suspend fun awaitSaved()

        /** From here on there is no way back, so whatever is opened now must open again in the new process. */
        suspend fun quitGecko()
        fun killProcess()
    }

    /** From now on nothing may be started any more, not even to keep notifications coming. */
    @Volatile
    var isExiting = false
        private set

    /**
     * Ends the process if it is on Tor although no Tor app is left, neither open nor in the background,
     * and the user has closed Shellify. Otherwise nothing happens.
     */
    fun exitIfUnused() {
        scope.launch {
            if (!torManager.isSharedByAllApps.value || host.hasOpenTasks()) return@launch
            host.awaitActivitiesClosed()
            if (!isUnused()) return@launch
            host.awaitWork()
            // The user may have come back in the meantime.
            if (isUnused() && startExiting()) end()
        }
    }

    /**
     * Closes everything and ends the process because the user asked for it, unless the user opens Shellify
     * again meanwhile. [onStopping] runs in both cases, just before the end.
     */
    fun exitNow(onStopping: () -> Unit) {
        if (!startExiting()) return
        // The work can take minutes, and what the user opens meanwhile must stay open.
        host.selectTasksToClose()
        scope.launch {
            host.awaitWork()
            host.closeTasks()
            host.awaitActivitiesClosed()
            end(onStopping)
        }
    }

    private fun isUnused() = torManager.isSharedByAllApps.value && !torManager.hasOpenSessions && !host.hasOpenTasks()

    @Synchronized
    private fun startExiting(): Boolean = !isExiting.also { isExiting = true }

    private suspend fun end(onStopping: () -> Unit = {}) {
        attempt(SAVE_TIMEOUT_MS) { host.awaitSaved() }
        if (host.hasOpenTasks()) {
            onStopping()
            stay()
            return
        }
        torManager.stopAndAwait()
        onStopping()
        if (host.hasOpenTasks()) {
            // All apps still depend on Tor, which has just been stopped.
            torManager.retry()
            stay()
            return
        }
        // Gecko may end the process by itself at this point, so nothing may be left to do.
        attempt(GECKO_TIMEOUT_MS) { host.quitGecko() }
        Log.i(TAG, "Ending the process to leave Tor")
        host.killProcess()
    }

    private fun stay() {
        Log.i(TAG, "Shellify was opened again, so the process stays on Tor")
        isExiting = false
    }

    private suspend fun attempt(timeoutMs: Long, step: suspend () -> Unit) {
        runCatching { withTimeoutOrNull(timeoutMs) { step() } ?: Log.w(TAG, "Not finished after $timeoutMs ms") }
            .onFailure { Log.w(TAG, "Could not finish before the process ends", it) }
    }

    internal companion object {
        private const val TAG = "TorExit"
        const val SAVE_TIMEOUT_MS = 5_000L
        const val GECKO_TIMEOUT_MS = 5_000L
    }
}
