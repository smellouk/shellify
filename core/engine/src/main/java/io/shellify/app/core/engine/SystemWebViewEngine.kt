package io.shellify.app.core.engine

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.view.View
import android.view.ViewConfiguration
import android.net.http.SslError
import android.webkit.ClientCertRequest
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import io.shellify.app.core.adblock.AdBlockRules
import io.shellify.app.core.adblock.AdBlocker
import io.shellify.app.core.audio.AudioCommand
import io.shellify.app.core.audio.SystemWebViewAudio
import io.shellify.app.core.clientcert.ClientCertificateSession
import io.shellify.app.core.display.WebViewDisplay
import io.shellify.app.core.download.SystemWebViewDownloads
import io.shellify.app.core.video.WebViewVideoWatcher
import io.shellify.app.core.webview.WebViewManager
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.UserAgentMode
import io.shellify.app.domain.model.WebApp
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection.HTTP_FORBIDDEN

// Extracted so unit tests can verify the main-frame guard and blocked flag without
// requiring a real WebView or AdBlocker (same pattern used for dispatchNotification).
internal fun dispatchInterceptedRequest(url: String, isForMainFrame: Boolean, blocked: Boolean, cb: BrowserEngineCallback?) {
    if (!isForMainFrame) {
        cb?.onRequestIntercepted(url, blocked = blocked)
    }
}

// Schemes that render web content inside the engine and must NEVER be handed to the OS as an
// external link. Besides http(s) this includes data:/blob:/about:/javascript:, which OAuth popups
// and JS-generated documents (e.g. window.open() then document.write) rely on. Treating them as
// external sends them to startActivity() instead of loading, so the popup stays blank and its
// script never runs (no postMessage back to the opener, no window.close()).
private val INTERNAL_SCHEMES = listOf("http://", "https://", "data:", "blob:", "about:", "javascript:")

// Extracted for unit testing: only genuinely external schemes (tel:, mailto:, intent:, sms:,
// custom app schemes) are handed to the host; web-content schemes stay inside the WebView/popup.
internal fun isExternalScheme(url: String): Boolean =
    INTERNAL_SCHEMES.none { url.startsWith(it, ignoreCase = true) }

// WebView expects null, not an empty array, when the user picked nothing.
private fun requestFiles(
    filePathCallback: ValueCallback<Array<Uri>>,
    params: WebChromeClient.FileChooserParams,
    callback: BrowserEngineCallback,
): Boolean {
    val request = FileChooserRequest(
        mimeTypes = acceptToMimeTypes(params.acceptTypes?.toList().orEmpty()),
        isMultiple = params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE,
    ) { uris -> filePathCallback.onReceiveValue(uris.toTypedArray().takeIf { it.isNotEmpty() }) }
    callback.onShowFileChooser(request)
    return true
}

// WebView has no error of its own for a refused client certificate.
private fun canBeRefusedCertificate(errorCode: Int): Boolean =
    errorCode == WebViewClient.ERROR_FAILED_SSL_HANDSHAKE || errorCode == WebViewClient.ERROR_UNKNOWN

class SystemWebViewEngine internal constructor(
    private val adBlocker: AdBlocker,
    private val certificateGuard: WebViewCertificateGuard,
) : BrowserEngine {

    constructor(adBlocker: AdBlocker) : this(adBlocker, WebViewCertificateGuard.shared)

    override val engineType = EngineType.SYSTEM_WEBVIEW
    private var webView: FontScaledWebView? = null
    private val pageFinder = WebViewPageFinder { webView }
    private var userAgent = UserAgentMode.DEFAULT
    private var storedCallback: BrowserEngineCallback? = null
    private var pullGate: PullToRefreshGate? = null

    // Popup WebViews created for window.open() / OAuth flows. Tracked so they can be destroyed
    // with the engine even if the page never fires onCloseWindow.
    private val popups = mutableListOf<FontScaledWebView>()

    private val httpGuard = PlainHttpGuard()
    private val downloads = SystemWebViewDownloads(httpGuard::isBlocked) { storedCallback?.onDownload(it) ?: it.discard() }
    private var isPageScriptInstalled = false
    private val audio = SystemWebViewAudio { storedCallback?.onAudioChanged(it) }
    private val display = WebViewDisplay()
    private val video = WebViewVideoWatcher { storedCallback?.onFullScreenVideoChanged(it) }
    private var hasBackgroundAudio = false
    private var isKeptInFront = false
    private var fullScreenFrame: FullScreenFrame? = null
    private var fullScreenExit: WebChromeClient.CustomViewCallback? = null
    private var certificates: WebViewClientCertificates? = null

    // Read on WebView's own threads, while the user changes the switches.
    @Volatile private var filter: RequestFilter? = null

    private class RequestFilter(val hasTrackerBlocking: Boolean, val appRules: AdBlockRules)

    override fun createView(context: Context, app: WebApp, callback: BrowserEngineCallback): View {
        storedCallback = callback
        val certificates = WebViewClientCertificates(ClientCertificateSession.of(app), certificateGuard, callback)
        this.certificates = certificates
        applyAdBlock(app)
        applyAllowHttp(app)
        applyDisplay(app)
        hasBackgroundAudio = app.backgroundAudioEnabled
        val gate = PullToRefreshGate(ViewConfiguration.get(context).scaledTouchSlop.toFloat())
        pullGate = gate
        val wv = PullAwareWebView(display.wrap(context), gate)
        userAgent = app.uaMode ?: userAgent
        WebViewManager.configure(wv, userAgent)
        display.install(wv)

        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val result = blockPlainHttp(request) ?: filter(request)
                dispatchInterceptedRequest(
                    url = request.url.toString(),
                    isForMainFrame = request.isForMainFrame,
                    blocked = result != null,
                    cb = storedCallback,
                )
                return result ?: certificates.blockForeignAnswer(request.url)
            }

            override fun onReceivedClientCertRequest(view: WebView, request: ClientCertRequest) = certificates.onRequest(request)

            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                val url = request.url.toString()
                if (isExternalScheme(url)) {
                    callback.onExternalLink(url)
                    return true
                }
                return request.isForMainFrame && httpGuard.stops(url, callback)
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                // Not every load asks shouldOverrideUrlLoading, for example going back or a redirected form.
                if (httpGuard.stops(url, callback)) {
                    view.stopLoading()
                    return
                }
                httpGuard.onPageStarted(url)
                downloads.onPageStarted(view)
                audio.onPageStarted(view)
                callback.onPageStarted(url)
            }

            override fun onPageFinished(view: WebView, url: String) =
                callback.onPageFinished(url)

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError,
            ) {
                if (request.isForMainFrame) {
                    if (canBeRefusedCertificate(error.errorCode)) callback.onConnectionRefused(request.url.toString())
                    callback.onError(error.errorCode, error.description.toString())
                }
            }

            override fun onReceivedSslError(
                view: WebView,
                handler: SslErrorHandler,
                error: SslError,
            ) {
                handler.cancel()
                callback.onSslError(error.toString())
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) =
                callback.onProgressChanged(newProgress)

            override fun onReceivedTitle(view: WebView, title: String) =
                callback.onTitleChanged(title)

            override fun onShowCustomView(view: View, cb: CustomViewCallback) {
                fullScreenExit = cb
                callback.onShowCustomView(if (hasBackgroundAudio) frameOf(view) else view, cb)
                webView?.let(video::start)
            }

            override fun onHideCustomView() {
                video.stop()
                fullScreenExit = null
                callback.onHideCustomView()
                fullScreenFrame?.removeAllViews()
                fullScreenFrame = null
            }

            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message,
            ): Boolean = handleCreateWindow(view, app, callback, resultMsg)

            override fun onShowFileChooser(
                view: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                params: FileChooserParams,
            ): Boolean = requestFiles(filePathCallback, params, callback)
        }

        // System WebView has no Tor support, so a download would leave the Tor network.
        if (!app.useTor) downloads.listenTo(wv)

        webView = wv
        return wv
    }

    // Honour window.open() / target="_blank" (OAuth, "Sign in with Google") by spawning a real
    // popup WebView. The host displays it as an overlay via onShowPopup; the popup self-dismisses
    // through onCloseWindow when the flow finishes. Returns true so the link is not also opened
    // in the parent frame.
    private fun handleCreateWindow(
        opener: WebView,
        app: WebApp,
        callback: BrowserEngineCallback,
        resultMsg: Message,
    ): Boolean {
        val popup = createPopupWebView(opener.context, app, callback)
        if (!app.useTor) downloads.listenTo(popup, opener) { closePopup(popup, callback) }
        callback.onShowPopup(popup)
        downloads.installPageScript(popup)
        if (hasBackgroundAudio) audio.install(popup)
        popup.isKeptInFront = isKeptInFront
        val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
        transport.webView = popup
        resultMsg.sendToTarget()
        return true
    }

    private fun createPopupWebView(context: Context, app: WebApp, callback: BrowserEngineCallback): FontScaledWebView {
        val popup = FontScaledWebView(context)
        WebViewManager.configure(popup, userAgent)
        display.install(popup)
        popup.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                blockPlainHttp(request) ?: filter(request) ?: certificates?.blockForeignAnswer(request.url)

            override fun onReceivedClientCertRequest(view: WebView, request: ClientCertRequest) {
                certificates?.onRequest(request) ?: request.ignore()
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame && canBeRefusedCertificate(error.errorCode)) {
                    callback.onConnectionRefused(request.url.toString())
                }
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                if (stopsPopup(view, url, callback)) return
                downloads.onPageStarted(view)
                audio.onPageStarted(view)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                if (isExternalScheme(url)) {
                    callback.onExternalLink(url)
                    return true
                }
                return request.isForMainFrame && stopsPopup(view, url, callback)
            }

            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                handler.cancel()
                callback.onSslError(error.toString())
            }
        }
        popup.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message,
            ): Boolean = handleCreateWindow(view, app, callback, resultMsg)

            override fun onShowFileChooser(
                view: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                params: FileChooserParams,
            ): Boolean = requestFiles(filePathCallback, params, callback)

            override fun onCloseWindow(window: WebView) = closePopup(window, callback)
        }
        popups.add(popup)
        return popup
    }

    // The error covers the page that opened the popup, and an empty popup would cover the error.
    private fun stopsPopup(popup: WebView, url: String, callback: BrowserEngineCallback): Boolean {
        if (!httpGuard.stops(url, callback)) return false
        popup.stopLoading()
        // Not right away: WebView is still in the middle of a call to this popup.
        popup.post { if (popup in popups) closePopup(popup, callback) }
        return true
    }

    private fun closePopup(popup: WebView, callback: BrowserEngineCallback) {
        popups.remove(popup)
        audio.forget(popup)
        callback.onClosePopup(popup)
        popup.stopLoading()
        popup.destroy()
    }

    override fun findInPage(query: String, onResult: (FindInPageResult) -> Unit) = pageFinder.find(query, onResult)
    override fun findNext(isForward: Boolean) = pageFinder.findNext(isForward)
    override fun clearFind() = pageFinder.clear()

    override fun closeTopPopup(): Boolean {
        val popup = popups.lastOrNull() ?: return false
        val callback = storedCallback ?: return false
        closePopup(popup, callback)
        return true
    }

    fun getWebView(): WebView? = webView

    override fun setUserAgent(mode: UserAgentMode): Boolean {
        val view = webView ?: return false
        if (mode == userAgent) return false
        userAgent = mode
        view.applyUserAgent(mode)
        return true
    }

    override fun applyAdBlock(app: WebApp) {
        filter = if (app.adBlockEnabled) RequestFilter(app.trackerBlockingEnabled, AdBlockRules(app.adBlockCustomRules)) else null
    }

    private fun filter(request: WebResourceRequest): WebResourceResponse? =
        filter?.let { adBlocker.shouldBlock(request, it.hasTrackerBlocking, it.appRules) }

    override fun applyAllowHttp(app: WebApp) {
        httpGuard.isAllowed = app.allowHttp
    }

    override fun applyDisplay(app: WebApp) = display.apply(app, listOfNotNull(webView) + popups)

    override val hasOwnAudioFocus = true

    override fun applyBackgroundAudio(app: WebApp): Boolean {
        if (app.backgroundAudioEnabled == hasBackgroundAudio) return false
        hasBackgroundAudio = app.backgroundAudioEnabled
        if (!hasBackgroundAudio) {
            audio.uninstall()
            return false
        }
        // Before the first page there is nothing to load again: loadUrl() installs the script.
        if (!isPageScriptInstalled) return false
        (listOfNotNull(webView) + popups).forEach(audio::install)
        return true
    }

    override fun controlAudio(command: AudioCommand) = audio.control(command)

    override fun pauseMedia() {
        // This also reaches the players in frames of other sites, but only with background audio.
        audio.control(AudioCommand.PAUSE)
        webView?.evaluateJavascript(WebViewVideoWatcher.PAUSE_SCRIPT, null)
    }

    override fun exitFullScreen() {
        fullScreenExit?.onCustomViewHidden()
    }

    override fun keepInFront(isKept: Boolean) {
        isKeptInFront = isKept
        (listOfNotNull(webView) + popups).forEach { it.isKeptInFront = isKept }
        fullScreenFrame?.isKeptInFront = isKept
    }

    private fun frameOf(video: View): View = FullScreenFrame(video).also {
        it.isKeptInFront = isKeptInFront
        fullScreenFrame = it
    }

    // An empty answer, so that nothing is sent.
    private fun blockPlainHttp(request: WebResourceRequest): WebResourceResponse? =
        if (httpGuard.isBlocked(request.url.toString())) {
            WebResourceResponse("text/plain", "utf-8", HTTP_FORBIDDEN, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
        } else {
            null
        }

    override fun loadUrl(url: String) {
        val view = webView ?: return
        if (httpGuard.stops(url, storedCallback)) return
        httpGuard.onPageStarted(url)
        // Not in createView: touching the page before the host sets the isolated profile makes that fail.
        if (!isPageScriptInstalled) {
            downloads.installPageScript(view)
            if (hasBackgroundAudio) audio.install(view)
        }
        isPageScriptInstalled = true
        whenCertificatesAreOwn { it.loadUrl(url) }
    }

    // Until then WebView could answer a site with the certificate chosen in another app.
    private fun whenCertificatesAreOwn(load: (WebView) -> Unit) {
        val own = certificates ?: return
        own.enter()
        own.whenOwn { webView?.let(load) }
    }

    override fun onHostStarted() {
        certificates?.enter()
    }

    override fun evaluateJavascript(script: String, resultCallback: ((String?) -> Unit)?) {
        webView?.evaluateJavascript(script, resultCallback)
    }

    override fun canGoBack() = httpGuard.hasPageBehind(webView?.url) || webView?.canGoBack() ?: false

    override fun goBack() {
        if (httpGuard.hasPageBehind(webView?.url)) httpGuard.leave(storedCallback) else webView?.goBack()
    }

    override fun reload() {
        val blockedUrl = httpGuard.blockedUrl
        when {
            blockedUrl != null -> loadUrl(blockedUrl)
            // The switch may have been turned off since this page was opened.
            httpGuard.stops(webView?.url.orEmpty(), storedCallback) -> Unit
            else -> whenCertificatesAreOwn { it.reload() }
        }
    }

    override fun stopLoading() {
        webView?.stopLoading()
    }

    override fun getCurrentUrl() = webView?.url
    override fun getView(): View? = webView
    override fun canScrollUp(): Boolean = pullGate?.isHeldByPage == true || super.canScrollUp()

    override fun destroy() {
        video.stop()
        certificates?.release()
        certificates = null
        (popups + listOfNotNull(webView)).forEach(audio::forget)
        popups.toList().forEach { it.stopLoading(); it.removeAllViews(); it.destroy() }
        popups.clear()
        webView?.apply { stopLoading(); clearHistory(); removeAllViews(); destroy() }
        webView = null
    }

    override fun clearCache(includeDiskFiles: Boolean) {
        webView?.clearCache(includeDiskFiles)
    }
}
