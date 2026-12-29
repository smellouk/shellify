package io.shellify.app.core.isolation

import android.content.Context
import android.os.Build
import android.webkit.CookieManager
import android.webkit.WebView
import io.shellify.app.core.crypto.CryptoManager
import io.shellify.app.core.engine.GeckoEngineManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Single entry-point for all PWA isolation logic.
 *
 * - API 33+  → WebView Profiles (complete isolation: cookies, localStorage, IndexedDB, cache)
 * - API 23–32 → CookieJarManager (encrypted cookie save/restore) +
 *               same-origin policy already isolates localStorage per domain
 *
 * Usage order matters:
 *   1. Call [attachProfile] BEFORE the WebView is added to the view hierarchy (API 33+ requirement).
 *   2. Call [restoreSession] (suspend) BEFORE loadUrl — awaits cookie restore on API < 33.
 */
class IsolationManager(
    context: Context,
    crypto: CryptoManager,
    private val geckoEngineManager: GeckoEngineManager? = null
) {

    val cookieJarManager = CookieJarManager(context, crypto)
    private val scope = CoroutineScope(Dispatchers.Main)

    // API < 33 has one cookie jar for all apps: the session that ends must be saved out of it before
    // the next one is restored into it, or the next app gets the wrong cookies.
    private val jarLock = Mutex()

    /**
     * Must be called BEFORE the WebView is attached to a window.
     * On API 33+ assigns the named profile; no-op on older APIs.
     */
    fun attachProfile(webView: WebView, isolationId: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            WebViewProfileManager.applyProfile(webView, isolationId)
        }
    }

    /**
     * Must be called AFTER attaching to window but BEFORE loadUrl.
     * On API < 33, restores the saved encrypted cookie jar synchronously.
     */
    suspend fun restoreSession(isolationId: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            jarLock.withLock { cookieJarManager.restoreFor(isolationId) }
        }
    }

    /**
     * Commits the session's cookies to the shared store immediately. WebView writes cookies lazily
     * with no guaranteed cross-context visibility, so call this when cookies have just changed (e.g.
     * a login popup closing) or when leaving the app — otherwise the main view, or another app in the
     * same shared profile, may read a stale jar and appear logged out.
     */
    fun flush(isolationId: String) {
        scope.launch {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                WebViewProfileManager.flush(isolationId)
            } else {
                withContext(Dispatchers.IO) { CookieManager.getInstance().flush() }
            }
        }
    }

    fun onSessionEnd(isolationId: String, visitedUrls: Set<String>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Profiles auto-persist, but cookies are only guaranteed on disk after an explicit
            // flush — without it a session can be lost across app/process restarts (and not shared).
            scope.launch { WebViewProfileManager.flush(isolationId) }
        } else {
            // Undispatched: takes the lock now, ahead of a session that starts right after this call.
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                jarLock.withLock { cookieJarManager.saveAndClearFor(isolationId, visitedUrls) }
            }
        }
    }

    /** Ends an ephemeral session: its partition is cleared instead of saved. */
    fun discardSession(isolationId: String) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) { clearData(isolationId) }
    }

    /** Returns once the cookies of all closed sessions are on disk. */
    suspend fun awaitSaved() {
        scope.coroutineContext.job.children.forEach { it.join() }
        withContext(Dispatchers.Main) {
            CookieManager.getInstance().flush()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) WebViewProfileManager.flushCookies()
        }
    }

    suspend fun clearData(isolationId: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            WebViewProfileManager.deleteProfile(isolationId)
        } else {
            jarLock.withLock {
                val cm = CookieManager.getInstance()
                cm.removeAllCookies(null)
                cm.flush()
                cookieJarManager.deleteFor(isolationId)
            }
        }
        withContext(Dispatchers.Main) { geckoEngineManager?.clearDataForContext(isolationId) }
    }

    companion object {
        /** Marks partitions that must not outlive their session, so leftovers can be recognised. */
        internal const val INCOGNITO_PREFIX = "incognito_"

        fun newIncognitoId(): String = INCOGNITO_PREFIX + UUID.randomUUID()
    }
}
