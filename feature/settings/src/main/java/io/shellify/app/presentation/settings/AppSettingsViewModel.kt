package io.shellify.app.presentation.settings

import android.content.Context
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.shellify.app.core.clientcert.ClientCertificateManager
import io.shellify.app.core.engine.GeckoEngineManager
import io.shellify.app.core.engine.GeckoInstallState
import io.shellify.app.core.iconpack.SimpleIconEntry
import io.shellify.app.core.iconpack.SimpleIconsManager
import io.shellify.app.core.iconpack.SimpleIconsReader
import io.shellify.app.core.iconpack.SimpleIconsState
import io.shellify.app.core.isolation.IsolatedDataCleaner
import io.shellify.app.core.pwa.FaviconFetcher
import io.shellify.app.core.pwa.PwaAnalyzer
import io.shellify.app.core.pwa.SiteRouter
import io.shellify.app.core.pwa.TorUnavailableException
import io.shellify.app.core.security.PasswordManager
import io.shellify.app.core.security.verifyPassword
import io.shellify.app.core.shortcut.PwaShortcutManager
import io.shellify.app.core.shortcut.SvgIconRenderer
import io.shellify.app.domain.model.ClientCertificateChoice
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.IconSource
import io.shellify.app.domain.model.LockType
import io.shellify.app.domain.model.NotificationChannelId
import io.shellify.app.domain.model.NotificationPermission
import io.shellify.app.domain.model.TranslateLanguage
import io.shellify.app.domain.model.PageTheme
import io.shellify.app.domain.model.UserAgentMode
import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.model.Category
import io.shellify.app.domain.usecase.DeleteWebAppUseCase
import io.shellify.app.domain.usecase.ExportNetworkLogsUseCase
import io.shellify.app.domain.usecase.GetCategoriesUseCase
import io.shellify.app.domain.usecase.GetNetworkLogUseCase
import io.shellify.app.domain.usecase.GetWebAppByIdUseCase
import io.shellify.app.domain.usecase.UpdateWebAppUseCase
import io.shellify.core.ui.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface AppSettingsCommand {
    data class StartBackgroundService(val appId: Long) : AppSettingsCommand
    data class StopBackgroundService(val appId: Long) : AppSettingsCommand
    data class NavigateToNotificationHistory(val appId: Long) : AppSettingsCommand
    data class NavigateToNetworkLog(val appId: Long) : AppSettingsCommand
    data class ShareNetworkLog(val content: String) : AppSettingsCommand
    // Tor: signals AppSettingsActivity to call torManager.newIdentity() (D-07)
    data object NewTorIdentity : AppSettingsCommand
    data class ShowMessage(@StringRes val textRes: Int) : AppSettingsCommand
}

data class AppSettingsUiState(
    val app: WebApp? = null,
    val isLoading: Boolean = true,
    val deleted: Boolean = false,
    val showDeleteDialog: Boolean = false,
    val isFetchingIcon: Boolean = false,
    val isTorUnavailable: Boolean = false,
    val iconPackAvailable: Boolean = false,
    val showIconPackPicker: Boolean = false,
    val packIcons: List<SimpleIconEntry> = emptyList(),
    val iconPickerQuery: String = "",
    val isSelectingPackIcon: Boolean = false,
    val showDisableLockDialog: Boolean = false,
    val disableLockError: Boolean = false,
    val hasPassword: Boolean = false,
    val globalNotificationsEnabled: Boolean = false,
    val hasNetworkLogs: Boolean = false,
    val defaultUaMode: UserAgentMode = UserAgentMode.DEFAULT,
    val clientCertificates: List<ClientCertificateChoice> = emptyList(),
    /** Not null while the proxy dialog is open. */
    val proxyForm: ProxyForm? = null,
    val showProxyOffDialog: Boolean = false,
)

class AppSettingsViewModel(
    private val appId: Long,
    private val getWebAppById: GetWebAppByIdUseCase,
    private val updateWebApp: UpdateWebAppUseCase,
    private val deleteWebApp: DeleteWebAppUseCase,
    private val dataCleaner: IsolatedDataCleaner,
    private val context: Context,
    private val analyzer: PwaAnalyzer,
    private val faviconFetcher: FaviconFetcher,
    private val simpleIconsManager: SimpleIconsManager,
    private val passwordManager: PasswordManager,
    val geckoEngineManager: GeckoEngineManager,
    private val exportNetworkLog: ExportNetworkLogsUseCase,
    private val getNetworkLog: GetNetworkLogUseCase,
    getCategories: GetCategoriesUseCase,
    private val defaultUaMode: Flow<UserAgentMode> = emptyFlow(),
    private val isGlobalNotificationsEnabled: () -> Boolean = {
        androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()
    },
    private val siteRouter: SiteRouter = SiteRouter(),
    private val clientCertificates: ClientCertificateManager? = null,
) : ViewModel() {

    private val _state = MutableStateFlow(
        AppSettingsUiState(
            iconPackAvailable = simpleIconsManager.state.value is SimpleIconsState.Imported,
        )
    )
    val uiState: StateFlow<AppSettingsUiState> = _state

    private val _commands = MutableSharedFlow<AppSettingsCommand>(extraBufferCapacity = 1)
    val commands: SharedFlow<AppSettingsCommand> = _commands

    val categories: StateFlow<List<Category>> = getCategories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var iconJob: Job? = null

    init {
        viewModelScope.launch {
            val app = getWebAppById(appId)
            _state.update { it.copy(app = app, isLoading = false) }
        }
        viewModelScope.launch {
            passwordManager.passwordHash.collect { hash ->
                val hasPassword = hash != null
                _state.update { s ->
                    s.copy(
                        hasPassword = hasPassword,
                        app = if (!hasPassword) s.app?.copy(lockType = LockType.NONE) else s.app,
                    )
                }
            }
        }
        viewModelScope.launch {
            defaultUaMode.collect { mode -> _state.update { it.copy(defaultUaMode = mode) } }
        }
        viewModelScope.launch {
            clientCertificates?.remembered(appId)?.collect { choices -> _state.update { it.copy(clientCertificates = choices) } }
        }
        _state.update {
            it.copy(globalNotificationsEnabled = isGlobalNotificationsEnabled())
        }
        viewModelScope.launch {
            getNetworkLog(appId).collect { logs ->
                _state.update { it.copy(hasNetworkLogs = logs.isNotEmpty()) }
            }
        }
    }

    fun refreshGlobalNotificationState() {
        _state.update {
            it.copy(globalNotificationsEnabled = isGlobalNotificationsEnabled())
        }
    }

    /** Changes the shown app and, separately, the stored one, whose other settings may be newer by now. */
    fun update(transform: (WebApp) -> WebApp) {
        val app = _state.value.app ?: return
        _state.update { it.copy(app = transform(app)) }
        viewModelScope.launch { updateWebApp(appId, transform) }
    }

    /** What a switch changes to depends on what it shows, not on what is stored by now. */
    private fun flip(transform: WebApp.(shown: WebApp) -> WebApp) {
        val shown = _state.value.app ?: return
        update { it.transform(shown) }
    }

    fun setName(name: String) = update { it.copy(name = name) }
    fun setUrl(url: String) = update { it.copy(url = url) }
    fun setCategoryId(id: Long?) = update { it.copy(categoryId = id) }
    fun setThemeColor(color: String?) {
        update { it.copy(themeColor = color) }
        val app = _state.value.app ?: return
        val src = app.iconSource
        if (src is IconSource.SvgIcon && color != null) {
            val bgColorArgb =
                runCatching { android.graphics.Color.parseColor(color) }.getOrNull() ?: return
            reRenderSvgIcon(src.slug, bgColorArgb)
        }
    }

    fun setIconPath(path: String) = update { it.copy(iconSource = IconSource.Path(path)) }

    fun fetchIcon() {
        val app = _state.value.app ?: return
        val url = app.url.trim().let { if (!it.startsWith("http")) "https://$it" else it }
        if (url.isBlank()) return
        _state.update { it.copy(isFetchingIcon = true, isTorUnavailable = false) }
        iconJob = viewModelScope.launch {
            val path = try {
                siteRouter.route(app) { route ->
                    val iconUrl = runCatching { analyzer.analyze(url, route, app.allowHttp).bestIconUrl(url) }.getOrNull()
                    faviconFetcher.fetch(iconUrl, url, app.isolationId, route, app.allowHttp)
                }
            } catch (_: TorUnavailableException) {
                _state.update { it.copy(isFetchingIcon = false, isTorUnavailable = true) }
                return@launch
            }
            val newSource = path?.let { IconSource.Path(it) } ?: app.iconSource
            _state.update { it.copy(isFetchingIcon = false) }
            update { it.copy(iconSource = newSource) }
        }
    }

    fun toggleFullscreen() = flip { copy(isFullscreen = !it.isFullscreen) }
    fun toggleAdBlock() = flip { copy(adBlockEnabled = !it.adBlockEnabled) }
    fun toggleTranslate() = flip { copy(translateEnabled = !it.translateEnabled) }
    fun toggleControlCenter() = flip { copy(showControlCenter = !it.showControlCenter) }
    fun toggleSwipeToRefresh() = flip { copy(swipeToRefreshEnabled = !it.swipeToRefreshEnabled) }
    fun toggleBackgroundAudio() = flip { copy(backgroundAudioEnabled = !it.backgroundAudioEnabled) }
    fun togglePictureInPicture() = flip { copy(pictureInPictureEnabled = !it.pictureInPictureEnabled) }

    fun setTextSize(percent: Int) = update { it.copy(textSizePercent = percent) }
    fun setPageTheme(theme: PageTheme) = update { it.copy(pageTheme = theme) }

    // ── Privacy ───────────────────────────────────────────────────────────────

    fun toggleAlwaysIncognito() = flip { copy(alwaysIncognito = !it.alwaysIncognito) }
    fun toggleTrackerBlocking() = flip { copy(trackerBlockingEnabled = !it.trackerBlockingEnabled) }
    fun toggleAllowHttp() = flip { copy(allowHttp = !it.allowHttp) }
    fun setTranslateTarget(lang: TranslateLanguage) =
        update { it.copy(translateTarget = lang) }

    /** The site asks for a certificate again at its next connection. */
    fun resetClientCertificate(choice: ClientCertificateChoice) {
        viewModelScope.launch { clientCertificates?.reset(choice) }
    }

    // ── Tor ───────────────────────────────────────────────────────────────────

    /** Enables or disables routing this app's traffic through the Tor daemon, which takes the place of a proxy. */
    fun toggleUseTor() {
        val app = _state.value.app ?: return
        val isProxyReplaced = !app.useTor && app.customProxy != null
        changeRoute { it.copy(useTor = !app.useTor, customProxy = it.customProxy.takeIf { app.useTor }) }
        if (isProxyReplaced) _commands.tryEmit(AppSettingsCommand.ShowMessage(R.string.settings_tor_replaced_proxy))
    }

    private fun changeRoute(transform: (WebApp) -> WebApp) {
        // An icon that is still being fetched took the previous route.
        iconJob?.cancel()
        _state.update { it.copy(isFetchingIcon = false, isTorUnavailable = false) }
        update(transform)
    }

    // ── Proxy ─────────────────────────────────────────────────────────────────

    fun openProxyForm() = _state.update { it.copy(proxyForm = it.app?.customProxy?.let(::ProxyForm) ?: ProxyForm()) }

    fun setProxyForm(form: ProxyForm) = _state.update { it.copy(proxyForm = form) }

    fun dismissProxyForm() = _state.update { it.copy(proxyForm = null) }

    /** Takes the place of Tor. Until the form is right, the dialog stays open and says what is wrong. */
    fun saveProxy() {
        val form = _state.value.proxyForm ?: return
        val app = _state.value.app ?: return
        val proxy = form.toProxy()
        if (proxy == null) {
            setProxyForm(form.copy(showErrors = true))
            return
        }
        dismissProxyForm()
        changeRoute { it.copy(customProxy = proxy, useTor = false) }
        if (app.useTor) _commands.tryEmit(AppSettingsCommand.ShowMessage(R.string.settings_proxy_replaced_tor))
    }

    fun requestProxyOff() = _state.update { it.copy(showProxyOffDialog = true) }

    fun dismissProxyOffDialog() = _state.update { it.copy(showProxyOffDialog = false) }

    fun removeProxy() {
        dismissProxyOffDialog()
        changeRoute { it.copy(customProxy = null) }
    }

    /**
     * Enables or disables preserving the Tor circuit identity across sessions.
     * Only meaningful when [WebApp.useTor] is true.
     */
    fun togglePreserveTorIdentity() = flip { copy(preserveTorIdentity = !it.preserveTorIdentity) }

    /**
     * Emits [AppSettingsCommand.NewTorIdentity] so the NavHost caller can invoke
     * `torManager.newIdentity()`. The NavHost and Activities own the daemon lifecycle
     * (CLAUDE.md §Known gap: Activities may access core:* infrastructure directly).
     * tryEmit is non-suspending; no coroutine wrapper needed.
     */
    fun onNewTorIdentity() {
        _commands.tryEmit(AppSettingsCommand.NewTorIdentity)
    }

    fun setLockType(v: LockType) = update { it.copy(lockType = v) }

    fun requestDisableLock() =
        _state.update { it.copy(showDisableLockDialog = true, disableLockError = false) }

    fun dismissDisableLockDialog() =
        _state.update { it.copy(showDisableLockDialog = false, disableLockError = false) }

    fun confirmDisableLock(password: String) {
        viewModelScope.launch {
            val hash = passwordManager.passwordHash.first()
            if (hash != null && verifyPassword(password, hash)) {
                _state.update { it.copy(showDisableLockDialog = false, disableLockError = false) }
                update { it.copy(lockType = LockType.NONE) }
            } else {
                _state.update { it.copy(disableLockError = true) }
            }
        }
    }

    fun setEngineType(engine: EngineType) = update { it.copy(engineType = engine) }

    /** null follows the global default. */
    fun setUaMode(mode: UserAgentMode?) = update { it.copy(uaMode = mode) }

    fun setWipeOnFailedAttempts(v: Boolean) = update { it.copy(wipeOnFailedAttempts = v) }
    fun markShortcutCreated(app: WebApp) = update { it.copy(hasLauncherShortcut = true) }

    fun clearData() {
        val app = _state.value.app ?: return
        viewModelScope.launch { dataCleaner.clearApp(app) }
    }

    fun showDeleteDialog() = _state.update { it.copy(showDeleteDialog = true) }
    fun dismissDeleteDialog() = _state.update { it.copy(showDeleteDialog = false) }

    fun deleteApp() {
        val app = _state.value.app ?: return
        viewModelScope.launch {
            PwaShortcutManager.removeShortcut(context, app)
            deleteWebApp(app)
            dataCleaner.clearDeletedApp(app)
            androidx.core.app.NotificationManagerCompat.from(context)
                .deleteNotificationChannel(NotificationChannelId.forApp(app.isolationId))
            _state.update { it.copy(deleted = true) }
        }
    }

    // ── Notifications ─────────────────────────────────────────────────────────

    fun toggleNotificationPermission() {
        val app = _state.value.app ?: return
        // Toggle between GRANTED (enabled) and NOT_ASKED (disabled). Setting GRANTED here
        // pre-grants permission so the engine auto-approves the site's next JS request
        // without showing a dialog: the user explicitly chose to allow from settings.
        val newPermission = if (app.notificationPermission == NotificationPermission.GRANTED) {
            NotificationPermission.NOT_ASKED
        } else {
            NotificationPermission.GRANTED
        }
        update { it.copy(notificationPermission = newPermission) }
    }

    fun setDndStartHour(hour: Int) = update { it.copy(dndStartHour = hour) }

    fun setDndEndHour(hour: Int) = update { it.copy(dndEndHour = hour) }

    fun clearDndSchedule() = update { it.copy(dndStartHour = -1, dndEndHour = -1) }

    fun toggleBackgroundNotifications() {
        val current = _state.value.app ?: return
        val newValue = !current.backgroundNotificationsEnabled
        update { it.copy(backgroundNotificationsEnabled = newValue) }
        viewModelScope.launch {
            _commands.tryEmit(
                if (newValue) AppSettingsCommand.StartBackgroundService(current.id)
                else AppSettingsCommand.StopBackgroundService(current.id)
            )
        }
    }

    fun onNotificationHistoryClick() {
        val current = _state.value.app ?: return
        viewModelScope.launch {
            _commands.tryEmit(AppSettingsCommand.NavigateToNotificationHistory(current.id))
        }
    }

    fun onNetworkLogClick() {
        val current = _state.value.app ?: return
        viewModelScope.launch {
            _commands.tryEmit(AppSettingsCommand.NavigateToNetworkLog(current.id))
        }
    }

    fun onExportNetworkLogsClick() {
        val current = _state.value.app ?: return
        viewModelScope.launch {
            val content = exportNetworkLog(current.id)
            _commands.tryEmit(AppSettingsCommand.ShareNetworkLog(content))
        }
    }

    // ── Icon pack picker ──────────────────────────────────────────────────────

    fun openIconPackPicker() {
        viewModelScope.launch {
            val icons = SimpleIconsReader(context).readAll()
            _state.update {
                it.copy(
                    showIconPackPicker = true,
                    packIcons = icons,
                    iconPickerQuery = ""
                )
            }
        }
    }

    fun closeIconPackPicker() = _state.update { it.copy(showIconPackPicker = false) }

    fun setIconPickerQuery(q: String) = _state.update { it.copy(iconPickerQuery = q) }

    fun selectPackIcon(entry: SimpleIconEntry, bgColorArgb: Int) {
        val app = _state.value.app ?: return
        viewModelScope.launch {
            _state.update { it.copy(isSelectingPackIcon = true) }
            val effectiveBg = app.themeColor
                ?.let { runCatching { android.graphics.Color.parseColor(it) }.getOrNull() }
                ?: bgColorArgb
            val iconSource = SvgIconRenderer.render(
                context = context,
                slug = entry.slug,
                bgColorArgb = effectiveBg,
                isolationId = app.isolationId,
                existingIconPath = app.iconPath,
            )
            if (iconSource != null) {
                update { it.copy(iconSource = iconSource) }
            }
            _state.update { it.copy(isSelectingPackIcon = false, showIconPackPicker = false) }
        }
    }

    private fun reRenderSvgIcon(slug: String, bgColorArgb: Int) {
        val app = _state.value.app ?: return
        viewModelScope.launch {
            val iconSource = SvgIconRenderer.render(
                context = context,
                slug = slug,
                bgColorArgb = bgColorArgb,
                isolationId = app.isolationId,
                existingIconPath = app.iconPath,
            ) ?: return@launch
            update { it.copy(iconSource = iconSource) }
        }
    }
}
