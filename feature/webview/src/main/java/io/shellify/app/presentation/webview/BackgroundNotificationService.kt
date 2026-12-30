package io.shellify.app.presentation.webview

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.os.IBinder
import android.util.Log
import android.view.View
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.shellify.app.core.clientcert.ClientCertificateManager
import io.shellify.app.core.clientcert.ClientCertificateRequest
import io.shellify.app.core.clientcert.ClientCertificateSession
import io.shellify.app.core.engine.BrowserEngineCallback
import io.shellify.app.core.engine.GeckoCertificatePromptDelegate
import io.shellify.app.core.engine.GeckoEngineManager
import io.shellify.app.core.engine.GeckoNotificationDelegate
import io.shellify.app.core.engine.GeckoRoute
import io.shellify.app.core.engine.NotificationDelegateFactory
import io.shellify.app.core.engine.RouteEntry
import io.shellify.app.core.engine.applyUserAgent
import io.shellify.app.core.engine.geckoRoute
import io.shellify.app.domain.model.NotificationPermission
import io.shellify.app.domain.model.SessionPartition
import io.shellify.app.domain.model.UserAgentMode
import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.model.effectiveUaMode
import io.shellify.app.domain.model.isPlainHttpBlocked
import io.shellify.app.domain.model.isPrivate
import io.shellify.core.ui.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings

class BackgroundNotificationService : Service() {

    companion object {
        const val EXTRA_APP_ID = "extra_app_id"
        const val ACTION_STOP = "io.shellify.app.action.STOP_BG_NOTIFICATIONS"

        /** Stops Tor and ends Shellify, see [TorExit]. */
        const val ACTION_EXIT = "io.shellify.app.action.STOP_TOR_AND_EXIT"

        @Suppress("MagicNumber")
        private const val SERVICE_NOTIFICATION_ID = 0x06_5E_57_1C
        const val SERVICE_CHANNEL_ID = "shellify_bg_service"
        private const val TAG = "BgNotificationService"
        private const val TOR_STARTUP_TIMEOUT_MS = 90_000L

        /** Main thread only. */
        var isRunning = false
            private set
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Background GeckoSession created only when the Activity for this app is not active.
    // Accessed exclusively on the main thread.
    private var backgroundSession: GeckoSession? = null
    private var backgroundAppId: Long = -1L
    private var backgroundPartition: SessionPartition? = null
    private var backgroundCertificates: ClientCertificateSession? = null

    // Overridden in tests: Gecko itself does not run on the JVM.
    @VisibleForTesting
    internal var sessionFactory: (GeckoSessionSettings) -> GeckoSession = { GeckoSession(it) }

    // Stands for the background session in the list of open Tor sessions. One object per attempt, so
    // that an abandoned attempt cannot release Tor for the one that replaced it.
    private var backgroundTorToken: Any? = null

    // Follows the partition of the app the service was last started for.
    private var sessionJob: Job? = null

    // True until it is settled whether the app gets a background session. Main thread only.
    private var isStarting = false

    // The app named in the notification, null for a private one. Main thread only.
    private var shownAppName: String? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        val torManager = (application as? WebViewServiceProvider)?.torManager ?: return
        // The way out of Tor is offered from the moment the process is on it.
        scope.launch(Dispatchers.Main) { torManager.isSharedByAllApps.drop(1).collect { updateNotification() } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // MUST be the very first statement: Android will ANR if startForeground is not
        // called promptly when the service is started via startForegroundService.
        if (!enterForeground() || (application as? WebViewServiceProvider)?.isRecoveryNeeded == true) {
            stopSelf()
            return START_NOT_STICKY
        }

        // Asked for just before the restart: Android would deliver a sticky command to the new process.
        if ((application as? WebViewServiceProvider)?.processRestart?.isRestarting == true) {
            stopSelf()
            return START_NOT_STICKY
        }

        // Whatever is still waiting for Tor was meant for the previous command.
        sessionJob?.cancel()
        isStarting = false

        if (intent?.action == ACTION_STOP) {
            closeBackgroundSession()
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_EXIT) {
            closeBackgroundSession()
            // Android would deliver earlier commands again if the process ended too soon.
            stopSelf(startId - 1)
            (application as WebViewServiceProvider).torExit.exitNow {
                // Not if the service got a new command since, for an app that was opened while a download was finishing.
                stopSelf(startId)
            }
            return START_NOT_STICKY
        }

        val appId = intent?.getLongExtra(EXTRA_APP_ID, -1L) ?: -1L
        if (appId == -1L) {
            stopSelf()
            return START_NOT_STICKY
        }

        isStarting = true
        sessionJob = scope.launch {
            launch { followAppName(appId) }
            manageSession(appId)
        }
        // Only the latest app is to come back.
        stopSelf(startId - 1)
        // If the process ends, Android starts the service again for the same app, and not without one.
        return START_REDELIVER_INTENT
    }

    // Android 12 and later may refuse this to a service that was started again in the background.
    private fun enterForeground(): Boolean = try {
        startForeground(SERVICE_NOTIFICATION_ID, buildServiceNotification())
        true
    } catch (e: IllegalStateException) {
        Log.w(TAG, "Not allowed to run in the foreground; stopping service", e)
        false
    }

    /** Closing the last Tor app takes the process off Tor, which would otherwise outlive it because of this service. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        // The background session of the app that was just closed may still be starting. onSettled() follows then.
        if (!isStarting) (application as? WebViewServiceProvider)?.torExit?.exitIfUnused()
    }

    // Must be called on the main thread, where a cancelled attempt can no longer get here.
    private fun onSettled(provider: WebViewServiceProvider) {
        isStarting = false
        // Shellify may have been closed while the session was starting.
        provider.torExit.exitIfUnused()
    }

    // The app may be locked or renamed while the service runs.
    private suspend fun followAppName(appId: Long) =
        (application as WebViewServiceProvider).observeWebApp(appId)
            .map { app -> app?.takeUnless { it.isPrivate }?.name }
            .distinctUntilChanged()
            .collect { name ->
                withContext(Dispatchers.Main) {
                    shownAppName = name
                    updateNotification()
                }
            }

    private suspend fun manageSession(appId: Long) {
        val provider = application as WebViewServiceProvider

        // GeckoView native libs must be loaded before anything touches the runtime.
        provider.injectAndLoadGeckoView()

        val webApp = provider.getWebAppById(appId)
        if (webApp == null) Log.w(TAG, "WebApp $appId not found; stopping service")

        // If the Activity is still showing this app, its GeckoSession and WebNotificationDelegate
        // are already handling notifications. Just keep the process alive and do nothing else.
        if (webApp != null && provider.activeWebViewApps.value.contains(appId)) {
            Log.d(TAG, "Activity active for $appId, process keepalive only")
            withContext(Dispatchers.Main) { onSettled(provider) }
            return
        }

        // Activity is gone: keep a background session to go on receiving notifications. It runs in the
        // same partition as the Activity, or a shared-space app would be logged out here, and moves
        // when the partition changes, even while the previous attempt is still waiting for Tor.
        provider.observeSessionPartition(appId).collectLatest { partition ->
            withContext(Dispatchers.Main) {
                isStarting = true
                moveBackgroundSession(provider, appId, partition)
                onSettled(provider)
            }
        }
    }

    // Must be called on the main thread. The only place that opens a background session.
    private suspend fun moveBackgroundSession(provider: WebViewServiceProvider, appId: Long, partition: SessionPartition?) {
        // Never for incognito: this would reopen the site in the app's persistent partition.
        if (partition == null || partition.isIncognito) {
            closeBackgroundSession()
            stopSelf()
            return
        }
        if (backgroundSession != null && backgroundAppId == appId && backgroundPartition == partition) {
            Log.d(TAG, "Background session already running for $appId")
            return
        }
        // Close any session left over from a different app or partition before anything else happens.
        closeBackgroundSession()

        val dispatcher = provider.notificationDispatcher ?: run {
            Log.w(TAG, "No dispatcher available; skipping background session")
            return
        }
        // Read again for every partition: the app may have been switched to Tor, or to another user agent, since the last one.
        val webApp = provider.getWebAppById(appId) ?: return stopSelf()
        val userAgent = webApp.effectiveUaMode(provider.themeManager.defaultUaMode.first())
        val open = { openSession(provider, webApp, dispatcher, partition, userAgent) }
        // The route may have changed since the partition was read: then a new one follows. Until then Tor is safe, a proxy is not.
        when {
            webApp.useTor || partition.useTor -> openTorSession(provider, webApp, open)
            webApp.customProxy != partition.customProxy -> Log.d(TAG, "The proxy of $appId has changed; waiting for its partition")
            else -> openOnRoute(provider, webApp, open)
        }
    }

    // Must be called on the main thread. The app stays closed if this process belongs to the route of another app.
    private suspend fun openOnRoute(provider: WebViewServiceProvider, webApp: WebApp, open: () -> Unit) {
        val entry = enterRoute(provider.geckoEngineManager, webApp.geckoRoute)
        when {
            entry != RouteEntry.READY -> {
                Log.w(TAG, "The route of app ${webApp.id} is $entry; stopping service")
                stopSelf()
            }
            provider.activeWebViewApps.value.contains(webApp.id) -> Log.d(TAG, "Activity came back for ${webApp.id}")
            else -> open()
        }
    }

    // Must be called on the main thread. Without a confirmed Tor route the app gets no background session.
    private suspend fun openTorSession(provider: WebViewServiceProvider, webApp: WebApp, open: () -> Unit) {
        val token = Any()
        try {
            val isRouted = provider.torManager.awaitReady(token, TOR_STARTUP_TIMEOUT_MS, webApp.preserveTorIdentity) &&
                enterRoute(provider.geckoEngineManager, GeckoRoute.Tor) == RouteEntry.READY
            when {
                !isRouted -> {
                    Log.w(TAG, "No Tor route for app ${webApp.id}; stopping service")
                    stopSelf()
                }
                provider.activeWebViewApps.value.contains(webApp.id) -> Log.d(TAG, "Activity came back for ${webApp.id}")
                else -> {
                    backgroundTorToken = token
                    open()
                }
            }
        } finally {
            if (backgroundTorToken !== token) provider.torManager.release(token)
        }
    }

    // Must be called on the main thread. Without a runtime Gecko never answers, and nothing else has created
    // one if Android started this service in a new process.
    private suspend fun enterRoute(engineManager: GeckoEngineManager, route: GeckoRoute): RouteEntry {
        engineManager.getRuntime()
        return engineManager.routing.enter(route)
    }

    // Must be called on the main thread. The app itself keeps its private id, which also names its
    // notification channel; only the session uses the one of [partition].
    private fun openSession(
        provider: WebViewServiceProvider,
        webApp: WebApp,
        dispatcher: PwaNotificationDispatcher,
        partition: SessionPartition,
        userAgent: UserAgentMode,
    ) {
        val certificates = ClientCertificateSession.inBackground(webApp.copy(isolationId = partition.isolationId))
        val cb = buildCallback(webApp, dispatcher, provider.clientCertificates, certificates)
        val runtime = provider.geckoEngineManager.getRuntime()
        runtime.setWebNotificationDelegate(GeckoNotificationDelegate(cb))

        val settings = GeckoSessionSettings.Builder()
            .contextId(partition.isolationId)
            .useTrackingProtection(webApp.adBlockEnabled)
            .build()
        val session = sessionFactory(settings)
        session.settings.applyUserAgent(userAgent)
        // A site behind mTLS gets the remembered certificate. Nobody is here to choose another one.
        session.promptDelegate = GeckoCertificatePromptDelegate(cb) { provider.geckoEngineManager.routing.appProxy }
        session.open(runtime)
        NotificationDelegateFactory.attach(session, cb)
        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest,
            ): GeckoResult<AllowOrDeny>? {
                val isBlocked = isPlainHttpBlocked(request.uri, webApp.allowHttp)
                return GeckoResult.fromValue(if (isBlocked) AllowOrDeny.DENY else AllowOrDeny.ALLOW)
            }
        }
        if (isPlainHttpBlocked(webApp.url, webApp.allowHttp)) {
            Log.w(TAG, "Plain HTTP is not allowed (appId=${webApp.id})")
        } else {
            session.loadUri(webApp.url)
        }

        backgroundSession = session
        backgroundAppId = webApp.id
        backgroundPartition = partition
        backgroundCertificates = certificates
        Log.i(TAG, "Background session started (appId=${webApp.id})")
    }

    private fun buildCallback(
        webApp: WebApp,
        dispatcher: PwaNotificationDispatcher,
        clientCertificates: ClientCertificateManager,
        certificates: ClientCertificateSession,
    ): BrowserEngineCallback =
        object : BrowserEngineCallback {
            override fun onClientCertificateRequested(request: ClientCertificateRequest) =
                clientCertificates.request(certificates, request)
            // On the main thread, where the events of a site stay in the order they came in.
            override fun onNotificationReceived(title: String, body: String?, iconUrl: String?, tag: String?) {
                scope.launch(Dispatchers.Main) { dispatcher.dispatch(webApp, title, body, iconUrl, tag) }
            }
            override fun onNotificationClosed(tag: String) {
                scope.launch(Dispatchers.Main) { dispatcher.close(webApp.id, tag) }
            }
            override fun onNotificationPermissionRequested(onResult: (Boolean) -> Unit) {
                // Background: no dialog available, so respect the stored permission.
                onResult(webApp.notificationPermission == NotificationPermission.GRANTED)
            }
            override fun onPageStarted(url: String?) = Unit
            override fun onPageFinished(url: String?) = Unit
            override fun onProgressChanged(progress: Int) = Unit
            override fun onTitleChanged(title: String?) = Unit
            override fun onIconReceived(icon: Bitmap?) = Unit
            override fun onError(errorCode: Int, description: String) {
                Log.w(TAG, "Background session error $errorCode: $description")
            }
            override fun onSslError(error: String) {
                Log.w(TAG, "Background session SSL error: $error")
            }
            override fun onExternalLink(url: String) = Unit
            override fun onShowCustomView(view: View?, callback: Any?) = Unit
            override fun onHideCustomView() = Unit
        }

    // Must be called on the main thread.
    private fun closeBackgroundSession() {
        backgroundSession?.close()
        (backgroundSession?.promptDelegate as? GeckoCertificatePromptDelegate)?.abandonCertificatePrompts()
        backgroundSession = null
        backgroundAppId = -1L
        backgroundPartition = null
        backgroundCertificates?.let { (application as WebViewServiceProvider).clientCertificates.endSession(it) }
        backgroundCertificates = null
        backgroundTorToken?.let { (application as WebViewServiceProvider).torManager.release(it) }
        backgroundTorToken = null
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isRunning = false
        scope.cancel()
        // onDestroy runs on the main thread: safe to close the session directly.
        closeBackgroundSession()
        super.onDestroy()
    }

    // On the main thread only, so that it cannot bring the notification back after onDestroy().
    @Suppress("MissingPermission") // Foreground service notification; POST_NOTIFICATIONS declared in manifest
    private fun updateNotification() =
        NotificationManagerCompat.from(this).notify(SERVICE_NOTIFICATION_ID, buildServiceNotification())

    private fun buildServiceNotification(): Notification {
        val appName = shownAppName
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(SERVICE_CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                SERVICE_CHANNEL_ID,
                getString(R.string.bg_notification_service_title),
                NotificationManager.IMPORTANCE_LOW,
            )
            manager.createNotificationChannel(channel)
        }

        val contentText = if (appName != null) {
            getString(R.string.bg_notification_service_text, appName)
        } else {
            getString(R.string.bg_notification_service_text_generic)
        }

        return NotificationCompat.Builder(this, SERVICE_CHANNEL_ID)
            .setSmallIcon(applicationInfo.icon)
            .setContentTitle(getString(R.string.bg_notification_service_title))
            .setContentText(contentText)
            .setOngoing(true)
            .apply { if ((application as? WebViewServiceProvider)?.torManager?.isSharedByAllApps?.value == true) addTorExit(contentText) }
            .build()
    }

    private fun NotificationCompat.Builder.addTorExit(contentText: String) {
        val intent = Intent(this@BackgroundNotificationService, BackgroundNotificationService::class.java).setAction(ACTION_EXIT)
        val exit = PendingIntent.getService(this@BackgroundNotificationService, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        setStyle(NotificationCompat.BigTextStyle().bigText(contentText + "\n" + getString(R.string.bg_notification_tor_exit_text)))
        addAction(0, getString(R.string.bg_notification_tor_exit), exit)
    }
}
