package io.shellify.app.core.engine

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.os.IBinder
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.freehaven.tor.control.TorControlConnection
import org.torproject.jni.TorService
import java.util.concurrent.ConcurrentHashMap

/**
 * Runs the Tor daemon and exposes [torState] to the UI.
 *
 * The daemon starts with the first Tor session. Once a Tor app was let in, all Gecko apps depend on
 * it until the process ends (see [GeckoTorRouting]), so it then keeps running after the last session
 * has closed, and is restarted when it dies. If it gives up, everything stays without a connection
 * until [retry].
 *
 * TorService is only bound, never started. A started service is sticky, so Android would bring the
 * daemon back after Shellify's process has ended, and refuses to start one from the background.
 *
 * @param controlConnection injected for testability; defaults to null.
 * @param testScope optional coroutine scope for unit tests; production uses an IO-dispatched scope.
 * @param routing decides whether plain apps depend on the daemon as well.
 */
class TorManager(
    private val context: Context,
    private val controlConnection: TorControlConnection? = null,
    testScope: CoroutineScope? = null,
    private val routing: GeckoTorRouting = GeckoTorRouting(),
) {

    companion object {
        private const val TAG = "TorManager"
        internal const val CONTROL_PORT = 9051
        internal const val MAX_RESTARTS = 3
        internal const val RESTART_DELAY_MS = 1_000L

        /** A daemon that ran this long was healthy, so its next death starts the count again. */
        internal const val STABLE_AFTER_MS = 60_000L
    }

    private val managerScope: CoroutineScope = testScope
        ?: CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val _torState = MutableStateFlow<TorState>(TorState.Stopped)
    val torState: StateFlow<TorState> = _torState.asStateFlow()

    /** Whether plain Gecko apps go through Tor too, because a Tor app was used in this process. */
    val isSharedByAllApps: StateFlow<Boolean> get() = routing.isTor

    /** Whether a Tor app is open, or is being kept open in the background for its notifications. */
    val hasOpenSessions: Boolean get() = sessions.isNotEmpty()

    // Tracked by identity, so one that reports its end twice, or two sessions of the same app, can
    // never release Tor while something still needs it.
    private val sessions: MutableSet<Any> = ConcurrentHashMap.newKeySet()

    // The fields below are guarded by this object's monitor: the system reports deaths on the main
    // thread while sessions start and stop the daemon from IO.
    private var torReceiver: BroadcastReceiver? = null
    private var isBound = false
    private var restarts = 0
    private var restartJob: Job? = null
    private var stableJob: Job? = null

    // The previous daemon may still announce its end after a new one was requested.
    private var hasDaemonReported = false

    /**
     * Reports the death of the :tor process, which is not announced by a broadcast.
     * Internal so unit tests can call it directly.
     */
    internal val torServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) = Unit

        override fun onServiceDisconnected(name: ComponentName) = onDaemonLost()
    }

    /**
     * Keeps Tor running until [release] is called with the same [session], starting it if necessary.
     * [session] counts as open as soon as this returns; the daemon follows asynchronously.
     */
    fun ensureStarted(session: Any) {
        sessions.add(session)
        managerScope.launch { startIfNeeded() }
    }

    /**
     * Like [ensureStarted], but waits for the first circuit. Returns false if Tor failed or needed longer
     * than [timeoutMs]; [session] stays open either way until it is released.
     */
    suspend fun awaitReady(session: Any, timeoutMs: Long): Boolean {
        sessions.add(session)
        startIfNeeded()
        return withTimeoutOrNull(timeoutMs) { torState.first { it is TorState.Ready || it is TorState.Error } } is TorState.Ready
    }

    /** Replaces a daemon that failed or hangs. A daemon that is connected is left alone. */
    fun retry() {
        managerScope.launch { restartUnlessReady() }
    }

    /**
     * Ends [session]. Safe to call more than once. The daemon stops with the last one only if no Tor app
     * was let in, for example because it was closed while still connecting.
     */
    fun release(session: Any) {
        sessions.remove(session)
        managerScope.launch { if (!routing.settledIsTor()) stopIfUnused() }
    }

    /**
     * Stops the daemon at once, for the panic wipe and before the process is ended. The route stays
     * on Tor, so everything loses its connection rather than going out directly.
     */
    @Synchronized
    fun forceStop() = stop()

    /** Sends NEWNYM to rotate the Tor circuit. Failure sets [torState] to [TorState.Error]. */
    fun newIdentity() {
        val conn = controlConnection ?: return
        managerScope.launch {
            runCatching { conn.signal("NEWNYM") }
                .onFailure { _torState.value = TorState.Error("NEWNYM failed: ${it.message}") }
        }
    }

    @Synchronized
    private fun stopIfUnused() {
        if (sessions.isEmpty()) stop()
    }

    @Synchronized
    private fun startIfNeeded() {
        if (_torState.value == TorState.Ready || _torState.value == TorState.Connecting) return
        restarts = 0
        startDaemon()
    }

    @Synchronized
    private fun restartUnlessReady() {
        if (_torState.value == TorState.Ready) return
        stopDaemon()
        restarts = 0
        startDaemon()
    }

    @Synchronized
    private fun onDaemonLost() {
        // A daemon that nobody needs any more was stopped, and reports nothing.
        val canRestart = isBound && restarts < MAX_RESTARTS
        stopDaemon()
        if (!canRestart) {
            _torState.value = TorState.Error("Tor process terminated unexpectedly")
            return
        }
        val delayMs = RESTART_DELAY_MS shl restarts++
        Log.w(TAG, "Tor stopped unexpectedly, restart $restarts of $MAX_RESTARTS in $delayMs ms")
        _torState.value = TorState.Connecting
        restartJob = managerScope.launch {
            delay(delayMs)
            restartIfWanted(coroutineContext.job)
        }
    }

    // The restart may have waited for the monitor while stopDaemon() ran, too late to be interrupted by its cancellation.
    @Synchronized
    private fun restartIfWanted(restart: Job) {
        if (restart.isActive) startDaemon()
    }

    @Synchronized
    private fun startDaemon() {
        _torState.value = TorState.Connecting
        hasDaemonReported = false
        registerStatusReceiver()
        runCatching {
            isBound = context.bindService(Intent(context, TorService::class.java), torServiceConnection, Context.BIND_AUTO_CREATE)
            check(isBound) { "TorService is not available" }
        }.onFailure {
            Log.e(TAG, "Failed to start TorService", it)
            _torState.value = TorState.Error("Failed to start Tor: ${it.message}")
        }
    }

    /** Internal so unit tests can play the daemon. */
    @Synchronized
    internal fun onStatus(status: String) {
        when (status) {
            TorService.STATUS_STARTING -> {
                hasDaemonReported = true
                _torState.value = TorState.Connecting
            }
            TorService.STATUS_ON -> {
                hasDaemonReported = true
                _torState.value = TorState.Ready
                stableJob?.cancel()
                stableJob = managerScope.launch {
                    delay(STABLE_AFTER_MS)
                    resetRestarts()
                }
            }
            // STOPPING is the last word of a daemon that ended by itself: being bound, it is never destroyed.
            TorService.STATUS_STOPPING, TorService.STATUS_OFF -> if (hasDaemonReported) onDaemonLost()
        }
    }

    @Synchronized
    private fun resetRestarts() {
        restarts = 0
    }

    private fun registerStatusReceiver() {
        if (torReceiver != null) return

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                onStatus(intent.getStringExtra(TorService.EXTRA_STATUS) ?: return)
            }
        }
        runCatching {
            ContextCompat.registerReceiver(
                context,
                receiver,
                IntentFilter(TorService.ACTION_STATUS),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            // Assigned only on success, so the next start tries again instead of waiting for
            // broadcasts that never come.
            torReceiver = receiver
        }.onFailure {
            Log.e(TAG, "Failed to register TorService receiver", it)
            _torState.value = TorState.Error("Failed to listen for Tor status: ${it.message}")
        }
    }

    private fun stop() {
        stopDaemon()
        _torState.value = TorState.Stopped
    }

    private fun stopDaemon() {
        restartJob?.cancel()
        stableJob?.cancel()
        hasDaemonReported = false
        // The receiver goes first so that our own stop is not mistaken for a death.
        torReceiver?.let { receiver ->
            runCatching { context.unregisterReceiver(receiver) }.onFailure { Log.w(TAG, "Failed to unregister receiver", it) }
        }
        torReceiver = null
        if (isBound) runCatching { context.unbindService(torServiceConnection) }.onFailure { Log.w(TAG, "Failed to unbind TorService", it) }
        isBound = false
    }
}
