package io.shellify.app.core.isolation

import android.content.Context
import android.webkit.CookieManager
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.shellify.app.core.crypto.CryptoManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withContext

private val Context.cookieStore by preferencesDataStore(name = "pwa_cookie_store")

/**
 * API 23-32 cookie isolation: serialize/restore each PWA's cookie jar
 * around the WebView session so different PWAs never share cookies.
 *
 * All cookie blobs are AES-256-GCM encrypted before being written to DataStore
 * and decrypted only when the corresponding PWA is about to be launched.
 */
class CookieJarManager(
    private val context: Context,
    private val crypto: CryptoManager,
) {
    // Lazy: it loads the WebView, which backing up the stored cookies does not need and which may be what is broken.
    private val cookieManager by lazy { CookieManager.getInstance() }

    /** Call before loading a PWA's URL: clears the shared jar, restores this app's cookies. */
    suspend fun restoreFor(isolationId: String) = withContext(Dispatchers.IO) {
        clearAll()
        val decrypted = loadDecrypted(isolationId) ?: return@withContext
        decrypted.split("\n").filter { it.isNotBlank() }.forEach { line ->
            val parts = line.split("|", limit = 2).takeIf { it.size == 2 } ?: return@forEach
            val (url, cookieHeader) = parts
            // Each individual cookie is a separate name=value pair; set them one at a time
            cookieHeader.split(";").map { it.trim() }.filter { it.isNotBlank() }.forEach { single ->
                cookieManager.setCookie(url, single)
            }
        }
        cookieManager.flush()
    }

    /** Call when the user closes the WebView: saves (encrypted) cookies for every visited URL, then clears. */
    suspend fun saveAndClearFor(isolationId: String, visitedUrls: Set<String>) =
        withContext(Dispatchers.IO) {
            // Flush pending writes before reading so no cookie is missed
            cookieManager.flush()
            var merged = loadDecrypted(isolationId) ?: ""
            for (url in visitedUrls) {
                val cookies = cookieManager.getCookie(url)
                if (!cookies.isNullOrBlank()) {
                    merged = mergeCookieLines(merged, "$url|$cookies")
                }
            }
            if (merged.isNotBlank()) saveEncrypted(isolationId, merged)
            clearAll()
        }

    /** Permanently wipe all cookies for a given PWA (called on app delete). */
    suspend fun deleteFor(isolationId: String) = withContext(Dispatchers.IO) {
        context.cookieStore.edit { prefs -> prefs.remove(stringPreferencesKey(isolationId)) }
    }

    /** Returns all cookie jars as plaintext (isolationId → cookie string) for backup. */
    suspend fun exportAll(): Map<String, String> = withContext(Dispatchers.IO) {
        val prefs = context.cookieStore.data.firstOrNull() ?: return@withContext emptyMap()
        prefs.asMap().entries.mapNotNull { (key, value) ->
            val plaintext = runCatching { crypto.decryptString(value as String) }.getOrNull()
            if (plaintext != null) key.name to plaintext else null
        }.toMap()
    }

    /** Writes plaintext cookie jars back (re-encrypting with this device's Keystore) for restore. */
    suspend fun importAll(data: Map<String, String>) = withContext(Dispatchers.IO) {
        context.cookieStore.edit { prefs ->
            prefs.clear()
            data.forEach { (isolationId, plaintext) ->
                if (plaintext.isNotBlank()) {
                    prefs[stringPreferencesKey(isolationId)] = crypto.encryptString(plaintext)
                }
            }
        }
    }

    // ---------- internal ----------

    fun clearAll() {
        cookieManager.removeAllCookies(null)
        cookieManager.flush()
    }

    private suspend fun loadDecrypted(isolationId: String): String? {
        val key = stringPreferencesKey(isolationId)
        val encrypted = context.cookieStore.data.firstOrNull()?.get(key) ?: return null
        return runCatching { crypto.decryptString(encrypted) }.getOrNull()
    }

    private suspend fun saveEncrypted(isolationId: String, plaintext: String) {
        val key = stringPreferencesKey(isolationId)
        val encrypted = crypto.encryptString(plaintext)
        context.cookieStore.edit { it[key] = encrypted }
    }

    private fun mergeCookieLines(existing: String, newLine: String): String {
        val prefix = newLine.substringBefore("|")
        val lines = existing.split("\n").filter { it.isNotBlank() && !it.startsWith(prefix) }
            .toMutableList()
        lines += newLine
        return lines.joinToString("\n")
    }
}
