package io.shellify.app

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.os.Bundle
import android.os.Process
import io.shellify.app.core.engine.GeckoInstallState
import io.shellify.app.presentation.webview.TorExit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Must be created in [Application.onCreate], before the first activity. */
internal class TorExitHost(private val app: ShellifyApplication) : TorExit.Host {

    private val openActivities = MutableStateFlow(0)

    init {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = openActivities.update { it + 1 }
            override fun onActivityDestroyed(activity: Activity) = openActivities.update { it - 1 }
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        })
    }

    private val tasks get() = app.getSystemService(ActivityManager::class.java).appTasks

    override fun hasOpenTasks(): Boolean = tasks.isNotEmpty()

    override fun closeTasks() = tasks.forEach { it.finishAndRemoveTask() }

    override suspend fun awaitWork() {
        app.backupManager.awaitIdle()
        app.geckoEngineManager.installState.first { it !is GeckoInstallState.Downloading && it !is GeckoInstallState.Installing }
    }

    override suspend fun awaitActivitiesClosed() {
        withTimeoutOrNull(CLOSE_TIMEOUT_MS) { openActivities.first { it == 0 } }
    }

    override suspend fun awaitSaved() {
        app.isolationManager.awaitSaved()
        app.awaitDatabaseWrites()
    }

    override suspend fun quitGecko() = withContext(Dispatchers.Main) { app.geckoEngineManager.shutdown() }

    override fun killProcess() = Process.killProcess(Process.myPid())

    private companion object {
        const val CLOSE_TIMEOUT_MS = 5_000L
    }
}
