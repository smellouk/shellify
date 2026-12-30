package io.shellify.app

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Intent
import android.os.Process
import io.shellify.app.presentation.MainActivity
import io.shellify.app.presentation.ReopenActivity

/** Starts the app anew after a restore, because the sign-ins of websites can only be replaced while no engine runs. */
internal class AppRestart(private val app: ShellifyApplication) {

    suspend fun restart() {
        app.awaitDatabaseWrites()
        val openTasks = app.getSystemService(ActivityManager::class.java).appTasks
        val home = Intent.makeRestartActivityTask(ComponentName(app, MainActivity::class.java))
            .putExtra(MainActivity.EXTRA_AFTER_RESTORE, true)
        app.startActivity(ReopenActivity.intent(app, home))
        // Also open web apps: they are from before the restore.
        openTasks.forEach { it.finishAndRemoveTask() }
        Process.killProcess(Process.myPid())
    }
}
