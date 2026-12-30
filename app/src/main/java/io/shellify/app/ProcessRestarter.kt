package io.shellify.app

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.util.Log
import android.widget.Toast
import io.shellify.app.core.audio.AudioCommand
import io.shellify.app.core.engine.GeckoInstallState
import io.shellify.app.presentation.ReopenActivity
import io.shellify.app.presentation.webview.BackgroundAudioService
import io.shellify.app.presentation.webview.BackgroundNotificationService
import io.shellify.app.presentation.webview.ProcessRestart
import io.shellify.app.presentation.webview.WebViewActivity
import io.shellify.core.ui.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Must be created in [Application.onCreate], before the first activity.
 *
 * @param scope must outlive the activity that asks for the restart.
 */
internal class ProcessRestarter(
    private val app: ShellifyApplication,
    private val scope: CoroutineScope,
    private val showBusy: () -> Unit = { Toast.makeText(app, R.string.webview_error_route_busy, Toast.LENGTH_LONG).show() },
    private val killProcess: () -> Unit = { Process.killProcess(Process.myPid()) },
) : ProcessRestart {

    private val openWebApps = MutableStateFlow<Set<Activity>>(emptySet())
    private val startedActivities = MutableStateFlow<Set<Activity>>(emptySet())

    // Main thread only.
    override var isRestarting = false
        private set
    private var isWaiting = false

    init {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                if (activity is WebViewActivity) openWebApps.update { it + activity }
            }

            override fun onActivityStarted(activity: Activity) = startedActivities.update { it + activity }
            override fun onActivityStopped(activity: Activity) = startedActivities.update { it - activity }
            override fun onActivityDestroyed(activity: Activity) = openWebApps.update { it - activity }
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        })
    }

    override fun isUnnoticed(activity: Activity): Boolean =
        (openWebApps.value - activity).isEmpty() && app.downloads.isIdle && app.backupManager.isIdle &&
            !app.geckoEngineManager.installState.value.isBusy && !BackgroundNotificationService.isRunning && !app.torExit.isExiting &&
            // Also while it is paused, because the user can go on from the notification.
            app.backgroundAudio.session.value == null

    override fun restart(activity: Activity, target: Intent) {
        if (isWaiting || isRestarting) return
        isWaiting = true
        scope.launch(Dispatchers.Main) {
            val isIdle = awaitIdle()
            isWaiting = false
            if (!isIdle) {
                Log.w(TAG, "Not restarting: still busy after $BUSY_TIMEOUT_MS ms")
                showBusy()
                return@launch
            }
            isRestarting = true
            // Android would start it again by itself, and it would take the route before the new app can.
            app.stopService(Intent(app, BackgroundNotificationService::class.java))
            // Only now, because the user may listen on if the restart is given up. The page stops before it is closed.
            app.backgroundAudio.control(AudioCommand.STOP)
            app.stopService(Intent(app, BackgroundAudioService::class.java))
            (openWebApps.value - activity).forEach(Activity::finishAndRemoveTask)
            attempt(CLOSE_TIMEOUT_MS) { openWebApps.first { (it - activity).isEmpty() } }
            // Android forgets a screen that has not saved its state yet when the process ends.
            attempt(CLOSE_TIMEOUT_MS) { startedActivities.first { (it - activity).isEmpty() } }
            // Not finished: it keeps the screens below stopped, and Android drops it with the process.
            activity.startActivity(ReopenActivity.intent(activity, target))
            attempt(SAVE_TIMEOUT_MS) {
                app.isolationManager.awaitSaved()
                app.awaitDatabaseWrites()
            }
            attempt(SAVE_TIMEOUT_MS) { app.torManager.stopAndAwait() }
            // Gecko may end the process by itself at this point, so nothing may be left to do.
            attempt(GECKO_TIMEOUT_MS) { app.geckoEngineManager.shutdown() }
            Log.i(TAG, "Ending the process to change the route")
            killProcess()
        }
    }

    /** Ending the process in the middle of a backup, a restore or an installation could leave broken files behind. */
    private suspend fun awaitIdle(): Boolean = withTimeoutOrNull(BUSY_TIMEOUT_MS) {
        app.backupManager.awaitIdle()
        app.geckoEngineManager.installState.first { !it.isBusy }
    } != null

    private val GeckoInstallState.isBusy get() = this is GeckoInstallState.Downloading || this is GeckoInstallState.Installing

    private suspend fun attempt(timeoutMs: Long, step: suspend () -> Unit) {
        runCatching { withTimeoutOrNull(timeoutMs) { step() } ?: Log.w(TAG, "Not finished after $timeoutMs ms") }
            .onFailure { Log.w(TAG, "Could not finish before the process ends", it) }
    }

    private companion object {
        const val TAG = "ProcessRestarter"
        const val BUSY_TIMEOUT_MS = 30_000L

        // Everything after ReopenActivity has started must take less time than it waits.
        const val CLOSE_TIMEOUT_MS = 1_000L
        const val SAVE_TIMEOUT_MS = 2_000L
        const val GECKO_TIMEOUT_MS = 3_000L
    }
}
