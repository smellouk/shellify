package io.shellify.app.core.pwa

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.shellify.app.core.theme.ThemeManager
import io.shellify.app.domain.model.UserAgentMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.File
import java.util.concurrent.TimeUnit

class FaviconFetcher(
    private val context: Context,
    private val themeManager: ThemeManager,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build(),
    /** Major version of the installed Chromium, so that a website sees the same browser as in its app. */
    private val chromeVersion: () -> Int? = { null },
) {
    /**
     * Downloads [iconUrl], saves to internal storage, and returns the local path.
     * Falls back to /favicon.ico from [siteUrl] if [iconUrl] is null.
     *
     * @param route get it from [SiteRouter] if the site may belong to a saved app.
     * @param allowHttp whether the app may use plain HTTP.
     */
    suspend fun fetch(
        iconUrl: String?,
        siteUrl: String,
        isolationId: String,
        route: SiteRoute = SiteRoute.Direct,
        allowHttp: Boolean = false,
    ): String? =
        withContext(Dispatchers.IO) {
            val version = chromeVersion()
            // There is no engine here whose own user agent could be sent. Chrome is what the System WebView says by default.
            val userAgent = themeManager.defaultUaMode.first().uaString(version) ?: UserAgentMode.CHROME_MOBILE.uaString(version)
            val origin = extractOrigin(siteUrl)
            val host = origin.removePrefix("https://").removePrefix("http://")
            val candidates = buildList {
                if (iconUrl != null) add(iconUrl)
                add("$origin/favicon.ico")
                add("$origin/apple-touch-icon.png")
                add("$origin/apple-touch-icon-precomposed.png")
                // Google favicon service always returns a valid PNG: reliable last resort.
                // It would learn which sites are used through Tor or a proxy, so those go without an icon instead.
                if (route == SiteRoute.Direct && !isOnionUrl(origin)) add("https://www.google.com/s2/favicons?domain=$host&sz=128")
            }

            val routed = client.on(route, allowHttp)
            for (url in candidates) {
                val bitmap = routed.load(url, userAgent, ::readBitmap) ?: continue
                val file = saveIcon(bitmap, isolationId)
                if (file != null) return@withContext file.absolutePath
            }
            null
        }

    private fun readBitmap(response: Response): Bitmap? {
        if (!response.isSuccessful) return null
        val bytes = response.body?.bytes() ?: return null
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    private fun saveIcon(bitmap: Bitmap, isolationId: String): File? = runCatching {
        val dir = File(context.filesDir, "icons").also { it.mkdirs() }
        val file = File(dir, "$isolationId.png")
        file.outputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        file
    }.getOrNull()

    /** Copies a content:// URI picked by the user into the icons directory and returns the path. */
    suspend fun saveFromContentUri(uri: android.net.Uri, isolationId: String): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.filesDir, "icons").also { it.mkdirs() }
                val file = File(dir, "$isolationId.png")
                context.contentResolver.openInputStream(uri)?.use { it.copyTo(file.outputStream()) }
                file.absolutePath
            }.getOrNull()
        }

    private fun extractOrigin(url: String): String {
        val proto = if (url.startsWith("https")) "https" else "http"
        val host = url.removePrefix("https://").removePrefix("http://").substringBefore('/')
        return "$proto://$host"
    }
}
