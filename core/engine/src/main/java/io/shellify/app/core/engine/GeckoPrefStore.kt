package io.shellify.app.core.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.GeckoPreferenceController
import org.mozilla.geckoview.GeckoResult
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Reads and writes Gecko preferences. An interface so the routing rules can be tested without Gecko. */
internal interface GeckoPrefStore {
    suspend fun set(name: String, value: Any)
    suspend fun get(name: String): Any?
}

/**
 * Writes to the default branch, which Gecko never saves in the profile: a process killed in Tor mode
 * starts again with Gecko's own defaults instead of a proxy that is no longer running.
 */
internal object GeckoRuntimePrefStore : GeckoPrefStore {

    override suspend fun set(name: String, value: Any) {
        val branch = GeckoPreferenceController.PREF_BRANCH_DEFAULT
        awaitGecko {
            when (value) {
                is Boolean -> GeckoPreferenceController.setGeckoPref(name, value, branch)
                is Int -> GeckoPreferenceController.setGeckoPref(name, value, branch)
                else -> GeckoPreferenceController.setGeckoPref(name, value.toString(), branch)
            }
        }
    }

    override suspend fun get(name: String): Any? = awaitGecko { GeckoPreferenceController.getGeckoPref(name) }?.value
}

/**
 * Waits for the result of [request], which is made on the main thread because GeckoResult needs a
 * Looper to report back on. A request that was cancelled inside Gecko fails like any other: its
 * CancellationException would otherwise look as if the waiting coroutine had been cancelled.
 */
internal suspend fun <T> awaitGecko(request: () -> GeckoResult<T>): T? = withContext(Dispatchers.Main) {
    suspendCancellableCoroutine { continuation ->
        request().accept(
            { continuation.resume(it) },
            { error ->
                val cause = error?.takeUnless { it is CancellationException }
                continuation.resumeWithException(cause ?: IllegalStateException("Gecko did not complete the request", error))
            },
        )
    }
}
