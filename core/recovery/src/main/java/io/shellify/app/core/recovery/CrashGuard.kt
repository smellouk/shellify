package io.shellify.app.core.recovery

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import io.shellify.app.core.backup.RestoreMarker

/**
 * Notices when the app crashes at every start and then opens the recovery screen instead of the screen that was asked
 * for. Lives in the main process; the recovery screen has its own process, where nothing of the app is loaded.
 */
class CrashGuard(
    private val app: Application,
    private val recoveryScreen: Class<out Activity>,
) {
    private val files = RecoveryFiles(app)
    private var isAppCreated = false
    private var activityAt = 0L

    /** True when the app must leave its data alone in this run. */
    var isRecoveryNeeded = false
        private set

    /** Call as early as possible: what crashes before is not noticed. */
    fun install() {
        val crashes = crashesSoFar()
        files.runState = RunState(crashes, Process.myPid())
        // The way out when the recovery screen itself cannot open. Else nothing at all would.
        val canOpen = files.failedOpenings < LoopRule.LIMIT
        isRecoveryNeeded = canOpen && (LoopRule.isLoop(crashes) || files.isSettingsDamaged || files.journal.exists())
        if (!canOpen) files.failedOpenings = 0
        recordCrashes()
        app.registerActivityLifecycleCallbacks(FirstActivity())
    }

    fun onAppCreated() {
        isAppCreated = true
    }

    /** For a damaged settings file that did not crash the app. The next start opens the recovery screen. */
    fun onSettingsDamaged() {
        files.isSettingsDamaged = true
    }

    /** Runs [load]. A crash in the libraries takes the process down without a trace, except for the one left here. */
    fun loadGecko(load: () -> Unit) {
        files.isGeckoLoading = true
        load()
        files.isGeckoLoading = false
    }

    private fun crashesSoFar(): Int {
        val last = files.runState
        if (files.isGeckoLoading) {
            files.isGeckoLoading = false
            files.addCrash(CrashRecord(System.currentTimeMillis(), appVersion(), isNative = true, trace = GECKO_LOADING))
            return last.crashes + 1
        }
        val nativeCrashAt = if (last.activityAt > 0) NativeCrashes(app).crashTime(last.pid) else null
        return LoopRule.afterSilentEnd(last, nativeCrashAt)
    }

    private fun recordCrashes() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val sinceActivity = if (activityAt > 0) SystemClock.elapsedRealtime() - activityAt else null
                val crashes = LoopRule.afterCrash(files.runState.crashes, isAppCreated, sinceActivity)
                files.runState = RunState(crashes)
                files.addCrash(CrashRecord.of(error, System.currentTimeMillis(), appVersion()))
            } catch (_: Throwable) {
                // The crash itself matters more than the record of it.
            } finally {
                previous?.uncaughtException(thread, error)
            }
        }
    }

    private fun appVersion(): String =
        runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull().orEmpty()

    private fun onFirstActivity() {
        activityAt = SystemClock.elapsedRealtime()
        files.runState = files.runState.copy(activityAt = System.currentTimeMillis())
        Handler(Looper.getMainLooper()).postDelayed(::onHealthy, LoopRule.WINDOW_MS)
    }

    private fun onHealthy() {
        files.runState = RunState(crashes = 0, pid = Process.myPid())
        files.failedOpenings = 0
        RestoreMarker(app).clear()
    }

    private fun openRecovery(activity: Activity) {
        files.failedOpenings++
        app.startActivity(Intent(app, recoveryScreen).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        activity.finish()
        // Before the screen that was asked for touches the data.
        Process.killProcess(Process.myPid())
    }

    private inner class FirstActivity : Application.ActivityLifecycleCallbacks {

        override fun onActivityPreCreated(activity: Activity, savedInstanceState: Bundle?) = onCreating(activity)

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) onCreating(activity)
        }

        private fun onCreating(activity: Activity) {
            if (isRecoveryNeeded) return openRecovery(activity)
            if (activityAt == 0L) onFirstActivity()
        }

        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    internal companion object {
        const val GECKO_LOADING = "libxul.so (loading)"
    }
}
