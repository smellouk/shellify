package io.shellify.app

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.os.Bundle
import android.os.Process
import io.shellify.app.core.engine.GeckoInstallState
import io.shellify.app.presentation.ReopenActivity
import io.shellify.app.presentation.webview.TorExit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Must be created in [Application.onCreate], before the first activity. */
internal class TorExitHost(private val app: ShellifyApplication) : TorExit.Host {

    private val openActivities = MutableStateFlow<List<Activity>>(emptyList())
    private val tasksToClose = MutableStateFlow<Set<Int>>(emptySet())
    private val closedTasks = mutableSetOf<Int>()

    // Main thread only.
    private var isQuitting = false

    init {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                openActivities.update { it + activity }
                if (isQuitting) reopenLater(activity)
            }

            override fun onActivityDestroyed(activity: Activity) = openActivities.update { it - activity }
            // Also runs when a rotation or theme change recreates a visible activity. Shellify then stays open, on Tor.
            override fun onActivityStarted(activity: Activity) = tasksToClose.update { it - activity.taskId }
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        })
    }

    private val tasks get() = app.getSystemService(ActivityManager::class.java).appTasks

    override fun hasOpenTasks(): Boolean = tasks.any { it.id !in closedTasks }

    override fun selectTasksToClose() {
        tasksToClose.value = tasks.map { it.id }.toSet()
    }

    override fun closeTasks() {
        val selected = tasksToClose.getAndUpdate { emptySet() }
        tasks.filter { it.id in selected }.forEach {
            closedTasks += it.id
            it.finishAndRemoveTask()
        }
    }

    // Closed tasks are listed until their activities are gone. The newer taskId needs Android 10.
    @Suppress("DEPRECATION")
    private val ActivityManager.AppTask.id get() = taskInfo.persistentId

    override suspend fun awaitWork() {
        app.backupManager.awaitIdle()
        app.geckoEngineManager.installState.first { it !is GeckoInstallState.Downloading && it !is GeckoInstallState.Installing }
    }

    override fun hasDownloads() = !app.downloads.isIdle

    override suspend fun awaitDownloads() = app.downloads.awaitIdle()

    override suspend fun awaitActivitiesClosed() {
        withTimeoutOrNull(CLOSE_TIMEOUT_MS) { openActivities.first { it.isEmpty() } }
    }

    override suspend fun awaitSaved() {
        app.isolationManager.awaitSaved()
        app.awaitDatabaseWrites()
    }

    override suspend fun quitGecko() = withContext(Dispatchers.Main) {
        isQuitting = true
        openActivities.value.forEach(::reopenLater)
        app.geckoEngineManager.shutdown()
    }

    // Android drops an activity whose process ends while it is in front.
    private fun reopenLater(activity: Activity) {
        activity.startActivity(ReopenActivity.intent(activity, activity.intent))
        activity.finish()
    }

    override fun killProcess() = Process.killProcess(Process.myPid())

    private companion object {
        const val CLOSE_TIMEOUT_MS = 5_000L
    }
}
