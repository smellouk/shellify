package io.shellify.app.presentation.webview

import android.util.Log
import io.shellify.app.core.engine.TorManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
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

        fun hasDownloads(): Boolean

        /**
         * Waits for downloads that go on without their page. Call it after the activities are closed: that
         * ends the downloads of Tor apps, so a request to stop Tor does not have to wait for them.
         */
        suspend fun awaitDownloads()

        /** Waits for what the activities wrote to reach the disk. */
        suspend fun awaitSaved()

        /** From here on there is no way back, so whatever is opened now must open again in the new process. */
        suspend fun quitGecko()
        fun killProcess()
    }

    /** From now on nothing may be started any more, not even to keep notifications coming. */
    val isExiting: Boolean get() = exiting.value
    private val exiting = MutableStateFlow(false)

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
            host.awaitDownloads()
            // The user may have come back in the meantime.
            if (isUnused() && startExiting()) end()
        }
    }

    /**
     * Closes everything and ends the process because the user asked for it, unless the user opens Shellify
     * again meanwhile. [onStopping] runs in both cases, just before the end.
     *
     * A download can take minutes. Shellify is closed but not exiting while it waits for one, so it can be
     * used, and closed with another request, as usual.
     */
    fun exitNow(onStopping: () -> Unit) {
        if (!startExiting()) {
            // The process is about to end. If it stays after all, this request has ended as well.
            scope.launch {
                exiting.first { !it }
                onStopping()
            }
            return
        }
        // The work can take minutes, and what the user opens meanwhile must stay open.
        host.selectTasksToClose()
        scope.launch {
            host.awaitWork()
            host.closeTasks()
            host.awaitActivitiesClosed()
            if (host.hasDownloads()) {
                exiting.value = false
                host.awaitDownloads()
                if (!isUnused() || !startExiting()) {
                    onStopping()
                    return@launch
                }
            }
            end(onStopping)
        }
    }

    private fun isUnused() = torManager.isSharedByAllApps.value && !torManager.hasOpenSessions && !host.hasOpenTasks()

    /** Only one caller gets true, so that several waiting requests cannot end the process twice. */
    private fun startExiting(): Boolean = exiting.compareAndSet(expect = false, update = true)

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
        exiting.value = false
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
