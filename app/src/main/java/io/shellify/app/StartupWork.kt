package io.shellify.app

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Process

/** What [ShellifyApplication.onCreate] has to do, because Android runs it in every process of the app. */
internal data class StartupWork(val shouldLoadGecko: Boolean, val isMainProcess: Boolean) {

    companion object {
        // As declared in the manifest.
        private val PROCESSES_WITHOUT_GECKO = listOf(":tor", ":reopen", ":recovery")

        /**
         * All other processes besides the main one belong to GeckoView and need its libraries. An unknown
         * name counts as one of them, because without its libraries GeckoView would not work at all.
         */
        fun of(packageName: String, processName: String?) = StartupWork(
            shouldLoadGecko = PROCESSES_WITHOUT_GECKO.none { processName == packageName + it },
            isMainProcess = processName == packageName,
        )
    }
}

internal fun Context.currentProcessName(): String? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        Application.getProcessName()
    } else {
        getSystemService(ActivityManager::class.java).runningAppProcesses.orEmpty()
            .firstOrNull { it.pid == Process.myPid() }?.processName
    }
