package io.shellify.app.core.isolation

import android.os.Build
import android.util.Log
import android.webkit.WebView
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * API 33+ isolation: each PWA gets its own named WebView profile.
 * A profile has a completely separate cookie store, localStorage, IndexedDB, and cache.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
object WebViewProfileManager {

    fun applyProfile(webView: WebView, isolationId: String) {
        runCatching {
            val store = ProfileStore.getInstance()
            deleteLeftoverIncognitoProfiles(store)
            val name = profileName(isolationId)
            val profile = store.getOrCreateProfile(name)
            WebViewCompat.setProfile(webView, name)
            // Each profile owns a separate CookieManager. WebViewManager.configure() enabled
            // third-party cookies on the DEFAULT profile's manager before this switch, so they
            // must be re-enabled here on the profile actually backing the WebView. OAuth/SSO
            // (e.g. "Sign in with Google") spans origins and silently fails without this.
            profile.cookieManager.setAcceptCookie(true)
            profile.cookieManager.setAcceptThirdPartyCookies(webView, true)
        }
        // If ProfileStore is unavailable on this build (shouldn't happen on API 33+),
        // we silently fall back — CookieJarManager handles the API < 33 path.
    }

    /** Persists the cookies of every profile, private and shared. Must be called on the main thread. */
    fun flushCookies() {
        runCatching {
            val store = ProfileStore.getInstance()
            store.allProfileNames.forEach { store.getProfile(it)?.cookieManager?.flush() }
        }.onFailure { Log.w(TAG, "Could not flush all profile cookies", it) }
    }

    /**
     * Persists the profile's cookies to disk so a session survives the WebView/Activity being
     * torn down. Without this a login made in one app may not be visible to another app sharing
     * the same profile (shared-space category) after a process restart.
     */
    suspend fun flush(isolationId: String) {
        runCatching {
            // getProfile, not getOrCreateProfile: a late flush must not bring back a deleted profile.
            val profile = withContext(Dispatchers.Main) {
                ProfileStore.getInstance().getProfile(profileName(isolationId))
            } ?: return
            withContext(Dispatchers.IO) { profile.cookieManager.flush() }
        }.onFailure { Log.w(TAG, "Could not flush profile cookies", it) }
    }

    // ProfileStore is @UiThread: called from elsewhere it throws, and the data would silently stay.
    suspend fun deleteProfile(isolationId: String) = withContext(Dispatchers.Main) {
        val store = runCatching { ProfileStore.getInstance() }.getOrNull() ?: return@withContext
        val name = profileName(isolationId)
        runCatching { store.deleteProfile(name) }.onFailure {
            // The profile is loaded in this process, so it cannot be deleted — clear it in place.
            runCatching {
                store.getProfile(name)?.run {
                    webStorage.deleteAllData()
                    cookieManager.removeAllCookies(null)
                    cookieManager.flush()
                }
            }.onFailure { error -> Log.e(TAG, "Could not clear profile data", error) }
        }
        Unit
    }

    /**
     * A closed incognito session is emptied, but its directory (HTTP cache included) cannot be
     * deleted while the process lives, and a killed process never got to empty it. Both are removed
     * here, once per process and before any new incognito profile is loaded.
     */
    private fun deleteLeftoverIncognitoProfiles(store: ProfileStore) {
        if (hasDeletedLeftovers) return
        hasDeletedLeftovers = true
        store.allProfileNames.filter { it.startsWith(profileName(IsolationManager.INCOGNITO_PREFIX)) }.forEach { name ->
            runCatching { store.deleteProfile(name) }
                .onFailure { Log.w(TAG, "Could not delete a leftover incognito profile", it) }
        }
    }

    @VisibleForTesting
    internal var hasDeletedLeftovers = false

    private fun profileName(isolationId: String) = "pwa_$isolationId"

    private const val TAG = "WebViewProfileManager"
}
