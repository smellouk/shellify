package io.shellify.app

import android.app.Application
import android.content.Context
import androidx.core.app.NotificationManagerCompat
import io.shellify.app.core.adblock.AdBlocker
import io.shellify.app.core.backup.BackupManager
import io.shellify.app.core.backup.BackupScheduler
import io.shellify.app.core.backup.BackupServiceProvider
import io.shellify.app.core.backup.BackupSettings
import io.shellify.app.core.backup.WebsiteDataRestore
import io.shellify.app.core.clientcert.ClientCertificateChoices
import io.shellify.app.core.clientcert.ClientCertificateManager
import io.shellify.app.core.clientcert.KeyChainCertificateKeys
import io.shellify.app.core.crypto.CryptoManager
import io.shellify.app.core.download.PublicDownloadStore
import io.shellify.app.core.engine.GeckoEngineManager
import io.shellify.app.core.engine.GeckoNativeLoader
import io.shellify.app.core.engine.TorManager
import io.shellify.app.core.engine.WebViewCertificateGuard
import io.shellify.app.core.engine.installedChromeVersion
import io.shellify.app.core.iconpack.SimpleIconsManager
import io.shellify.app.core.isolation.IsolatedDataCleaner
import io.shellify.app.core.isolation.IsolationManager
import io.shellify.app.core.navigation.WebViewIntentFactory
import io.shellify.app.core.pwa.FaviconFetcher
import io.shellify.app.core.pwa.PwaAnalyzer
import io.shellify.app.core.pwa.SiteRouter
import io.shellify.app.core.recovery.CrashGuard
import io.shellify.app.core.recovery.RecoveryCenterImpl
import io.shellify.app.core.recovery.RecoveryServiceProvider
import io.shellify.app.core.recovery.RecoveryTools
import io.shellify.app.core.security.PasswordManager
import io.shellify.app.core.shortcut.PwaShortcutManager
import io.shellify.app.core.theme.ThemeManager
import io.shellify.app.data.local.AppDatabase
import io.shellify.app.data.local.recovery.DatabaseDoctorImpl
import io.shellify.app.data.repository.CategoryRepositoryImpl
import io.shellify.app.data.repository.ClientCertificateRepositoryImpl
import io.shellify.app.data.repository.NetworkRequestLogRepositoryImpl
import io.shellify.app.data.repository.NotificationRepositoryImpl
import io.shellify.app.data.repository.WebAppRepositoryImpl
import io.shellify.app.domain.model.isPrivate
import io.shellify.app.domain.usecase.ClearClientCertificatesUseCase
import io.shellify.app.domain.usecase.ClearNetworkLogsUseCase
import io.shellify.app.domain.usecase.CountNotificationsTodayUseCase
import io.shellify.app.domain.usecase.DeleteAllAppsUseCase
import io.shellify.app.domain.usecase.DeleteAllCategoriesUseCase
import io.shellify.app.domain.usecase.DeleteCategoryUseCase
import io.shellify.app.domain.usecase.DeleteClientCertificateUseCase
import io.shellify.app.domain.usecase.DeleteOldNetworkLogsUseCase
import io.shellify.app.domain.usecase.DeleteOldNotificationsUseCase
import io.shellify.app.domain.usecase.DeleteWebAppUseCase
import io.shellify.app.domain.usecase.ExportNetworkLogsUseCase
import io.shellify.app.domain.usecase.FindAppsForUrlUseCase
import io.shellify.app.domain.usecase.FindClientCertificateUseCase
import io.shellify.app.domain.usecase.GetCategoriesUseCase
import io.shellify.app.domain.usecase.GetCategoryByIdUseCase
import io.shellify.app.domain.usecase.GetClientCertificatesUseCase
import io.shellify.app.domain.usecase.GetNetworkLogUseCase
import io.shellify.app.domain.usecase.GetNotificationsUseCase
import io.shellify.app.domain.usecase.GetWebAppByIdUseCase
import io.shellify.app.domain.usecase.GetWebAppByNameUseCase
import io.shellify.app.domain.usecase.GetWebAppsUseCase
import io.shellify.app.domain.usecase.IsDndActiveUseCase
import io.shellify.app.domain.usecase.LogNetworkRequestUseCase
import io.shellify.app.domain.usecase.ObserveSessionPartitionUseCase
import io.shellify.app.domain.usecase.ObserveWebAppUseCase
import io.shellify.app.domain.usecase.ResolveIsolationIdUseCase
import io.shellify.app.domain.usecase.SaveCategoryUseCase
import io.shellify.app.domain.usecase.SaveClientCertificateUseCase
import io.shellify.app.domain.usecase.SaveNotificationUseCase
import io.shellify.app.domain.usecase.SaveWebAppUseCase
import io.shellify.app.domain.usecase.UpdateWebAppUseCase
import io.shellify.app.presentation.linkdispatcher.LinkDispatcherServiceProvider
import io.shellify.app.presentation.recovery.RecoveryActivity
import io.shellify.app.presentation.shortcut.CreateShortcutServiceProvider
import io.shellify.app.presentation.shortcut.ShortcutActivity
import io.shellify.app.presentation.webview.AudioInterruptions
import io.shellify.app.presentation.webview.BackgroundAudioController
import io.shellify.app.presentation.webview.BackgroundAudioService
import io.shellify.app.presentation.webview.DownloadController
import io.shellify.app.presentation.webview.ProcessRestart
import io.shellify.app.presentation.webview.PwaNotificationDispatcher
import io.shellify.app.presentation.webview.TorExit
import io.shellify.app.presentation.webview.WebViewIntentFactoryImpl
import io.shellify.app.presentation.webview.WebViewServiceProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class ShellifyApplication :
    Application(),
    WebViewServiceProvider,
    LinkDispatcherServiceProvider,
    CreateShortcutServiceProvider,
    BackupServiceProvider,
    RecoveryServiceProvider {
    val pendingDeepLink = MutableSharedFlow<Pair<String, String>>(replay = 1)

    private val applicationScope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    // Crypto first: everything else depends on it
    val cryptoManager by lazy { CryptoManager(this) }

    private val database by lazy { AppDatabase.getInstance(this, cryptoManager) }

    val webAppRepository by lazy { WebAppRepositoryImpl(database.webAppDao()) }
    val categoryRepository by lazy { CategoryRepositoryImpl(database.categoryDao()) }

    override val getWebApps by lazy { GetWebAppsUseCase(webAppRepository) }
    override val saveWebApp by lazy { SaveWebAppUseCase(webAppRepository) }
    override val updateWebApp by lazy { UpdateWebAppUseCase(webAppRepository) }
    val deleteWebApp by lazy { DeleteWebAppUseCase(webAppRepository) }
    override val deleteAllApps by lazy { DeleteAllAppsUseCase(webAppRepository) }
    override val getWebAppById by lazy { GetWebAppByIdUseCase(webAppRepository) }
    override val observeWebApp by lazy { ObserveWebAppUseCase(webAppRepository) }
    val getWebAppByName by lazy { GetWebAppByNameUseCase(webAppRepository) }
    override val findAppsForUrl by lazy { FindAppsForUrlUseCase(webAppRepository) }
    override val webViewIntentFactory: WebViewIntentFactory by lazy { WebViewIntentFactoryImpl() }
    val getCategories by lazy { GetCategoriesUseCase(categoryRepository) }
    override val getCategoryById by lazy { GetCategoryByIdUseCase(categoryRepository) }
    override val resolveIsolationId by lazy { ResolveIsolationIdUseCase() }
    override val observeSessionPartition by lazy {
        ObserveSessionPartitionUseCase(webAppRepository, categoryRepository, resolveIsolationId)
    }
    val saveCategory by lazy { SaveCategoryUseCase(categoryRepository) }
    val deleteCategory by lazy { DeleteCategoryUseCase(categoryRepository) }
    val deleteAllCategories by lazy { DeleteAllCategoriesUseCase(categoryRepository) }

    override val themeManager by lazy { ThemeManager(this) }
    override val passwordManager by lazy { PasswordManager(this) }
    override val backupSettings by lazy { BackupSettings(this, cryptoManager) }
    override val backupManager by lazy {
        BackupManager(
            this,
            { database },
            isolationManager.cookieJarManager,
            { dataCleaner },
            themeManager,
            passwordManager,
            backupSettings,
            simpleIconsManager,
            AdBlockerBackup { geckoEngineManager.adBlockAddons },
            saveOpenWebsites = { isolationManager.awaitSaved() },
        )
    }

    override val geckoEngineManager by lazy { GeckoEngineManager(this) }
    val pwaAnalyzer by lazy { PwaAnalyzer.create() }
    val faviconFetcher by lazy { FaviconFetcher(this, themeManager, chromeVersion = ::installedChromeVersion) }
    override val adBlocker by lazy {
        AdBlocker().also { blocker ->
            runCatching {
                applicationContext.assets.open("easyprivacy_domains.txt")
                    .bufferedReader()
                    .lineSequence()
                    .let { blocker.cache.loadTrackerRules(it) }
            }.onFailure { e ->
                android.util.Log.w("ShellifyApplication", "Failed to load tracker rules from easyprivacy_domains.txt", e)
            }
        }
    }
    val simpleIconsManager by lazy { SimpleIconsManager(this) }
    override val isolationManager by lazy { IsolationManager(this, cryptoManager, geckoEngineManager) }
    override val dataCleaner by lazy {
        IsolatedDataCleaner(
            isolationManager,
            getWebApps,
            getCategories,
            resolveIsolationId,
            onClearing = { MainScope().launch { backgroundAudio.stopPartition(it) } },
            clearClientCertificates = clientCertificates::clear,
        )
    }

    private val clientCertificateChoices by lazy {
        val repository = ClientCertificateRepositoryImpl(database.clientCertificateDao())
        ClientCertificateChoices(
            get = GetClientCertificatesUseCase(repository),
            find = FindClientCertificateUseCase(repository),
            save = SaveClientCertificateUseCase(repository),
            delete = DeleteClientCertificateUseCase(repository),
            clear = ClearClientCertificatesUseCase(repository),
        )
    }
    override val clientCertificates by lazy {
        ClientCertificateManager(
            keys = KeyChainCertificateKeys(this),
            choices = clientCertificateChoices,
            engines = {
                WebViewCertificateGuard.shared.forget()
                geckoEngineManager.forgetClientCertificates()
            },
            scope = MainScope(),
        )
    }

    // Tor daemon manager, on-demand lifecycle per D-03. Exposed via WebViewServiceProvider.
    override val torManager by lazy { TorManager(this, routing = geckoEngineManager.routing) }

    val siteRouter by lazy { SiteRouter(TorManagerAccess(torManager)) }

    override lateinit var processRestart: ProcessRestart
        private set
    private lateinit var torExitHost: TorExitHost
    override val torExit by lazy { TorExit(torManager, torExitHost, applicationScope) }

    internal fun repinShortcuts() {
        applicationScope.launch { PwaShortcutManager.repinAll(this@ShellifyApplication, getWebApps().first()) }
    }

    internal suspend fun awaitDatabaseWrites() = database.awaitWrites()

    override val downloads by lazy { DownloadController(this, PublicDownloadStore(this)) }

    override val backgroundAudio by lazy {
        BackgroundAudioController(
            scope = MainScope(),
            startService = { BackgroundAudioService.start(this) },
            createInterruptions = { onInterrupted, onOver -> AudioInterruptions(this, onInterrupted, onOver) },
        )
    }

    val notificationRepository by lazy { NotificationRepositoryImpl(database.notificationDao()) }
    override val saveNotification by lazy { SaveNotificationUseCase(notificationRepository) }
    override val getNotifications by lazy { GetNotificationsUseCase(notificationRepository) }
    override val deleteOldNotifications by lazy { DeleteOldNotificationsUseCase(notificationRepository) }
    override val countNotificationsToday by lazy { CountNotificationsTodayUseCase(notificationRepository) }

    val networkRequestLogRepository by lazy { NetworkRequestLogRepositoryImpl(database.networkRequestLogDao()) }
    override val logNetworkRequest by lazy { LogNetworkRequestUseCase(networkRequestLogRepository) }
    override val getNetworkLog by lazy { GetNetworkLogUseCase(networkRequestLogRepository) }
    override val deleteOldNetworkLogs by lazy { DeleteOldNetworkLogsUseCase(networkRequestLogRepository) }
    val exportNetworkLogs by lazy { ExportNetworkLogsUseCase(networkRequestLogRepository) }
    override val clearNetworkLogs by lazy { ClearNetworkLogsUseCase(networkRequestLogRepository) }
    val globalNotificationsEnabled: StateFlow<Boolean> by lazy {
        themeManager.globalNotificationsEnabled.stateIn(applicationScope, SharingStarted.Eagerly, false)
    }
    override val notificationDispatcher by lazy {
        PwaNotificationDispatcher(
            context = this,
            isGlobalNotificationsEnabled = { NotificationManagerCompat.from(this).areNotificationsEnabled() },
            isDndActive = IsDndActiveUseCase(),
            saveNotification = saveNotification,
            countToday = countNotificationsToday,
            getCategoryById = getCategoryById,
            isPrivateNow = { app -> (getWebAppById(app.id) ?: app).isPrivate },
        )
    }

    // Tracks which WebViewActivity appIds are currently in the foreground.
    // BackgroundNotificationService consults this before creating its own GeckoSession
    // to avoid duplicate sessions for the same app (T-06-30).
    override val activeWebViewApps = MutableStateFlow<Set<Long>>(emptySet())

    override fun registerActiveApp(appId: Long) { activeWebViewApps.update { it + appId } }

    override fun unregisterActiveApp(appId: Long) { activeWebViewApps.update { it - appId } }

    // Null in all processes but the main one.
    private var crashGuard: CrashGuard? = null

    /** True when the app crashes at every start. It then leaves its data to the recovery screen. */
    override val isRecoveryNeeded: Boolean get() = crashGuard?.isRecoveryNeeded == true

    // A backup of damaged data could take the place of a good one.
    override val canBackUp: Boolean get() = !isRecoveryNeeded

    override val recoveryCenter by lazy {
        RecoveryCenterImpl(
            this,
            RecoveryTools(
                doctor = DatabaseDoctorImpl(this, cryptoManager),
                crypto = cryptoManager,
                backupManager = backupManager,
                backupSettings = backupSettings,
                themeManager = themeManager,
                passwordManager = passwordManager,
                cookieJarManager = isolationManager.cookieJarManager,
                geckoEngineManager = geckoEngineManager,
            ),
        )
    }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // As early as this, to notice a crash in a content provider or in onCreate too.
        if (StartupWork.of(packageName, currentProcessName()).isMainProcess) {
            crashGuard = CrashGuard(this, RecoveryActivity::class.java).also { it.install() }
            // Before anything can load an engine. A repair that is not finished may still take the data back.
            if (!isRecoveryNeeded) WebsiteDataRestore(this).apply()
        }
    }

    override fun onCreate() {
        super.onCreate()
        torExitHost = TorExitHost(this)
        processRestart = ProcessRestarter(this, applicationScope)
        PwaShortcutManager.init(ShortcutActivity::class.java)
        if (isRecoveryNeeded) return
        val work = StartupWork.of(packageName, currentProcessName())
        // Preload all GeckoView .so files for every process that uses them (main + tab/gpu children).
        // Classloader injection alone is insufficient: libxul.so's transitive dep on
        // liblgpllibs.so is resolved by the native linker namespace, not the Java classloader.
        // Pre-loading each .so via System.load() puts them in the global linker table so
        // dlopen("liblgpllibs.so") from within libxul.so succeeds in all processes.
        if (work.shouldLoadGecko) crashGuard?.loadGecko(::injectAndLoadGeckoView) ?: injectAndLoadGeckoView()
        if (work.isMainProcess) {
            pruneDatabase()
            geckoEngineManager.adBlockAddons.checkProfile()
            followSafeBrowsingSetting()
            followBackupSettings()
        }
        crashGuard?.onAppCreated()
    }

    private fun followBackupSettings() {
        applicationScope.launch {
            BackupScheduler.follow(this@ShellifyApplication, onDamaged = { crashGuard?.onSettingsDamaged() }) { backupSettings }
        }
    }

    // Not only from the settings screen: a web app opened from its shortcut never shows that screen.
    private fun followSafeBrowsingSetting() {
        applicationScope.launch(Dispatchers.Main) {
            themeManager.geckoSafeBrowsing.distinctUntilChanged().collect { geckoEngineManager.applySafeBrowsing(it) }
        }
    }

    private fun pruneDatabase() {
        // Prune notifications older than 30 days on every startup.
        // runCatching swallows any DB-init race since AppDatabase is by lazy.
        CoroutineScope(Dispatchers.IO).launch { runCatching { deleteOldNotifications() } }
        CoroutineScope(Dispatchers.IO).launch { runCatching { deleteOldNetworkLogs() } }
    }

    override fun injectAndLoadGeckoView() {
        GeckoNativeLoader.injectAndLoad(this)
    }
}
