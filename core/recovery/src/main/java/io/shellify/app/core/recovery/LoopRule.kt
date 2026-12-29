package io.shellify.app.core.recovery

/**
 * @property crashes how many runs in a row crashed soon after their start
 * @property pid the process of the current run
 * @property activityAt when its first screen opened, 0 while there is none and once the run counts as healthy
 */
internal data class RunState(val crashes: Int = 0, val pid: Int = 0, val activityAt: Long = 0)

/** Decides when crashes are a loop: only crashes that keep the user out of the app count. */
internal object LoopRule {

    const val LIMIT = 3
    const val WINDOW_MS = 30_000L

    fun isLoop(crashes: Int): Boolean = crashes >= LIMIT

    /** @param sinceActivityMs null when the run showed no screen, for example one for a scheduled backup */
    fun afterCrash(crashes: Int, isAppCreated: Boolean, sinceActivityMs: Long?): Int = when {
        // A crash this early hits every start, whatever started the app.
        !isAppCreated -> crashes + 1
        sinceActivityMs == null -> crashes
        sinceActivityMs <= WINDOW_MS -> crashes + 1
        else -> 0
    }

    /** For a run that left no crash report. @param nativeCrashAt when Android saw it crash in native code, null if it did not */
    fun afterSilentEnd(state: RunState, nativeCrashAt: Long?): Int = when {
        state.activityAt == 0L -> state.crashes
        nativeCrashAt != null && nativeCrashAt - state.activityAt <= WINDOW_MS -> state.crashes + 1
        else -> 0
    }
}
