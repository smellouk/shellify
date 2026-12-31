package io.shellify.app.core.engine

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.view.View
import android.view.ViewConfiguration
import io.shellify.app.core.audio.AudioCommand
import io.shellify.app.core.audio.GeckoAudio
import io.shellify.app.core.display.GeckoDisplay
import io.shellify.app.core.download.toDownloadRequest
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.UserAgentMode
import io.shellify.app.domain.model.WebApp
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.StorageController
import org.mozilla.geckoview.WebNotification
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.WebResponse

// Thin, test-injectable data holder so unit tests can exercise fan-out without a real WebNotification.
internal data class NotificationPayload(
    val title: String?,
    val body: String?,
    val iconUrl: String?,
    val tag: String?,
)

// Extracted so unit tests can exercise notification fan-out without a real GeckoSession or GeckoRuntime.
internal fun dispatchNotification(payload: NotificationPayload, cb: BrowserEngineCallback) {
    val title = payload.title ?: return
    cb.onNotificationReceived(title, payload.body, payload.iconUrl, payload.tag)
}

// Bridge from the GeckoView 140 WebNotification type to the testable payload.
internal fun dispatchNotification(notification: WebNotification, cb: BrowserEngineCallback) {
    dispatchNotification(
        NotificationPayload(
            title = notification.title,
            body = notification.text,
            iconUrl = notification.imageUrl,
            tag = notification.tag,
        ),
        cb,
    )
}

internal fun dispatchNotificationClosed(tag: String?, cb: BrowserEngineCallback) {
    if (!tag.isNullOrEmpty()) cb.onNotificationClosed(tag)
}

// Extracted so unit tests can exercise ContentBlocking.Delegate fan-out without a real GeckoSession.
// event.isBlocking() distinguishes actually-blocked (true) from tracked-but-not-blocked (false).
internal fun dispatchContentBlocked(uri: String, isBlocking: Boolean, cb: BrowserEngineCallback) {
    cb.onRequestIntercepted(uri, blocked = isBlocking)
}

// Extracted for symmetric testability with dispatchContentBlocked.
// onContentLoaded fires for resources that were loaded (not blocked), always blocked=false.
internal fun dispatchContentLoaded(uri: String, cb: BrowserEngineCallback) {
    cb.onRequestIntercepted(uri, blocked = false)
}

// A bad server certificate is a security error too, but says nothing about the user's own one.
private fun WebRequestError.canBeRefusedCertificate(): Boolean =
    code in setOf(WebRequestError.ERROR_SECURITY_SSL, WebRequestError.ERROR_NET_RESET, WebRequestError.ERROR_NET_INTERRUPT)

private fun answer(isAllowed: Boolean): GeckoResult<AllowOrDeny> =
    GeckoResult.fromValue(if (isAllowed) AllowOrDeny.ALLOW else AllowOrDeny.DENY)

class GeckoViewEngine(
    private val context: Context,
    private val engineManager: GeckoEngineManager,
) : BrowserEngine {

    companion object {
        private const val TAG = "GeckoViewEngine"

        /** Reported when a page of a Tor app was not loaded because its traffic could not be sent through Tor. */
        const val ERROR_TOR_ROUTING = -10_001

        /** Reported when nothing was loaded because this process belongs to the route of another app. */
        const val ERROR_ROUTE_TAKEN = -10_003

        /** Reported when the proxy of the app is not a usable address, or Gecko did not accept it. */
        const val ERROR_PROXY_ROUTING = -10_004

        /** Reported when the proxy wants a login that the app does not have, or refused the one it has. */
        const val ERROR_PROXY_LOGIN = -10_005
    }

    override val engineType = EngineType.GECKOVIEW

    private var geckoView: GeckoView? = null
    private var session: GeckoSession? = null
    private val pageFinder = GeckoPageFinder { session }
    private var callback: BrowserEngineCallback? = null
    private var currentUrl: String? = null
    private var lastRequestedUrl: String? = null
    private var currentTitle: String? = null
    private var canGoBackFlag = false
    private var geckoScrollY: Int = 0
    private var pullGate: PullToRefreshGate? = null
    private val httpGuard = PlainHttpGuard()
    private val display = GeckoDisplay()
    private val audio = GeckoAudio(
        onChanged = { callback?.onAudioChanged(it) },
        // Only the page itself is shown in full screen by the host, not a popup.
        onVideoChanged = { from, video -> if (from === session) callback?.onFullScreenVideoChanged(video) },
    )
    private var isKeptInFront = false

    // For crash recovery
    private var userAgent = UserAgentMode.DEFAULT
    private var lastApp: WebApp? = null
    private var contextId: String? = null

    // Open popup windows (window.open() / OAuth). Each holds its child session and the GeckoView
    // hosting it so both can be torn down on close or engine destroy.
    private class PopupHandle(val session: GeckoSession, val view: GeckoView) {
        var hasShownPage = false
    }
    private val popups = mutableListOf<PopupHandle>()

    // Shared by the main session and its popups; owns the copies of the files they upload.
    private var filePrompts: GeckoFilePromptDelegate? = null

    @androidx.annotation.MainThread
    fun reattachNotificationDelegate() {
        val cb = callback ?: return
        engineManager.getRuntime().setWebNotificationDelegate(GeckoNotificationDelegate(cb))
    }

    override fun createView(context: Context, app: WebApp, callback: BrowserEngineCallback): View {
        this.callback = callback
        this.lastApp = app
        this.contextId = app.isolationId
        applyAllowHttp(app)
        applyDisplay(app)
        audio.isReported = app.backgroundAudioEnabled

        userAgent = app.uaMode ?: userAgent

        engineManager.getRuntime()
        engineManager.routing.reserve(route())
        filePrompts = GeckoFilePromptDelegate(context.applicationContext, callback) { engineManager.routing.appProxy }
        val session = buildSession(callback)
        this.session = session

        // WebNotificationDelegate is runtime-scoped (GeckoView 140 API): one delegate for all sessions.
        // Overwrite on each createView so the active callback is always current.
        engineManager.getRuntime().setWebNotificationDelegate(GeckoNotificationDelegate(callback))

        val gate = PullToRefreshGate(ViewConfiguration.get(context).scaledTouchSlop.toFloat())
        pullGate = gate
        val view = PullAwareGeckoView(context, gate)
        view.setSession(session)
        geckoView = view
        return view
    }

    private fun buildSession(cb: BrowserEngineCallback): GeckoSession {
        val settings = GeckoSessionSettings.Builder()
            // Private mode keeps an incognito session in memory only, so not even a killed process
            // leaves it on disk. Popups inherit it through the parent's settings.
            .usePrivateMode(lastApp?.alwaysIncognito == true)
            .useTrackingProtection(lastApp?.adBlockEnabled != false)
            .contextId(contextId)
            .build()

        val s = newSession(settings)
        s.settings.applyUserAgent(userAgent)

        // Otherwise it stays closed until loadUrl() has the route confirmed: opening one is enough
        // for Gecko to start making connections.
        if (route() == GeckoRoute.Direct && engineManager.routing.enterDirect()) s.open(engineManager.getRuntime())

        s.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                currentTitle = title
                cb.onTitleChanged(title)
            }

            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
                if (fullScreen) {
                    cb.onShowCustomView(geckoView, null)
                } else {
                    audio.onFullScreenLeft(session)
                    cb.onHideCustomView()
                }
            }

            override fun onFirstContentfulPaint(session: GeckoSession) = display.onPageShown(session)

            override fun onExternalResponse(session: GeckoSession, response: WebResponse) =
                cb.onDownload(response.toDownloadRequest())

            override fun onCrash(session: GeckoSession) {
                Log.e(TAG, "GeckoSession crashed: attempting recovery")
                filePrompts?.abandonPagePrompts(session)
                cb.onError(-1, "Engine crashed, recovering…")
                recoverFromCrash()
            }
        }

        s.promptDelegate = filePrompts

        // ScrollDelegate is the correct GeckoView 140 API for tracking scroll position.
        // ContentDelegate.onScrollChanged does not exist in this API level.
        s.setScrollDelegate(object : GeckoSession.ScrollDelegate {
            override fun onScrollChanged(session: GeckoSession, scrollX: Int, scrollY: Int) {
                geckoScrollY = scrollY
            }
        })

        s.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean,
            ) {
                currentUrl = url
                geckoScrollY = 0
            }

            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                canGoBackFlag = canGoBack
            }

            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {}

            override fun onLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest,
            ): GeckoResult<AllowOrDeny>? {
                val uri = request.uri
                if (uri.startsWith("tel:") || uri.startsWith("mailto:") || uri.startsWith("intent:")) {
                    cb.onExternalLink(uri)
                    return GeckoResult.fromValue(AllowOrDeny.DENY)
                }
                return answer(!httpGuard.stops(uri, cb))
            }

            override fun onSubframeLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest,
            ): GeckoResult<AllowOrDeny>? = answer(!httpGuard.isBlocked(request.uri))

            override fun onNewSession(
                session: GeckoSession,
                uri: String
            ): GeckoResult<GeckoSession>? = openPopup(session, uri)

            override fun onLoadError(
                session: GeckoSession,
                uri: String?,
                error: WebRequestError,
            ): GeckoResult<String>? {
                val description = uri ?: error.toString()
                if (uri != null && error.canBeRefusedCertificate()) cb.onConnectionRefused(uri)
                if (error.category == WebRequestError.ERROR_CATEGORY_SECURITY) {
                    cb.onSslError(description)
                } else {
                    cb.onError(error.code, description)
                }
                return GeckoResult.fromValue(null)
            }
        }

        s.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                httpGuard.onPageStarted(url)
                cb.onPageStarted(url)
                // Log main-frame navigation as a non-blocked entry (D-05: page-level only for GeckoView).
                cb.onRequestIntercepted(url, blocked = false)
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                display.onPageShown(session)
                cb.onPageFinished(currentUrl)
            }

            override fun onProgressChange(session: GeckoSession, progress: Int) {
                cb.onProgressChanged(progress)
            }
        }

        s.contentBlockingDelegate = object : ContentBlocking.Delegate {
            override fun onContentBlocked(session: GeckoSession, event: ContentBlocking.BlockEvent) {
                dispatchContentBlocked(event.uri, isBlocking = event.isBlocking(), cb = cb)
            }

            override fun onContentLoaded(session: GeckoSession, event: ContentBlocking.BlockEvent) {
                dispatchContentLoaded(event.uri, cb = cb)
            }
        }

        // Consolidate delegate wiring via factory so both GeckoViewEngine (foreground)
        // and BackgroundNotificationService (background) share the same delegate logic.
        // Persist the grant via StorageController so Notification.permission === 'granted'
        // survives page reloads: GeckoView's VALUE_ALLOW is per-request only without this.
        NotificationDelegateFactory.attach(s, cb) { perm ->
            engineManager.getRuntime().storageController.setPermission(
                perm,
                GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW,
            )
        }

        return s
    }

    private fun newSession(settings: GeckoSessionSettings): GeckoSession = KeepableGeckoSession(settings).also {
        it.isKeptInFront = isKeptInFront
        audio.listenTo(it)
    }

    // Without a session Gecko opens no window, so nothing empty is left on the screen.
    private fun openPopup(parent: GeckoSession, uri: String): GeckoResult<GeckoSession>? =
        if (httpGuard.stops(uri, callback)) null else GeckoResult.fromValue(openPopupSession(parent))

    // Honour window.open() / OAuth popups by returning a NEW child session (the onNewSession
    // contract requires an unopened session: GeckoView opens it). The child inherits the parent's
    // settings, crucially the contextId, so it shares cookies/storage with the opener and the
    // "Sign in with Google" cookies it sets are visible to the page that requested the popup.
    private fun openPopupSession(parent: GeckoSession): GeckoSession {
        val cb = callback
        val popupSession = newSession(parent.settings)
        val popupView = ResizedGeckoView(context)
        val handle = PopupHandle(popupSession, popupView)

        popupSession.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onCloseRequest(session: GeckoSession) = closePopup(session)
            override fun onFirstContentfulPaint(session: GeckoSession) = display.onPageShown(session)
            override fun onTitleChange(session: GeckoSession, title: String?) {
                cb?.onTitleChanged(title)
            }

            override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
                val request = response.toDownloadRequest()
                cb?.onDownload(request) ?: request.discard()
                // A window opened only to start this download would stay blank.
                if (!handle.hasShownPage) closePopup(session)
            }
        }
        popupSession.promptDelegate = filePrompts
        popupSession.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean,
            ) {
                if (url != null && url != "about:blank") handle.hasShownPage = true
            }

            override fun onLoadError(
                session: GeckoSession,
                uri: String?,
                error: WebRequestError,
            ): GeckoResult<String>? {
                if (uri != null && error.canBeRefusedCertificate()) cb?.onConnectionRefused(uri)
                // Gecko opens a window for a download link that the server refuses; it would stay blank.
                if (!handle.hasShownPage) popupView.post { closePopup(session) }
                return null
            }

            override fun onLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest,
            ): GeckoResult<AllowOrDeny>? {
                val uri = request.uri
                if (uri.startsWith("tel:") || uri.startsWith("mailto:") || uri.startsWith("intent:")) {
                    cb?.onExternalLink(uri)
                    return GeckoResult.fromValue(AllowOrDeny.DENY)
                }
                val isStopped = httpGuard.stops(uri, cb)
                // The error covers the page that opened the popup, and an empty popup would cover the error.
                if (isStopped) popupView.post { closePopup(session) }
                return answer(!isStopped)
            }

            override fun onSubframeLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest,
            ): GeckoResult<AllowOrDeny>? = answer(!httpGuard.isBlocked(request.uri))

            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? =
                openPopup(session, uri)
        }

        // GeckoView accepts an unopened session and renders it once GeckoView core opens the
        // returned session (bug 1510314). Do NOT call open() here; that violates the contract.
        popupView.setSession(popupSession)
        popups.add(handle)
        cb?.onShowPopup(popupView)
        return popupSession
    }

    private fun closePopup(session: GeckoSession) {
        val handle = popups.firstOrNull { it.session === session } ?: return
        popups.remove(handle)
        audio.forget(session)
        filePrompts?.abandonPagePrompts(session)
        callback?.onClosePopup(handle.view)
        handle.view.releaseSession()
        try {
            session.close()
        } catch (e: Exception) {
            Log.w(TAG, "closePopup failed: ${e.message}")
        }
    }

    override fun findInPage(query: String, onResult: (FindInPageResult) -> Unit) = pageFinder.find(query, onResult)
    override fun findNext(isForward: Boolean) = pageFinder.findNext(isForward)
    override fun clearFind() = pageFinder.clear()

    override fun closeTopPopup(): Boolean {
        val handle = popups.lastOrNull() ?: return false
        closePopup(handle.session)
        return true
    }

    private fun destroyPopups() {
        popups.toList().forEach { handle ->
            audio.forget(handle.session)
            handle.view.releaseSession()
            try {
                handle.session.close()
            } catch (e: Exception) {
                Log.w(TAG, "destroyPopups: ${e.message}")
            }
        }
        popups.clear()
    }

    private fun recoverFromCrash() {
        val view = geckoView ?: return
        val cb = callback ?: return
        val urlToRestore = currentUrl
        try {
            session?.let(audio::forget)
            try {
                session?.close()
            } catch (_: Exception) {
            }
            session = null

            val newSession = buildSession(cb)
            view.setSession(newSession)
            session = newSession

            if (!urlToRestore.isNullOrBlank() && urlToRestore != "about:blank") {
                loadUrl(urlToRestore)
                // No address in the log: it may belong to an incognito or Tor app.
                Log.i(TAG, "Crash recovery: restoring the last page")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Crash recovery failed", e)
            cb.onError(-2, "Engine recovery failed: ${e.message}")
        }
    }

    override fun setUserAgent(mode: UserAgentMode): Boolean {
        val openSession = session ?: return false
        if (mode == userAgent) return false
        userAgent = mode
        openSession.settings.applyUserAgent(mode)
        return true
    }

    override fun applyAdBlock(app: WebApp) {
        lastApp = lastApp?.copy(adBlockEnabled = app.adBlockEnabled) ?: return
        allSessions().forEach { it.settings.useTrackingProtection = app.adBlockEnabled }
        if (canUseAddons()) engineManager.adBlockAddons.follow(app.adBlockEnabled)
    }

    override fun applyAllowHttp(app: WebApp) {
        httpGuard.isAllowed = app.allowHttp
    }

    override fun applyDisplay(app: WebApp) =
        display.apply(app, context.resources.configuration.fontScale, engineManager.getRuntime().settings, allSessions())

    override fun applyBackgroundAudio(app: WebApp): Boolean {
        if (lastApp?.backgroundAudioEnabled == app.backgroundAudioEnabled) return false
        lastApp = lastApp?.copy(backgroundAudioEnabled = app.backgroundAudioEnabled) ?: return false
        audio.isReported = app.backgroundAudioEnabled
        // What already plays is known, so the page can stay.
        return false
    }

    override fun controlAudio(command: AudioCommand) = audio.control(command)

    override fun pauseMedia() = audio.pauseAll()

    override fun exitFullScreen() {
        session?.exitFullScreen()
    }

    override fun keepInFront(isKept: Boolean) {
        isKeptInFront = isKept
        allSessions().forEach { (it as? KeepableGeckoSession)?.isKeptInFront = isKept }
    }

    private fun allSessions(): List<GeckoSession> = listOfNotNull(session) + popups.map { it.session }

    // An incognito session never gets an add-on, and next to a Tor app or a proxy they are off for everyone.
    private fun canUseAddons(): Boolean = lastApp?.let { !it.alwaysIncognito && route() == GeckoRoute.Direct } ?: false

    override fun loadUrl(url: String) {
        lastRequestedUrl = url
        if (httpGuard.stops(url, callback)) return
        httpGuard.onPageStarted(url)
        val route = route()
        if (route == GeckoRoute.Direct && engineManager.routing.enterDirect()) return loadDirectly(url)
        engineManager.routing.enter(route) { entry ->
            // The current session, not the one from the call: a crash may have replaced it.
            val target = session ?: return@enter
            when {
                entry != RouteEntry.READY -> reportRefused(route, entry)
                route == GeckoRoute.Direct -> loadDirectly(url)
                else -> {
                    if (!target.isOpen) target.open(engineManager.getRuntime())
                    target.loadUri(url)
                }
            }
        }
    }

    private fun loadDirectly(url: String) {
        // Still closed if the route of another app had to be left first, no matter which app has left it.
        session?.let { if (!it.isOpen) it.open(engineManager.getRuntime()) }
        val addons = engineManager.adBlockAddons
        if (canUseAddons() && addons.hasAddons) {
            // By then a crash may have replaced the session, or another page may have been asked for.
            addons.whenSettled { if (url == lastRequestedUrl) session?.loadUri(url) }
        } else {
            session?.loadUri(url)
        }
    }

    private fun reportRefused(route: GeckoRoute, entry: RouteEntry) {
        val cb = callback ?: return
        when {
            entry == RouteEntry.TAKEN -> cb.onError(ERROR_ROUTE_TAKEN, "Gecko already uses the route of another app")
            route == GeckoRoute.Tor -> cb.onError(ERROR_TOR_ROUTING, "Gecko did not accept the Tor proxy settings")
            else -> cb.onError(ERROR_PROXY_ROUTING, "Gecko did not accept the proxy settings")
        }
    }

    private fun route(): GeckoRoute = lastApp?.geckoRoute ?: GeckoRoute.Direct

    override fun evaluateJavascript(script: String, resultCallback: ((String?) -> Unit)?) {
        val s = session ?: run { resultCallback?.invoke(null); return }
        try {
            val encoded = android.util.Base64.encodeToString(
                script.toByteArray(Charsets.UTF_8),
                android.util.Base64.NO_WRAP,
            )
            s.loadUri("javascript:void(eval(atob('$encoded')))")
        } catch (e: Exception) {
            Log.e(TAG, "evaluateJavascript failed", e)
        }
        resultCallback?.invoke(null)
    }

    override fun canGoBack() = httpGuard.hasPageBehind(currentUrl) || canGoBackFlag

    override fun canScrollUp(): Boolean = pullGate?.isHeldByPage == true || geckoScrollY > 0

    override fun goBack() {
        if (httpGuard.hasPageBehind(currentUrl)) httpGuard.leave(callback) else session?.goBack()
    }

    override fun reload() {
        val target = session ?: return
        httpGuard.blockedUrl?.let { return loadUrl(it) }
        // The switch may have been turned off since this page was opened.
        if (httpGuard.stops(currentUrl.orEmpty(), callback)) return
        // A session that was refused its route never opened, and one whose first load never got through still
        // shows Gecko's initial blank page. Reloading either would lose the page that was asked for.
        val hasPage = target.isOpen && !currentUrl.isNullOrBlank() && currentUrl != "about:blank"
        if (hasPage) target.reload() else lastRequestedUrl?.let { loadUrl(it) }
    }

    override fun stopLoading() {
        session?.stop()
    }

    override fun getCurrentUrl() = currentUrl
    override fun getView(): View? = geckoView

    override fun destroy() {
        destroyPopups()
        session?.let(audio::forget)
        try {
            session?.close()
        } catch (e: Exception) {
            Log.e(TAG, "Error closing session", e)
        }
        session = null
        filePrompts?.abandonCertificatePrompts()
        filePrompts?.abandonPagePrompts()
        filePrompts?.release()
        filePrompts = null
        geckoView = null
        callback = null
        lastApp = null
    }

    override fun clearCache(includeDiskFiles: Boolean) {
        try {
            val ctx = contextId
            if (ctx != null) {
                engineManager.getRuntime().storageController.clearDataForSessionContext(ctx)
            } else {
                engineManager.getRuntime().storageController.clearData(StorageController.ClearFlags.ALL)
            }
        } catch (e: Exception) {
            Log.e(TAG, "clearCache failed", e)
        }
    }
}
