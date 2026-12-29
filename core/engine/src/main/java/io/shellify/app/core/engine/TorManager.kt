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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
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
 * A new identity is a new daemon: that ends every circuit and connection of the old one for certain,
 * while Tor's NEWNYM signal may be delayed and leaves open connections alone.
 *
 * [TorState.Ready] means that our own daemon is connected and Gecko is pointed at the port it reported.
 *
 * TorService is only bound, never started. A started service is sticky, so Android would bring the
 * daemon back after Shellify's process has ended, and refuses to start one from the background.
 *
 * @param managerScope must not be confined to the main thread, because the daemon is asked with blocking calls.
 * @param routing decides whether plain apps depend on the daemon as well.
 */
class TorManager internal constructor(
    private val context: Context,
    private val managerScope: CoroutineScope,
    private val routing: GeckoTorRouting,
    private val daemon: TorDaemonProcess,
) {
    constructor(context: Context, routing: GeckoTorRouting) :
        this(context, CoroutineScope(Dispatchers.IO + SupervisorJob()), routing, LocalTorDaemonProcess(context))

    companion object {
        private const val TAG = "TorManager"
        internal const val CONTROL_PORT = 9051
        internal const val MAX_RESTARTS = 3
        internal const val RESTART_DELAY_MS = 1_000L

        /** A daemon that ran this long was healthy, so its next death starts the count again. */
        internal const val STABLE_AFTER_MS = 60_000L
    }

    private val _torState = MutableStateFlow<TorState>(TorState.Stopped)
    val torState: StateFlow<TorState> = _torState.asStateFlow()

    /** Whether plain Gecko apps go through Tor too, because a Tor app was used in this process. */
    val isSharedByAllApps: StateFlow<Boolean> get() = routing.isTor

    /** Whether a Tor app is open, or is being kept open in the background for its notifications. */
    val hasOpenSessions: Boolean get() = sessions.isNotEmpty()

    /** The SOCKS port of our own daemon while [torState] is [TorState.Ready], for requests that do not go through Gecko. */
    @Volatile
    var socksPort: Int? = null
        private set

    // Tracked by identity, so one that reports its end twice, or two sessions of the same app, can
    // never release Tor while something still needs it.
    private val sessions: MutableSet<Any> = ConcurrentHashMap.newKeySet()

    // The fields below are guarded by this object's monitor: the system reports deaths on the main
    // thread while sessions start and stop the daemon from IO.
    private var torReceiver: BroadcastReceiver? = null
    private var isBound = false
    private var isIdentitySpent = false
    private var restarts = 0
    private var stableJob: Job? = null

    // Starting, confirming, restarting and ending a daemon, of which only the latest may go on.
    private var transition: Job? = null
    private val changing = Mutex()

    // A daemon that has not reported anything yet has nothing to end.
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
     *
     * Unless [keepIdentity] is set, the session shares no circuit with Tor sessions that were closed before
     * it or are opened after it. The state is then no longer [TorState.Ready] when this returns.
     */
    fun ensureStarted(session: Any, keepIdentity: Boolean = true) {
        open(session, keepIdentity)
        managerScope.launch { startIfNeeded() }
    }

    /**
     * Like [ensureStarted], but waits for the first circuit. Returns false if Tor failed or needed longer
     * than [timeoutMs]; [session] stays open either way until it is released.
     */
    suspend fun awaitReady(session: Any, timeoutMs: Long, keepIdentity: Boolean = true): Boolean {
        open(session, keepIdentity)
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
    fun forceStop() = stop(TorState.Stopped)

    /** Like [forceStop], but returns only once the daemon is really gone. */
    suspend fun stopAndAwait() {
        forceStop()
        transition?.join()
    }

    /**
     * Replaces the circuits of all apps. Everything is without a connection until [torState] is
     * [TorState.Ready] again. A daemon that is not connected has no identity to replace.
     */
    @Synchronized
    fun newIdentity() {
        if (_torState.value != TorState.Ready) return
        stopDaemon()
        restarts = 0
        startDaemon()
    }

    @Synchronized
    private fun open(session: Any, keepIdentity: Boolean) {
        if (sessions.isEmpty()) {
            if (isIdentitySpent || !keepIdentity) newIdentity()
            isIdentitySpent = false
        }
        if (!keepIdentity) isIdentitySpent = true
        sessions.add(session)
    }

    @Synchronized
    private fun stopIfUnused() {
        if (sessions.isEmpty()) stop(TorState.Stopped)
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
        if (!canRestart) {
            stop(TorState.Error("Tor process terminated unexpectedly"))
            return
        }
        stopDaemon()
        val delayMs = RESTART_DELAY_MS shl restarts++
        Log.w(TAG, "Tor stopped unexpectedly, restart $restarts of $MAX_RESTARTS in $delayMs ms")
        _torState.value = TorState.Connecting
        startDaemon(delayMs)
    }

    /**
     * Requests a new daemon. It is bound only after the previous one is gone and Gecko was cut off from
     * its port. As the receiver is registered even later, it hears nothing that the previous one had to say.
     */
    @Synchronized
    private fun startDaemon(delayMs: Long = 0L) {
        _torState.value = TorState.Connecting
        change {
            routing.disconnect()
            val isGone = daemon.end()
            delay(delayMs)
            ifCurrent { if (isGone) bindDaemon() else stop(TorState.Error("The previous Tor process did not end")) }
        }
    }

    /**
     * Replaces whatever is still under way with [step], which begins only once that has come to its end.
     * Must be called with the monitor held.
     */
    private fun change(step: suspend () -> Unit) {
        transition?.cancel()
        transition = managerScope.launch { changing.withLock { step() } }
    }

    /** Runs [action] unless the calling [change] was replaced while it waited for the monitor. */
    private suspend fun ifCurrent(action: () -> Unit) {
        val job = currentCoroutineContext().job
        synchronized(this) { if (job.isActive) action() }
    }

    private fun bindDaemon() {
        runCatching {
            registerStatusReceiver()
            isBound = context.bindService(Intent(context, TorService::class.java), torServiceConnection, Context.BIND_AUTO_CREATE)
            check(isBound) { "TorService is not available" }
        }.onFailure {
            Log.e(TAG, "Failed to start TorService", it)
            stop(TorState.Error("Failed to start Tor: ${it.message}"))
        }
    }

    // TorService takes another port without a word if its usual one is in use, for example by Orbot.
    private fun confirmDaemon() = change {
        val port = daemon.socksPort()
        val isConfirmed = port != null && routing.connectTo(port)
        ifCurrent {
            if (isConfirmed) {
                socksPort = port
                _torState.value = TorState.Ready
                stableJob = managerScope.launch {
                    delay(STABLE_AFTER_MS)
                    resetRestarts()
                }
            } else {
                Log.w(TAG, "Tor is running, but its SOCKS port $port could not be used")
                onDaemonLost()
            }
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
                if (_torState.value != TorState.Ready) confirmDaemon()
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
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                onStatus(intent.getStringExtra(TorService.EXTRA_STATUS) ?: return)
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(TorService.ACTION_STATUS),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        torReceiver = receiver
    }

    private fun stop(state: TorState) {
        stopDaemon()
        _torState.value = state
        change {
            routing.disconnect()
            daemon.end()
        }
    }

    private fun stopDaemon() {
        transition?.cancel()
        stableJob?.cancel()
        hasDaemonReported = false
        socksPort = null
        // The receiver goes first so that our own stop is not mistaken for a death.
        torReceiver?.let { receiver ->
            runCatching { context.unregisterReceiver(receiver) }.onFailure { Log.w(TAG, "Failed to unregister receiver", it) }
        }
        torReceiver = null
        if (isBound) runCatching { context.unbindService(torServiceConnection) }.onFailure { Log.w(TAG, "Failed to unbind TorService", it) }
        isBound = false
    }
}
