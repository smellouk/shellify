package io.shellify.app.core.download

import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONTokener

/** Turns System WebView's download events into [DownloadRequest]s. Main thread only. */
internal class SystemWebViewDownloads(
    private val isBlocked: (String) -> Boolean,
    private val onDownload: (DownloadRequest) -> Unit,
) {

    /**
     * [opener] is the WebView that opened [webView] as a popup. A popup that only started a
     * download never shows a page; [onEmptyPopup] lets the engine remove it.
     */
    fun listenTo(webView: WebView, opener: WebView? = null, onEmptyPopup: () -> Unit = {}) {
        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            val isEmptyPopup = opener != null && webView.copyBackForwardList().size == 0
            val page = if (isEmptyPopup) opener ?: webView else webView
            val content = contentFor(url, userAgent, mimeType, page, cookies = ProfileCookies(webView))
            page.evaluateJavascript(DownloadPageScript.suggestedName(url)) { result ->
                val name = downloadFileName(url, contentDisposition, jsonString(result), mimeType) {
                    MimeTypeMap.getSingleton().getExtensionFromMimeType(it)
                }
                onDownload(DownloadRequest(name, bareMimeType(mimeType), content))
            }
            if (isEmptyPopup) onEmptyPopup()
        }
    }

    /** Call after the WebView's profile is set and before its first page. */
    fun installPageScript(webView: WebView) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(webView, DownloadPageScript.documentStart, setOf("*"))
        }
    }

    /**
     * Older WebViews can't run a script before the page's own, so it runs as early as they allow.
     * Files that a page offers while it is still loading, or inside an iframe, are not covered there.
     */
    fun onPageStarted(webView: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            webView.evaluateJavascript(DownloadPageScript.documentStart, null)
        }
    }

    private fun contentFor(
        url: String,
        userAgent: String?,
        mimeType: String?,
        page: WebView,
        cookies: DownloadCookies,
    ): DownloadContent = when {
        url.startsWith("blob:", ignoreCase = true) -> BlobContent(page, url)
        url.startsWith("data:", ignoreCase = true) -> DataUrlContent(url)
        else -> HttpContent(url, userAgent, page.url, mimeType, cookies, isBlocked)
    }

    private fun jsonString(json: String?): String? =
        runCatching { JSONTokener(json.orEmpty()).nextValue() as? String }.getOrNull()
}

// Each web app has its own cookie jar, and CookieManager.getInstance() is a different one.
private class ProfileCookies(webView: WebView) : DownloadCookies {
    private val manager: CookieManager =
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            WebViewCompat.getProfile(webView).cookieManager
        } else {
            CookieManager.getInstance()
        }

    // The profile may be deleted while a download still runs, for example when incognito closes.
    override fun cookiesFor(url: String): String? = runCatching { manager.getCookie(url) }.getOrNull()

    override fun store(url: String, setCookie: String) {
        runCatching { manager.setCookie(url, setCookie) }
    }
}
