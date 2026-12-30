package io.shellify.app.presentation.webview

import io.shellify.app.core.adblock.AdBlocker
import io.shellify.app.core.clientcert.ClientCertificateManager
import io.shellify.app.core.engine.GeckoEngineManager
import io.shellify.app.core.engine.TorManager
import io.shellify.app.core.isolation.IsolatedDataCleaner
import io.shellify.app.core.isolation.IsolationManager
import io.shellify.app.core.security.PasswordManager
import io.shellify.app.core.theme.ThemeManager
import io.shellify.app.domain.usecase.ClearNetworkLogsUseCase
import io.shellify.app.domain.usecase.CountNotificationsTodayUseCase
import io.shellify.app.domain.usecase.DeleteAllAppsUseCase
import io.shellify.app.domain.usecase.DeleteOldNetworkLogsUseCase
import io.shellify.app.domain.usecase.DeleteOldNotificationsUseCase
import io.shellify.app.domain.usecase.GetCategoryByIdUseCase
import io.shellify.app.domain.usecase.GetNetworkLogUseCase
import io.shellify.app.domain.usecase.GetNotificationsUseCase
import io.shellify.app.domain.usecase.GetWebAppByIdUseCase
import io.shellify.app.domain.usecase.LogNetworkRequestUseCase
import io.shellify.app.domain.usecase.ObserveSessionPartitionUseCase
import io.shellify.app.domain.usecase.ObserveWebAppUseCase
import io.shellify.app.domain.usecase.ResolveIsolationIdUseCase
import io.shellify.app.domain.usecase.SaveNotificationUseCase
import io.shellify.app.domain.usecase.SaveWebAppUseCase
import io.shellify.app.domain.usecase.UpdateWebAppUseCase
import kotlinx.coroutines.flow.StateFlow

interface WebViewServiceProvider {
    val isolationManager: IsolationManager
    val dataCleaner: IsolatedDataCleaner
    val passwordManager: PasswordManager
    val geckoEngineManager: GeckoEngineManager
    val themeManager: ThemeManager
    val adBlocker: AdBlocker
    val getWebAppById: GetWebAppByIdUseCase
    val observeWebApp: ObserveWebAppUseCase
    val saveWebApp: SaveWebAppUseCase
    val updateWebApp: UpdateWebAppUseCase
    val deleteAllApps: DeleteAllAppsUseCase
    val notificationDispatcher: PwaNotificationDispatcher?
    val getCategoryById: GetCategoryByIdUseCase
    val resolveIsolationId: ResolveIsolationIdUseCase
    val observeSessionPartition: ObserveSessionPartitionUseCase
    val saveNotification: SaveNotificationUseCase
    val getNotifications: GetNotificationsUseCase
    val deleteOldNotifications: DeleteOldNotificationsUseCase
    val countNotificationsToday: CountNotificationsTodayUseCase
    val logNetworkRequest: LogNetworkRequestUseCase
    val clearNetworkLogs: ClearNetworkLogsUseCase
    val getNetworkLog: GetNetworkLogUseCase
    val deleteOldNetworkLogs: DeleteOldNetworkLogsUseCase
    val torManager: TorManager
    val torExit: TorExit
    val processRestart: ProcessRestart
    val downloads: DownloadController
    val backgroundAudio: BackgroundAudioController
    val clientCertificates: ClientCertificateManager

    // Active-app tracking: called by WebViewActivity to coordinate with BackgroundNotificationService.
    val activeWebViewApps: StateFlow<Set<Long>>
    fun registerActiveApp(appId: Long)
    fun unregisterActiveApp(appId: Long)

    // Loads GeckoView native libraries. Must be called before accessing geckoEngineManager.getRuntime().
    fun injectAndLoadGeckoView()

    /** True when the app crashes at every start and must not touch its data or load an engine. */
    val isRecoveryNeeded: Boolean
}
