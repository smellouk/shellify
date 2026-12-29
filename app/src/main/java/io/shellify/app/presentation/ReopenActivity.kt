package io.shellify.app.presentation

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Process
import androidx.activity.ComponentActivity
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Waits, in a process of its own, for the end of the main process and then opens [EXTRA_TARGET] in a new one.
 * If several are waiting, the latest wins, because that is what the user saw on top.
 */
class ReopenActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val endingProcess = intent.getIntExtra(EXTRA_PROCESS, 0)
        lifecycleScope.launch {
            withTimeoutOrNull(TIMEOUT_MS) { awaitEnd(endingProcess) } ?: run {
                Process.killProcess(endingProcess)
                awaitEnd(endingProcess)
            }
            IntentCompat.getParcelableExtra(intent, EXTRA_TARGET, Intent::class.java)?.let(::startActivity)
            finish()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    private suspend fun awaitEnd(process: Int) {
        val manager = getSystemService(ActivityManager::class.java)
        while (manager.runningAppProcesses.orEmpty().any { it.pid == process }) delay(POLL_MS)
    }

    companion object {
        private const val EXTRA_TARGET = "target"
        private const val EXTRA_PROCESS = "process"
        private const val POLL_MS = 50L

        // Longer than the exit gives Gecko to quit.
        private const val TIMEOUT_MS = 8_000L

        /** For the process that is about to end. */
        fun intent(context: Context, target: Intent): Intent = Intent(context, ReopenActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(EXTRA_PROCESS, Process.myPid())
            .putExtra(EXTRA_TARGET, Intent(target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
