package io.shellify.app.presentation.webview

import android.app.Activity
import android.content.Intent

/**
 * Restarts Shellify for an app whose route the running process cannot take: all Gecko apps of a process share one,
 * and the first of them has decided it.
 */
interface ProcessRestart {
    /**
     * Whether a restart that [activity] asks for costs the user nothing: no other web app is open, and no
     * download, backup, installation, background notification or background audio (playing or paused) is under way.
     */
    fun isUnnoticed(activity: Activity): Boolean

    /** True once nothing can stop the restart any more. [BackgroundNotificationService] must not start again then. */
    val isRestarting: Boolean

    /**
     * Ends the process, and opens [target] in a new one. Repeated calls do nothing. If a backup or an installation
     * is still running after half a minute, nothing happens but a message, and the user can try again.
     */
    fun restart(activity: Activity, target: Intent)
}
