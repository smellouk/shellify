package io.shellify.app.core.engine

import android.util.Log
import androidx.annotation.MainThread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

enum class AdBlockTask { INSTALL, UPDATE, REMOVE }

enum class AdBlockFailure { NETWORK, REJECTED, NEW_PERMISSIONS, INCOMPATIBLE, ROUTE_ACTIVE, INTERRUPTED, NOT_RESTORED, UNKNOWN }

data class AdBlockAddonState(
    /** The ad blocker in use, or null for the built-in one. */
    val choice: AdBlockAddon? = null,
    /** Versions of the installed add-ons. */
    val installed: Map<AdBlockAddon, String> = emptyMap(),
    val work: Work? = null,
    /** The last thing that went wrong. */
    val failure: Failure? = null,
    /** Set right after a check that found nothing newer, or that could not reach Mozilla: Gecko answers both alike. */
    val nothingNewer: AdBlockAddon? = null,
    /** An app with Tor or a proxy was opened, so no add-on runs until the process ends. */
    val isPausedByRoute: Boolean = false,
) {
    data class Work(val addon: AdBlockAddon, val task: AdBlockTask)
    data class Failure(val addon: AdBlockAddon, val reason: AdBlockFailure)
}

/**
 * Installs the ad blocker that the user chose for GeckoView and decides when it runs.
 *
 * An add-on belongs to the Gecko runtime, so it cannot be on for one app and off for another at the
 * same time. It follows the ad-block switch of the app in front ([follow]); the Gecko apps behind it
 * get the same meanwhile. At most one add-on is on: another one is turned off first. Once an app with Tor
 * or a proxy opens all are off until the process ends: their own requests, such as filter list updates, are then never
 * in question.
 *
 * All members are to be used on the main thread. Nothing here may keep a page from loading.
 */
class AdBlockAddonManager internal constructor(
    private val store: AdBlockAddonStore,
    private val record: AdBlockAddonRecord,
    private val scope: CoroutineScope,
) : GeckoRouting.Guard {

    private val changing = Mutex()

    private val _state = MutableStateFlow(recorded())
    val state: StateFlow<AdBlockAddonState> = _state.asStateFlow()

    init {
        store.isAccepted = { !isPausedByRoute && !isCancelled }
    }

    /** Whether there is, or may be, an add-on in Gecko's profile. */
    val hasAddons: Boolean get() = record.installed.isNotEmpty() || record.unfinished != null

    private val isPausedByRoute get() = _state.value.isPausedByRoute

    private var isWanted = true

    /** What Gecko was last told, or null while unknown: it remembers the state from the last process. */
    private var applied: Target? = null

    private var working: Job? = null
    private var isCancelled = false

    /** The only add-on that may be on, or null for none. */
    private data class Target(val addon: AdBlockAddon?)

    /** The choice as a backup keeps it. */
    val savedChoice: AdBlockAddon? get() = record.choice ?: record.missing

    /**
     * Corrects the record from the files in Gecko's profile: the two can be deleted or restored apart from
     * each other, and an add-on that nobody knows of would keep running, also next to Tor. To be called
     * when the process starts, and never from Gecko's own processes, which must not write the record.
     */
    @MainThread
    fun checkProfile() {
        val found = record.inProfile()
        val known = record.installed
        if (known.keys == found) return
        record.installed = known.filterKeys { it in found }
        if (record.choice !in found) record.choice = null
        if (record.unfinished == null) record.unfinished = (found - known.keys).firstOrNull()
        applied = null
        showRecord()
    }

    /**
     * Takes the choice over from a backup. An add-on that is not installed here is not downloaded, because
     * only the user may start that; the settings say that it is missing. Does not start Gecko.
     */
    @MainThread
    fun restore(addon: AdBlockAddon?) {
        checkProfile()
        val isUsable = addon == null || addon in record.installed
        record.choice = addon.takeIf { isUsable }
        record.missing = addon.takeUnless { isUsable }
        showRecord()
    }

    private fun showRecord() = _state.update { recorded().copy(work = it.work, isPausedByRoute = it.isPausedByRoute) }

    private fun recorded(): AdBlockAddonState {
        val interrupted = record.unfinished?.let { AdBlockAddonState.Failure(it, AdBlockFailure.INTERRUPTED) }
        val missing = record.missing?.let { AdBlockAddonState.Failure(it, AdBlockFailure.NOT_RESTORED) }
        return AdBlockAddonState(choice = record.choice, installed = record.installed, failure = interrupted ?: missing)
    }

    /**
     * Uses [addon] from now on, or the built-in ad blocker for null. An add-on that is missing is
     * installed first; if that fails or is cancelled, the ad blocker from before stays in use.
     */
    @MainThread
    fun choose(addon: AdBlockAddon?) {
        if (_state.value.work != null) return
        record.missing = null
        if (addon != null && addon !in _state.value.installed) {
            install(addon)
            return
        }
        record.choice = addon
        _state.update { it.copy(choice = addon, failure = null, nothingNewer = null) }
        settleSoon()
    }

    private fun install(addon: AdBlockAddon) = start(addon, AdBlockTask.INSTALL) {
        changing.withLock {
            applied = null
            // Gecko turns a new add-on on by itself, so the others have to be off by then.
            turnOffAllBut(null)
            record.unfinished = addon
            try {
                val version = (store.list()[addon] ?: store.install(addon)).version
                // Cancelled too late to stop it: it is there, but the user did not want it any more.
                if (!isCancelled) record.choice = addon
                keep(addon, version)
            } finally {
                record.unfinished = null
            }
        }
    }

    /** Ends an installation that takes too long. */
    @MainThread
    fun cancelInstall() {
        if (!isInstalling()) return
        isCancelled = true
        store.cancelInstall()
    }

    // Without the lock: a slow download must not keep a page waiting. Gecko keeps an add-on
    // that is off that way when it updates it.
    @MainThread
    fun update(addon: AdBlockAddon) = start(addon, AdBlockTask.UPDATE) {
        val updated = store.update(addon)
        applied = null
        if (updated == null) _state.update { it.copy(nothingNewer = addon) } else keep(addon, updated.version)
    }

    @MainThread
    fun remove(addon: AdBlockAddon) = start(addon, AdBlockTask.REMOVE) {
        changing.withLock {
            store.remove(addon)
            check(addon !in store.list()) { "Gecko still has the add-on" }
            forget(addon)
        }
    }

    /** Names the ad-block switch of the app that is in front now. It takes effect in the background. */
    @MainThread
    fun follow(isAdBlockEnabled: Boolean) {
        isWanted = isAdBlockEnabled
        settleSoon()
    }

    /**
     * Runs [load] once the add-ons are in the state that was last asked for, so that the first page of an
     * app is not filtered by the switch of another. After [MAX_WAIT_MS] the page loads regardless.
     */
    @MainThread
    fun whenSettled(load: () -> Unit) {
        val settling = settleSoon()
        if (settling == null) {
            load()
            return
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            withTimeoutOrNull(MAX_WAIT_MS) { settling.join() } ?: Log.w(TAG, "Loading without waiting any longer")
            load()
        }
    }

    override suspend fun onLeavingDirect(): Boolean {
        _state.update { it.copy(isPausedByRoute = true) }
        if (!hasAddons) return true
        store.cancelInstall()
        val isOff = withTimeoutOrNull(ROUTE_TIMEOUT_MS) {
            // A download that began on the direct route would go on there.
            working?.join()
            changing.withLock { attempt { turnOffAllBut(null) } }
        } != null
        if (isOff) applied = Target(null) else Log.e(TAG, "Could not be turned off for the new route")
        return isOff
    }

    override fun onStayingDirect() {
        _state.update { it.copy(isPausedByRoute = false) }
        applied = null
        settleSoon()
    }

    private fun target() = Target(record.choice.takeIf { isWanted && !isPausedByRoute })

    private fun isInstalling() = _state.value.work?.task == AdBlockTask.INSTALL

    // While an installation runs, there is nothing to turn on or off yet; it settles at its end.
    private fun settleSoon(): Job? {
        if (!hasAddons || applied == target() || isInstalling()) return null
        return scope.launch(start = CoroutineStart.UNDISPATCHED) { settle() }
    }

    // Reads the target anew each time, so after quick switching the last app in front decides.
    private suspend fun settle() {
        changing.withLock {
            while (hasAddons && applied != target()) {
                val goal = target()
                attempt { apply(goal) } ?: return
            }
        }
    }

    private suspend fun apply(goal: Target) {
        val found = turnOffAllBut(goal.addon)
        syncWith(found)
        val addon = goal.addon
        if (addon == null) {
            applied = goal
            return
        }
        // Missing: the choice went back to the built-in ad blocker just now, and the caller asks again.
        val isOnAlready = found[addon]?.isEnabled ?: return
        val isOn = isOnAlready || store.setEnabled(addon, true).isEnabled
        // Gecko keeps an add-on off that Mozilla has blocked since. Asking again would not change that.
        applied = goal
        showWhetherOn(addon, isOn)
    }

    private suspend fun turnOffAllBut(addon: AdBlockAddon?): Map<AdBlockAddon, InstalledAddon> {
        val found = store.list()
        found.filter { it.key != addon && it.value.isEnabled }.keys.forEach { other ->
            check(!store.setEnabled(other, false).isEnabled) { "Gecko keeps $other on" }
        }
        return found
    }

    /** Takes over what Gecko really has, for example after an installation that was cut off. */
    private fun syncWith(found: Map<AdBlockAddon, InstalledAddon>) {
        val versions = found.mapValues { it.value.version }
        record.unfinished = null
        if (record.installed != versions) record.installed = versions
        if (record.choice !in versions) record.choice = null
        _state.update { it.copy(installed = versions, choice = record.choice) }
    }

    private fun showWhetherOn(addon: AdBlockAddon, isOn: Boolean) = _state.update {
        val blocked = AdBlockAddonState.Failure(addon, AdBlockFailure.INCOMPATIBLE)
        // Any other failure stays visible.
        if (isOn && it.failure == blocked) it.copy(failure = null) else if (isOn) it else it.copy(failure = blocked)
    }

    private fun keep(addon: AdBlockAddon, version: String) {
        record.installed += addon to version
        _state.update { it.copy(installed = record.installed, choice = record.choice) }
    }

    private fun forget(addon: AdBlockAddon) {
        record.installed -= addon
        if (record.choice == addon) record.choice = null
        applied = null
        _state.update { it.copy(installed = record.installed, choice = record.choice) }
    }

    // In the manager's own scope: leaving the settings screen must not stop it half way.
    private fun start(addon: AdBlockAddon, task: AdBlockTask, block: suspend () -> Unit) {
        if (_state.value.work != null) return
        if (isPausedByRoute && task != AdBlockTask.REMOVE) {
            _state.update { it.copy(failure = AdBlockAddonState.Failure(addon, AdBlockFailure.ROUTE_ACTIVE)) }
            return
        }
        isCancelled = false
        _state.update { it.copy(work = AdBlockAddonState.Work(addon, task), failure = null, nothingNewer = null) }
        working = scope.launch {
            val reason = try {
                block()
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "$task of $addon failed", e)
                reasonOf(e)
            }
            _state.update { it.copy(work = null, failure = reason?.let { AdBlockAddonState.Failure(addon, reason) }) }
            settle()
        }
    }

    private fun reasonOf(error: Exception): AdBlockFailure? = when {
        isCancelled -> null
        isPausedByRoute -> AdBlockFailure.ROUTE_ACTIVE
        else -> (error as? AdBlockAddonException)?.reason ?: AdBlockFailure.UNKNOWN
    }

    private suspend fun <T : Any> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Gecko could not change the add-on", e)
        null
    }

    internal companion object {
        private const val TAG = "AdBlockAddonManager"
        const val MAX_WAIT_MS = 5_000L
        const val ROUTE_TIMEOUT_MS = 10_000L
    }
}
