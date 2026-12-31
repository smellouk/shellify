package io.shellify.app.presentation.webview

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.shellify.app.core.clientcert.ClientCertificateManager
import io.shellify.app.core.clientcert.ClientCertificateSession
import io.shellify.app.core.engine.BrowserEngine
import io.shellify.app.core.engine.GeckoViewEngine
import io.shellify.app.core.engine.TorManager
import io.shellify.app.core.engine.TorState
import io.shellify.app.core.isolation.IsolatedDataCleaner
import io.shellify.app.core.isolation.IsolationManager
import io.shellify.app.core.security.PasswordManager
import io.shellify.app.core.theme.ThemeManager
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.LockType
import io.shellify.app.domain.model.NotificationPermission
import io.shellify.app.domain.model.SessionPartition
import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.model.WebLinkResult
import io.shellify.app.domain.usecase.DeleteAllAppsUseCase
import io.shellify.app.domain.usecase.ParseWebLinkUseCase
import io.shellify.app.domain.usecase.UpdateWebAppUseCase
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class WebViewViewModel(
    private val initialApp: WebApp,
    private val isolationManager: IsolationManager,
    private val updateWebApp: UpdateWebAppUseCase,
    private val passwordManager: PasswordManager,
    private val notificationDispatcher: PwaNotificationDispatcher? = null,
    private val deleteAllAppsUseCase: DeleteAllAppsUseCase? = null,
    private val dataCleaner: IsolatedDataCleaner? = null,
    private val themeManager: ThemeManager? = null,
    private val torManager: TorManager? = null,
    /**
     * The partition this session runs in: private, shared by the category, or ephemeral. Kept apart
     * from [WebApp.isolationId] because the session's id must never replace the stored one.
     */
    val sessionIsolationId: String = initialApp.isolationId,
    private val clientCertificates: ClientCertificateManager? = null,
) : ViewModel() {

    val certificateSession = ClientCertificateSession.of(initialApp.copy(isolationId = sessionIsolationId))

    sealed interface PermissionDialogState {
        data object Hidden : PermissionDialogState
        data class Shown(val appName: String) : PermissionDialogState
    }

    private val _uiState = MutableStateFlow(WebViewUiState(app = initialApp))
    val uiState: StateFlow<WebViewUiState> = _uiState.asStateFlow()

    private val _commands = MutableSharedFlow<WebViewCommand>(replay = 1, extraBufferCapacity = 16)
    val commands: SharedFlow<WebViewCommand> = _commands.asSharedFlow()

    // No replay: returning from the share sheet restarts the collector and would share again.
    private val _linkEvents = MutableSharedFlow<WebViewLinkEvent>(extraBufferCapacity = 1)
    val linkEvents: SharedFlow<WebViewLinkEvent> = _linkEvents.asSharedFlow()

    val findInPage = FindInPageController(_uiState, canSearch = ::canUseLinks)

    private val _permissionDialog = MutableStateFlow<PermissionDialogState>(PermissionDialogState.Hidden)
    val permissionDialog: StateFlow<PermissionDialogState> = _permissionDialog.asStateFlow()

    // Holds the pending callback from the engine until the user answers the dialog.
    private var pendingPermissionResult: ((Boolean) -> Unit)? = null

    // Tag of the notification that is shown once the user allows it. Main thread only.
    private var tagAwaitingPermission: String? = null

    // An update reads the stored app and saves it again, so two at once could undo each other.
    private val saveLock = Mutex()

    private var loadFailed = false
    private val visitedUrls = mutableSetOf<String>()

    private val parseWebLink = ParseWebLinkUseCase()

    /**
     * A link to open in place of the app's own address, until the engine has been told to load it.
     * Kept apart from the app itself, which is saved whenever a setting changes.
     */
    var pendingLink: String? = null
        private set

    // The link this session was last sent to, unless the app's own address was loaded since.
    private var openedLink: String? = null

    /**
     * What a session that replaces this one, in another partition, has to open. The next session may
     * be a normal one that keeps history or has no Tor, so an incognito or Tor session never passes on
     * what it has shown.
     */
    val linkForNextSession: String?
        get() = pendingLink ?: openedLink.takeUnless { initialApp.alwaysIncognito || initialApp.useTor }

    /** True from [onPartitionLeft] until the restart: this session must not load anything more. */
    var isPartitionLeft = false
        private set

    // Set once the current Activity is unlocked and its engine may load.
    private var readyApp: WebApp? = null

    // The address the user gave the app after the Activity had read it.
    private var changedAddress: String? = null
    private var firstLoadJob: Job? = null

    // A Tor app whose page is held back until Tor is connected.
    private var appAwaitingTor: WebApp? = null
    private var torTimeout: Job? = null
    private var isTorSessionOpen = false
    private var hasLoadFailedWithoutTor = false

    init {
        viewModelScope.launch {
            val authState = resolveAuthState()
            _uiState.update { it.copy(authState = authState) }
        }
        // For Tor apps, prime the UI state to Connecting before the first TorState emission
        // arrives from TorManager. Without this, the initial TorState.Stopped means the
        // Tor connecting overlay is not visible during the startup gap, so GeckoView crash-
        // recovery errors (e.g. proxy unavailable after a :tor process restart) flash through.
        if (initialApp.useTor) {
            _uiState.update { it.copy(torState = TorState.Connecting) }
        }
        // Collect TorState from TorManager and forward to UiState so the Activity/Compose layer
        // can reactively update the bootstrap chip and toolbar without direct TorManager access.
        torManager?.let { tm ->
            viewModelScope.launch {
                tm.torState.collect { newState ->
                    _uiState.update { it.copy(torState = newState) }
                    onTorStateChanged(newState)
                }
            }
        }
    }

    private suspend fun resolveAuthState(): AuthState {
        return when (initialApp.lockType) {
            LockType.NONE -> AuthState.Authenticated
            LockType.PASSWORD -> {
                val hash = passwordManager.passwordHash.first()
                if (hash != null) {
                    val failedAttempts = passwordManager.getFailedAttempts(initialApp.id)
                    val wipeEnabled = passwordManager.wipeOnFailedAttempts.first()
                    AuthState.PasswordRequired(
                        hash = hash,
                        failedAttempts = failedAttempts,
                        wipeEnabled = wipeEnabled,
                    )
                } else {
                    AuthState.Authenticated
                }
            }
            LockType.SYSTEM -> AuthState.SystemLockRequired
        }
    }

    fun onPageStarted(url: String?) {
        if (url?.startsWith("about:") == true) return
        loadFailed = false
        url?.let { visitedUrls += it }
        _uiState.update { it.copy(isReadingModeActive = false, isPageLoaded = false) }
        findInPage.close()
    }

    fun onPageFinished(url: String?) {
        _uiState.update { it.copy(isRetrying = false, isPageLoaded = true) }
        if (!loadFailed) {
            _uiState.update { it.copy(error = null) }
        }
        url?.let { visitedUrls += it }
    }

    fun onError(code: Int, desc: String) {
        // Shellify's own decision, so neither Tor nor a missing connection can be the reason.
        if (code == BrowserEngine.ERROR_HTTP_BLOCKED || code == GeckoViewEngine.ERROR_ROUTE_TAKEN) {
            loadFailed = true
            _uiState.update { it.copy(error = WebLoadError.from(code, desc), isPageLoaded = true, isRetrying = false) }
            return
        }
        // Gecko also reports how the page ended after a login that was refused, but no longer why.
        if (loadFailed && _uiState.value.error == WebLoadError.ProxyLogin) return
        // Suppress errors that arrive while the Tor circuit is not yet ready. They indicate
        // SOCKS-proxy unavailability (expected during bootstrapping), not real page failures.
        // The Tor connecting overlay covers the screen during this phase, so surfacing an
        // error screen here would be confusing; the page is loaded again once Tor is back.
        val isTorDown = initialApp.useTor && _uiState.value.torState !is TorState.Ready
        if (isTorDown && code != GeckoViewEngine.ERROR_TOR_ROUTING) {
            hasLoadFailedWithoutTor = true
            return
        }
        loadFailed = true
        val isCutOff = isCutOffWithTor()
        if (isCutOff) hasLoadFailedWithoutTor = true
        val error = if (isCutOff) WebLoadError.SharedTorDown else WebLoadError.from(code, desc, isProxied = initialApp.customProxy != null)
        _uiState.update { it.copy(error = error, isPageLoaded = true) }
    }

    /** The page before the blocked one was never replaced, so nothing loads that would clear the error. */
    fun onBlockedPageLeft() {
        loadFailed = false
        _uiState.update { it.copy(error = null, isPageLoaded = true, isRetrying = false) }
    }

    fun onSslError(error: String) {
        loadFailed = true
        _uiState.update { it.copy(error = WebLoadError.SslError, isPageLoaded = true) }
    }

    /** Whether a plain app has no connection because an earlier Tor app put the whole process on Tor. */
    private fun isCutOffWithTor(): Boolean = !initialApp.useTor && initialApp.customProxy == null &&
        initialApp.engineType == EngineType.GECKOVIEW &&
        torManager?.isSharedByAllApps?.value == true && _uiState.value.torState !is TorState.Ready

    fun onRetry() {
        if (appAwaitingTor != null) {
            onTorRetry()
            return
        }
        _uiState.update { it.copy(isRetrying = true) }
        if (_uiState.value.error != WebLoadError.HttpBlocked && isCutOffWithTor()) {
            reconnectSharedTor()
            return
        }
        viewModelScope.launch { _commands.emit(WebViewCommand.Reload) }
    }

    /**
     * The engine has a new user agent, which an open page only gets by loading again. Returns whether
     * it may do so now. Otherwise the page is loaded later anyway: a link or a command is still waiting,
     * or Tor is down, and then nothing may be requested before it is back.
     */
    fun onUserAgentChanged(): Boolean {
        val isLoadWaiting = pendingLink != null || appAwaitingTor != null ||
            _commands.replayCache.lastOrNull().let { it is WebViewCommand.LoadUrl || it is WebViewCommand.Reload }
        if (isPartitionLeft || isLoadWaiting) return false
        val isTorDown = initialApp.useTor && torManager?.torState?.value !is TorState.Ready
        if (isTorDown || isCutOffWithTor()) {
            hasLoadFailedWithoutTor = true
            return false
        }
        return true
    }

    /**
     * Compares the stored [address] of the app with the one this session uses, whenever the user returns to
     * it. Returns whether the new one is about to be loaded, so that nobody else reloads the old page.
     */
    fun onAddressRead(address: String): Boolean {
        // The settings save every letter, so an address can be left half typed.
        val isUsable = parseWebLink(address) is WebLinkResult.Valid
        if (isPartitionLeft || address == currentApp().url || !isUsable) return false
        changedAddress = address
        _uiState.update { it.copy(app = currentApp().copy(url = address)) }
        // Still locked, or a link is about to load: neither may be overtaken.
        val app = readyApp ?: return false
        if (pendingLink != null) return false
        openedLink = null
        onAppReady(app)
        return true
    }

    fun toggleReadingMode() {
        val nowActive = !_uiState.value.isReadingModeActive
        _uiState.update { it.copy(isReadingModeActive = nowActive) }
        findInPage.close()
        viewModelScope.launch {
            if (nowActive) {
                _commands.emit(WebViewCommand.LoadReadingMode)
            } else {
                _commands.emit(WebViewCommand.Reload)
            }
        }
    }

    fun onAdBlockChanged(on: Boolean) {
        changeApp { it.copy(adBlockEnabled = on) }
        // Takes the full path, so that a Tor app waits for Tor and a link that is still waiting is not lost.
        onAppReady(currentApp())
    }

    fun onTranslateChanged(on: Boolean) {
        changeApp { it.copy(translateEnabled = on) }
    }

    fun onFullscreenChanged(on: Boolean) {
        changeApp { it.copy(isFullscreen = on) }
    }

    fun onLockChanged(on: Boolean) {
        changeApp { it.copy(lockType = if (on) LockType.PASSWORD else LockType.NONE) }
    }

    fun onClearData() {
        viewModelScope.launch {
            clearSessionData()
            // An Activity that was recreated meanwhile and is still locked opens the page itself once unlocked.
            if (readyApp != null) onAppReady(currentApp())
        }
    }

    /** True when the app must now run elsewhere than in the partition this session was opened with. */
    fun hasLeftPartition(current: SessionPartition): Boolean = when {
        current.isIncognito != initialApp.alwaysIncognito || current.useTor != initialApp.useTor -> true
        current.customProxy != initialApp.customProxy -> true
        // An incognito session has its own ephemeral id, which never equals the stored one.
        current.isIncognito -> false
        else -> current.isolationId != sessionIsolationId
    }

    private suspend fun clearSessionData() {
        setOf(sessionIsolationId, initialApp.isolationId).forEach { isolationManager.clearData(it) }
        clientCertificates?.clear(certificateSession)
    }

    /** Makes the session's cookies visible to other apps in the same partition. */
    fun flushSession() {
        // An incognito session is discarded, so nothing of it should be forced to disk.
        if (!initialApp.alwaysIncognito) isolationManager.flush(sessionIsolationId)
    }

    fun onSessionEnd() {
        releaseTor()
        if (initialApp.alwaysIncognito) {
            isolationManager.discardSession(sessionIsolationId)
        } else {
            isolationManager.onSessionEnd(sessionIsolationId, visitedUrls)
        }
    }

    override fun onCleared() = releaseTor()

    /**
     * Called whenever the Activity becomes visible. Android may refuse to restart Tor while the app is in
     * the background, so a daemon that died there is started again here. The page itself is left as it is.
     */
    fun onSessionStart() {
        if (isTorSessionOpen) openTorSession()
    }

    /**
     * Called for every new Activity instance, before anything can load. This ViewModel outlives a
     * recreated Activity, so whatever the previous engine was still meant to load is dropped here.
     */
    fun onEngineCreated(link: String?) {
        // Left the partition and came back to it before the restart: the page was closed all the same.
        val linkToOpen = link ?: linkForNextSession.takeIf { isPartitionLeft }
        isPartitionLeft = false
        changedAddress = null
        dropWaitingLoad()
        storeLink(linkToOpen)
    }

    /**
     * Opens [link] in this running app. While the app is locked, or Tor is still starting, the link
     * waits and becomes the first page to load.
     */
    fun onLinkReceived(link: String?) {
        if (!storeLink(link)) return
        val app = readyApp ?: return // Also after [onPartitionLeft]: the next session opens it.
        when {
            firstLoadJob?.isActive == true -> Unit
            // Tor may have stopped while the app was in the background, so take the full path again.
            appAwaitingTor == null -> onAppReady(app)
            _uiState.value.error != null -> onTorRetry()
        }
    }

    /**
     * Called once the engine has been told to load [command]. [commands] replays its last value when
     * the Activity comes back to the foreground, which would load the page again over wherever the
     * user has gone since.
     */
    fun onLoadHandled(command: WebViewCommand.LoadUrl) {
        openedLink = command.url.takeIf { it == pendingLink }
        if (command.url == pendingLink) pendingLink = null
        dropReplayed { it == command }
    }

    /**
     * The same for [WebViewCommand.Reload] and [WebViewCommand.LoadReadingMode]. The other commands need
     * no such call: they close the Activity or do nothing.
     */
    fun onPageCommandHandled(command: WebViewCommand) = dropReplayed { it == command }

    /**
     * The app now belongs to another partition, and the Activity restarts as soon as it is visible.
     * Until then this session must not load anything more, neither a waiting page nor a new link.
     */
    fun onPartitionLeft() {
        isPartitionLeft = true
        dropWaitingLoad()
    }

    private fun dropWaitingLoad() {
        readyApp = null
        firstLoadJob?.cancel()
        if (appAwaitingTor != null) torTimeout?.cancel()
        appAwaitingTor = null
        hasLoadFailedWithoutTor = false
        dropReplayed {
            it is WebViewCommand.LoadUrl || it is WebViewCommand.Reload || it is WebViewCommand.LoadReadingMode
        }
        onOpenLinkDismissed()
        findInPage.close()
    }

    private fun storeLink(link: String?): Boolean {
        val result = link?.let { parseWebLink(it) } as? WebLinkResult.Valid ?: return false
        pendingLink = result.url
        return true
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun dropReplayed(shouldDrop: (WebViewCommand) -> Boolean) {
        if (_commands.replayCache.lastOrNull()?.let(shouldDrop) == true) _commands.resetReplayCache()
    }

    private suspend fun emitFirstLoad(app: WebApp) = _commands.emit(WebViewCommand.LoadUrl(pendingLink ?: app.url))

    /**
     * Called when authentication is resolved and the app is ready to load. Loads [pendingLink] if
     * there is one, otherwise the app's own address.
     *
     * Tor apps load nothing before Tor is connected (T-02-23).
     */
    fun onAppReady(readApp: WebApp) {
        if (isPartitionLeft) return
        // Read when the Activity was created, which can be long before the user has unlocked it.
        val app = readApp.copy(url = changedAddress ?: readApp.url)
        readyApp = app
        _uiState.update { state -> state.copy(app = state.app?.copy(url = app.url)) }
        firstLoadJob?.cancel()
        if (!app.useTor) {
            firstLoadJob = viewModelScope.launch { emitFirstLoad(app) }
            return
        }
        if (torManager == null) {
            _uiState.update { it.copy(error = WebLoadError.TorUnavailable, isPageLoaded = true) }
            return
        }
        appAwaitingTor = app
        openTorSession()
        showTorConnecting(torManager)
        startTorTimeout()
        // Tor may have been connected all along, in which case no change will be reported.
        if (torManager.torState.value is TorState.Ready) onTorStateChanged(TorState.Ready)
    }

    /** Starts Tor again after it failed or timed out. */
    fun onTorRetry() {
        val tm = torManager ?: return
        if (tm.torState.value is TorState.Ready) return
        showTorConnecting(tm)
        tm.retry()
        if (appAwaitingTor != null) startTorTimeout()
    }

    // After a timeout the manager is still connecting, so it has no change to report.
    private fun showTorConnecting(tm: TorManager) {
        val state = tm.torState.value
        val error = if (initialApp.useTor) null else _uiState.value.error
        _uiState.update { it.copy(error = error, torState = if (state is TorState.Connecting) state else it.torState) }
    }

    // The page is loaded again by onTorStateChanged(). A daemon that is still connecting is given its time first.
    private fun reconnectSharedTor() {
        hasLoadFailedWithoutTor = true
        if (_uiState.value.torState !is TorState.Connecting) onTorRetry()
        if (torTimeout?.isActive != true) startTorTimeout()
    }

    private fun openTorSession() {
        isTorSessionOpen = true
        torManager?.ensureStarted(this, keepIdentity = initialApp.preserveTorIdentity)
    }

    private fun releaseTor() {
        isTorSessionOpen = false
        appAwaitingTor = null
        torTimeout?.cancel()
        torManager?.release(this)
    }

    private fun onTorStateChanged(state: TorState) {
        val app = appAwaitingTor
        if (state is TorState.Error) {
            torTimeout?.cancel()
            _uiState.update { it.copy(isRetrying = false) }
        }
        if (state is TorState.Error && app != null) {
            _uiState.update { it.copy(error = WebLoadError.from(-1, state.message)) }
        }
        if (state !is TorState.Ready) return
        torTimeout?.cancel()
        appAwaitingTor = null
        if (app != null) {
            _uiState.update { it.copy(error = null) }
            firstLoadJob = viewModelScope.launch { emitFirstLoad(app) }
        } else if (hasLoadFailedWithoutTor && !isPartitionLeft) {
            viewModelScope.launch { _commands.emit(WebViewCommand.Reload) }
        }
        hasLoadFailedWithoutTor = false
    }

    // TorService can hang without ever reporting an error, which would leave the overlay up forever (CR-07).
    private fun startTorTimeout() {
        torTimeout?.cancel()
        torTimeout = viewModelScope.launch {
            delay(TOR_STARTUP_TIMEOUT_MS)
            val message = "Tor startup timed out after ${TOR_STARTUP_TIMEOUT_MS / 1_000}s"
            val error = if (initialApp.useTor) WebLoadError.from(-1, message) else WebLoadError.SharedTorDown
            _uiState.update { it.copy(error = error, isRetrying = false, torState = TorState.Error(message)) }
        }
    }

    /**
     * Gives all apps new Tor circuits. The page stays, and whatever it requests before Tor is connected
     * again fails. If that was the page itself, it is loaded again.
     */
    fun onNewTorIdentity() {
        torManager?.newIdentity()
        viewModelScope.launch { _commands.emit(WebViewCommand.NewTorIdentityRequested) }
    }

    /** Shows the panic-wipe confirmation dialog (triggered by 2s long-press on panic icon). */
    fun onPanicLongPress() {
        _uiState.update { it.copy(showPanicConfirm = true) }
    }

    /** Dismisses the panic confirmation dialog without any wipe action. */
    fun onPanicDismiss() {
        _uiState.update { it.copy(showPanicConfirm = false) }
    }

    /**
     * Executes the atomic 6-step panic wipe sequence after user confirmation:
     *  1. Clear every private and shared isolation partition
     *  2. Delete all apps from the DB via DeleteAllAppsUseCase
     *  3. Clear ThemeManager DataStore
     *  4. Clear PasswordManager DataStore
     *  5. Reset showPanicConfirm state
     *  6. Emit NavigateHome command
     *
     * All steps run sequentially inside a single coroutine so partial failure is minimised.
     * Per T-02-12: IsolationManager clearData calls are individually atomic; DeleteAllAppsUseCase
     * runs inside a Room transaction; DataStore edits are atomic.
     */
    fun executePanicWipe() = viewModelScope.launch {
        // Fail loudly if critical use cases are not wired. Their nullable type allows test
        // injection to omit them, but in production Factory.create() always provides both.
        // A null here means a misconfigured build where the wipe would silently skip clearing
        // isolation data: the most sensitive step (WR-05).
        checkNotNull(dataCleaner) { "executePanicWipe: dataCleaner not wired" }
        checkNotNull(deleteAllAppsUseCase) { "executePanicWipe: deleteAllAppsUseCase not wired" }
        dataCleaner.clearAll()
        deleteAllAppsUseCase.invoke()
        themeManager?.clearAll()
        passwordManager.clearAll()
        // Tor must not keep running once the data is gone (WR-01).
        torManager?.forceStop()
        _uiState.update { it.copy(showPanicConfirm = false) }
        _commands.emit(WebViewCommand.NavigateHome)
    }

    fun onPasswordVerified() {
        viewModelScope.launch(Dispatchers.IO) {
            passwordManager.clearFailedAttempts(initialApp.id)
        }
        _uiState.update { it.copy(authState = AuthState.Authenticated) }
    }

    fun recordFailedAttempt() {
        val current = _uiState.value.authState
        if (current !is AuthState.PasswordRequired) return
        val next = current.copy(failedAttempts = current.failedAttempts + 1)
        _uiState.update { it.copy(authState = next) }
        viewModelScope.launch(Dispatchers.IO) {
            passwordManager.recordFailedAttempt(initialApp.id)
        }
    }

    fun onWipeAndUnlock() {
        viewModelScope.launch(Dispatchers.IO) {
            clearSessionData()
            saveChange { it.copy(lockType = LockType.NONE) }
            _commands.emit(WebViewCommand.Finish)
        }
    }

    /**
     * Called when the engine fires a notification permission request.
     *
     * Three-branch behavior:
     * - GRANTED → invoke onResult(true) immediately
     * - DENIED  → invoke onResult(false) immediately
     * - NOT_ASKED → store callback, show dialog so the user can decide
     */
    fun onNotificationPermissionRequested(onResult: (Boolean) -> Unit) {
        val app = currentApp()
        when (app.notificationPermission) {
            NotificationPermission.GRANTED -> onResult(true)
            NotificationPermission.DENIED -> onResult(false)
            NotificationPermission.NOT_ASKED -> {
                pendingPermissionResult = onResult
                _permissionDialog.value = PermissionDialogState.Shown(app.name)
            }
        }
    }

    /** Takes over the notification settings of the [stored] app, which can change while this one is open. */
    fun onNotificationSettingsRead(stored: WebApp) {
        _uiState.update {
            it.copy(
                app = (it.app ?: initialApp).copy(
                    notificationPermission = stored.notificationPermission,
                    dndStartHour = stored.dndStartHour,
                    dndEndHour = stored.dndEndHour,
                ),
            )
        }
        // The open question was answered in the settings instead.
        if (stored.notificationPermission != NotificationPermission.NOT_ASKED) {
            closePermissionDialog(stored.notificationPermission == NotificationPermission.GRANTED)
        }
    }

    /**
     * Called by the Activity when the user taps Allow or Not Now in the permission dialog.
     * No-ops if the dialog is not currently shown: guards against double-invocation when
     * Material3 fires onDismissRequest after a button click.
     */
    fun onPermissionDialogResult(granted: Boolean) {
        if (_permissionDialog.value !is PermissionDialogState.Shown) return
        val newPermission = if (granted) NotificationPermission.GRANTED else NotificationPermission.DENIED
        changeApp { it.copy(notificationPermission = newPermission) }
        closePermissionDialog(granted)
    }

    private fun closePermissionDialog(granted: Boolean) {
        val cb = pendingPermissionResult
        pendingPermissionResult = null
        cb?.invoke(granted)
        _permissionDialog.value = PermissionDialogState.Hidden
    }

    /**
     * Called when the engine or JS bridge delivers a notification.
     * Delegates to PwaNotificationDispatcher for all gating and posting logic.
     */
    fun onNotificationReceived(
        title: String,
        body: String?,
        iconUrl: String?,
        tag: String?,
        isSilentUpdate: Boolean = false,
    ) {
        val app = currentApp()
        val disp = notificationDispatcher ?: return
        viewModelScope.launch {
            val result = disp.dispatch(app, title, body, iconUrl, tag, isSilentUpdate)
            if (result == PwaNotificationDispatcher.DispatchResult.Dropped.NotAsked) {
                tagAwaitingPermission = tag
                onNotificationPermissionRequested { granted ->
                    // The site may have closed it while the user was still being asked.
                    if (granted && tagAwaitingPermission == tag) {
                        viewModelScope.launch { disp.dispatch(currentApp(), title, body, iconUrl, tag) }
                    }
                }
            }
        }
    }

    /** Called when the site closed the notification it had shown under [tag]. */
    fun onNotificationClosed(tag: String) {
        val appId = initialApp.id
        val disp = notificationDispatcher ?: return
        viewModelScope.launch {
            if (tagAwaitingPermission == tag) tagAwaitingPermission = null
            disp.close(appId, tag)
        }
    }

    fun onShareLink(currentUrl: String?) = emitLinkEvent(currentUrl) { WebViewLinkEvent.Share(it) }

    fun onCopyLink(currentUrl: String?) = emitLinkEvent(currentUrl) { url ->
        val app = currentApp()
        // Keeps the address out of clipboard previews and keyboard history. Other apps' links are
        // ordinary text, and hiding them would only make a paste harder to recognise.
        WebViewLinkEvent.Copy(url, isSensitive = app.alwaysIncognito || app.useTor)
    }

    /** Never for an app with Tor or a proxy: the browser would contact the site with the user's real address. */
    fun onOpenInBrowser(currentUrl: String?) {
        if (currentApp().canLeaveForBrowser) emitLinkEvent(currentUrl) { WebViewLinkEvent.OpenInBrowser(it) }
    }

    private fun emitLinkEvent(currentUrl: String?, event: (String) -> WebViewLinkEvent) {
        if (!canUseLinks()) return
        // about:blank, data: and engine-internal pages have no address that works elsewhere.
        val url = (currentUrl?.let(parseWebLink::invoke) as? WebLinkResult.Valid)?.url
        _linkEvents.tryEmit(url?.let(event) ?: WebViewLinkEvent.NothingToShare)
    }

    fun onOpenLinkClicked() {
        if (canUseLinks()) _uiState.update { it.copy(showOpenLinkDialog = true, openLinkError = null) }
    }

    fun onOpenLinkTextChanged() = _uiState.update { it.copy(openLinkError = null) }

    fun onOpenLinkDismissed() = _uiState.update { it.copy(showOpenLinkDialog = false, openLinkError = null) }

    /**
     * Loads [input] in the current web app. Another domain opens in place, exactly like a link the
     * user taps in the page, so this gives no access that the page itself would not have.
     */
    fun onOpenLinkSubmitted(input: String) {
        if (!canUseLinks()) return
        // Same gate as onAppReady: nothing may load before the Tor circuit exists.
        if (currentApp().useTor && _uiState.value.torState !is TorState.Ready) {
            _uiState.update { it.copy(openLinkError = OpenLinkError.TOR_NOT_READY) }
            return
        }
        when (val result = parseWebLink(input)) {
            is WebLinkResult.Valid -> {
                onOpenLinkDismissed()
                pendingLink = result.url
                firstLoadJob?.cancel()
                firstLoadJob = viewModelScope.launch { emitFirstLoad(currentApp()) }
            }
            WebLinkResult.UnsupportedScheme ->
                _uiState.update { it.copy(openLinkError = OpenLinkError.UNSUPPORTED_SCHEME) }
            WebLinkResult.Invalid -> _uiState.update { it.copy(openLinkError = OpenLinkError.INVALID) }
        }
    }

    // The control center can still be open over the hidden page of a partition the app has left.
    private fun canUseLinks(): Boolean = !isPartitionLeft && _uiState.value.authState == AuthState.Authenticated

    private fun currentApp(): WebApp = _uiState.value.app ?: initialApp

    /**
     * Changes the open app and, separately, the stored one, whose other settings may be newer by now.
     * The running page takes over only some of those, such as the notification settings.
     */
    private fun changeApp(change: (WebApp) -> WebApp) {
        val updated = change(currentApp())
        _uiState.update { it.copy(app = updated) }
        // Undispatched: takes its place in the queue at once, so changes are saved in the order they were made.
        viewModelScope.launch(Dispatchers.IO, CoroutineStart.UNDISPATCHED) { saveChange(change) }
    }

    private suspend fun saveChange(change: (WebApp) -> WebApp) {
        saveLock.withLock { updateWebApp(initialApp.id, change) }
    }

    companion object {
        /**
         * Maximum time to wait for [TorState.Ready] or [TorState.Error] before aborting.
         * Prevents the Tor connecting overlay from freezing the UI indefinitely when
         * TorService hangs or crashes without emitting a status broadcast (CR-07).
         */
        internal const val TOR_STARTUP_TIMEOUT_MS = 90_000L
    }

    class Factory(
        private val app: WebApp,
        private val services: WebViewServiceProvider,
        private val sessionIsolationId: String,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            WebViewViewModel(
                initialApp = app,
                isolationManager = services.isolationManager,
                updateWebApp = services.updateWebApp,
                passwordManager = services.passwordManager,
                notificationDispatcher = services.notificationDispatcher,
                deleteAllAppsUseCase = services.deleteAllApps,
                dataCleaner = services.dataCleaner,
                themeManager = services.themeManager,
                torManager = services.torManager,
                sessionIsolationId = sessionIsolationId,
                clientCertificates = services.clientCertificates,
            ) as T
    }
}
