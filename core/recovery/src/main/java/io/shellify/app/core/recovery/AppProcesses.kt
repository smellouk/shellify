package io.shellify.app.core.recovery

import android.app.ActivityManager
import android.content.Context
import android.os.Process

internal object AppProcesses {

    /** Ends the other processes of the app, so that nothing writes to its data any more. */
    fun stopOthers(context: Context) {
        context.getSystemService(ActivityManager::class.java).runningAppProcesses.orEmpty()
            .filter { it.uid == Process.myUid() && it.pid != Process.myPid() }
            .forEach { Process.killProcess(it.pid) }
    }
}
