package io.shellify.app.core.engine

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
        await {
            when (value) {
                is Boolean -> GeckoPreferenceController.setGeckoPref(name, value, branch)
                is Int -> GeckoPreferenceController.setGeckoPref(name, value, branch)
                else -> GeckoPreferenceController.setGeckoPref(name, value.toString(), branch)
            }
        }
    }

    override suspend fun get(name: String): Any? = await { GeckoPreferenceController.getGeckoPref(name) }?.value

    // GeckoResult needs a thread with a Looper to report back on.
    private suspend fun <T> await(request: () -> GeckoResult<T>): T? = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { continuation ->
            request().accept(
                { continuation.resume(it) },
                { continuation.resumeWithException(it ?: IllegalStateException("Gecko preference request failed")) },
            )
        }
    }
}
