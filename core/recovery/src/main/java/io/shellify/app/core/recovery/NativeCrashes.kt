package io.shellify.app.core.recovery

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi

/** Crashes outside of Kotlin code. The app cannot record them itself, Android does from version 11 on. */
internal class NativeCrashes(private val context: Context) {

    /** When the process [pid] of the app crashed, null when it ended in another way. */
    fun crashTime(pid: Int): Long? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return exits(pid).firstOrNull { it.reason in CRASHES }?.timestamp
    }

    /** The latest crash of the main process in native code. */
    fun latest(): CrashRecord? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val exit = exits(pid = 0).firstOrNull {
            it.processName == context.packageName && it.reason == ApplicationExitInfo.REASON_CRASH_NATIVE
        } ?: return null
        val trace = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { exit.traceInputStream?.use { Tombstone.crashedThread(it.readBytes()) } }.getOrNull()
        } else {
            null
        }
        return CrashRecord(exit.timestamp, appVersion = "", isNative = true, trace = trace.orEmpty().joinToString("\n"))
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun exits(pid: Int): List<ApplicationExitInfo> = runCatching {
        context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(context.packageName, pid, MAX_EXITS)
    }.getOrDefault(emptyList())

    private companion object {
        const val MAX_EXITS = 16

        @RequiresApi(Build.VERSION_CODES.R)
        val CRASHES = listOf(
            ApplicationExitInfo.REASON_CRASH,
            ApplicationExitInfo.REASON_CRASH_NATIVE,
            ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
        )
    }
}
