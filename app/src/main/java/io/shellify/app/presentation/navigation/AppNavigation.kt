package io.shellify.app.presentation.navigation

import android.app.Activity
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Shortcut
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.navArgument
import io.shellify.app.AppRestart
import io.shellify.app.ShellifyApplication
import io.shellify.app.core.engine.GeckoInstallState
import io.shellify.app.core.locale.LocaleHelper
import io.shellify.app.core.theme.ThemeManager
import io.shellify.app.presentation.add.AddScreen
import io.shellify.app.presentation.add.AddViewModel
import io.shellify.app.presentation.category.CategoryScreen
import io.shellify.app.presentation.category.CategoryViewModel
import io.shellify.app.presentation.home.HomeScreen
import io.shellify.app.presentation.home.HomeViewModel
import io.shellify.app.presentation.onboarding.ConsentScreen
import io.shellify.app.presentation.onboarding.OnboardingScreen
import io.shellify.app.presentation.onboarding.OnboardingViewModel
import io.shellify.app.presentation.onboarding.UpdateConsentScreen
import io.shellify.app.presentation.onboarding.WhatsNewScreen
import io.shellify.app.presentation.settings.AppSettingsScreen
import io.shellify.app.presentation.settings.AppSettingsViewModel
import io.shellify.app.presentation.settings.GlobalSettingsScreen
import io.shellify.app.presentation.settings.GlobalSettingsViewModel
import io.shellify.app.presentation.settings.LicensesScreen
import io.shellify.app.presentation.settings.networklog.NetworkLogHistoryScreen
import io.shellify.app.presentation.settings.networklog.NetworkLogHistoryViewModel
import io.shellify.app.presentation.settings.notifications.NotificationHistoryScreen
import io.shellify.app.presentation.settings.notifications.NotificationHistoryViewModel
import io.shellify.app.presentation.shortcuts.ShortcutsScreen
import io.shellify.app.presentation.shortcuts.ShortcutsViewModel
import io.shellify.app.presentation.theme.Dimens
import io.shellify.app.presentation.webview.BackgroundNotificationService
import io.shellify.core.ui.R
import kotlinx.coroutines.launch

private const val NAV_ANIM_DURATION = 200

private val topLevelRoutes = setOf(
    Screen.Home.route,
    Screen.Categories.route,
    Screen.Shortcuts.route,
    Screen.GlobalSettings.route,
)

@Suppress("CognitiveComplexMethod")
@Composable
fun AppNavigation(
    navController: NavHostController,
    app: ShellifyApplication,
) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val geckoInstallState by app.geckoEngineManager.installState.collectAsState()
    val geckoInstalled = geckoInstallState is GeckoInstallState.Installed ||
        geckoInstallState is GeckoInstallState.Downloading ||
        geckoInstallState is GeckoInstallState.Installing
    val context = LocalContext.current
    val currentLanguage = remember { LocaleHelper.getLanguageCode(context) }
    val coroutineScope = rememberCoroutineScope()

    val consentVersion by app.themeManager.consentVersion.collectAsState(initial = null)
    val onboardingDone by app.themeManager.onboardingDone.collectAsState(initial = null)
    val whatsNewVersion by app.themeManager.whatsNewVersion.collectAsState(initial = null)
    if (consentVersion == null || onboardingDone == null || whatsNewVersion == null) return

    val startDestination = resolveStartDestination(consentVersion!!, onboardingDone == true, whatsNewVersion!!)

    var pendingDeepLinkUrl by remember { mutableStateOf<String?>(null) }
    var pendingDeepLinkName by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        app.pendingDeepLink.collect { (url, name) ->
            pendingDeepLinkUrl = url
            pendingDeepLinkName = name
        }
    }

    if (pendingDeepLinkUrl != null) {
        DeepLinkConfirmDialog(
            url = pendingDeepLinkUrl!!,
            onConfirm = {
                navController.navigate(
                    Screen.Add.createRoute(url = pendingDeepLinkUrl!!, name = pendingDeepLinkName ?: "")
                )
                pendingDeepLinkUrl = null
                pendingDeepLinkName = null
            },
            onDismiss = {
                pendingDeepLinkUrl = null
                pendingDeepLinkName = null
            },
        )
    }

    Scaffold(
        bottomBar = {
            if (currentRoute in topLevelRoutes) {
                BottomNavBar(currentRoute = currentRoute, navController = navController)
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier
                .padding(padding)
                .consumeWindowInsets(padding),
            enterTransition = { fadeIn(animationSpec = tween(NAV_ANIM_DURATION)) },
            exitTransition = { fadeOut(animationSpec = tween(NAV_ANIM_DURATION)) },
            popEnterTransition = { fadeIn(animationSpec = tween(NAV_ANIM_DURATION)) },
            popExitTransition = { fadeOut(animationSpec = tween(NAV_ANIM_DURATION)) },
        ) {
            composable(Screen.Home.route) {
                HomeScreen(
                    viewModel = remember {
                        HomeViewModel(
                            app.getWebApps,
                            app.deleteAllApps,
                            app.deleteWebApp,
                            app.getCategories,
                            app.saveWebApp,
                            app.updateWebApp,
                            app.dataCleaner,
                            app,
                            app.pwaAnalyzer,
                            app.faviconFetcher
                        )
                    },
                    geckoInstalled = geckoInstalled,
                    currentLanguage = currentLanguage,
                    onLanguageChange = { code ->
                        coroutineScope.launch { app.themeManager.setLanguageCode(code) }
                        LocaleHelper.setLanguageCode(context, code)
                        (context as? Activity)?.recreate()
                    },
                    onAddApp = { navController.navigate(Screen.Add.createRoute()) },
                    onEditApp = { id -> navController.navigate(Screen.Add.createRoute(id)) },
                    onOpenApp = { },
                    onOpenSettings = { id -> navController.navigate(Screen.Settings.createRoute(id)) },
                )
            }

            composable(
                route = Screen.Add.route,
                arguments = listOf(
                    navArgument("appId") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("url") { type = NavType.StringType; defaultValue = "" },
                    navArgument("name") { type = NavType.StringType; defaultValue = "" },
                ),
                enterTransition = { slideInHorizontally(initialOffsetX = { it }) + fadeIn() },
                exitTransition = { ExitTransition.None },
                popEnterTransition = { EnterTransition.None },
                popExitTransition = { slideOutHorizontally(targetOffsetX = { it }) + fadeOut() },
            ) { back ->
                val appId = back.arguments?.getLong("appId") ?: 0L
                val prefilledUrl = back.arguments?.getString("url") ?: ""
                val prefilledName = back.arguments?.getString("name") ?: ""
                AddScreen(
                    viewModel = remember(appId) {
                        AddViewModel(
                            appId, app.getWebAppById, app.getWebAppByName, app.saveWebApp, app.updateWebApp,
                            app.getCategories, app.pwaAnalyzer, app.faviconFetcher,
                            app.geckoEngineManager, app.themeManager,
                            app.simpleIconsManager, app, app.passwordManager,
                            prefilledUrl = prefilledUrl, prefilledName = prefilledName,
                            siteRouter = app.siteRouter,
                        )
                    },
                    onSaved = { navController.popBackStack() },
                    onBack = { navController.popBackStack() },
                )
            }

            composable(
                route = Screen.Settings.route,
                arguments = listOf(navArgument("appId") { type = NavType.LongType }),
                enterTransition = { slideInHorizontally(initialOffsetX = { it }) + fadeIn() },
                exitTransition = { ExitTransition.None },
                popEnterTransition = { EnterTransition.None },
                popExitTransition = { slideOutHorizontally(targetOffsetX = { it }) + fadeOut() },
            ) { back ->
                val appId = back.arguments!!.getLong("appId")
                AppSettingsScreen(
                    viewModel = remember(appId) {
                        AppSettingsViewModel(
                            appId,
                            app.getWebAppById,
                            app.updateWebApp,
                            app.deleteWebApp,
                            app.dataCleaner,
                            app,
                            app.pwaAnalyzer,
                            app.faviconFetcher,
                            app.simpleIconsManager,
                            app.passwordManager,
                            app.geckoEngineManager,
                            app.exportNetworkLogs,
                            app.getNetworkLog,
                            app.getCategories,
                            app.themeManager.defaultUaMode,
                            siteRouter = app.siteRouter,
                            clientCertificates = app.clientCertificates,
                        )
                    },
                    onBack = { navController.popBackStack() },
                    onDeleted = {
                        navController.popBackStack(Screen.Home.route, inclusive = false)
                    },
                    onNavigateToHistory = { id ->
                        navController.navigate(Screen.NotificationHistory.createRoute(id))
                    },
                    onNavigateToNetworkLog = { id ->
                        navController.navigate(Screen.NetworkLog.createRoute(id))
                    },
                    onStartBackgroundService = { id ->
                        val intent = android.content.Intent(
                            context, BackgroundNotificationService::class.java,
                        ).apply { putExtra(BackgroundNotificationService.EXTRA_APP_ID, id) }
                        context.startForegroundService(intent)
                    },
                    onStopBackgroundService = { id ->
                        val intent = android.content.Intent(
                            context, BackgroundNotificationService::class.java,
                        ).apply { action = BackgroundNotificationService.ACTION_STOP }
                        context.startService(intent)
                    },
                    // TorManager lives in ShellifyApplication (core:engine owner). Activities and
                    // NavHost may access core:* infrastructure directly per CLAUDE.md §Known gap.
                    onNewTorIdentity = { app.torManager.newIdentity() },
                )
            }

            composable(Screen.Categories.route) {
                CategoryScreen(
                    viewModel = remember {
                        CategoryViewModel(
                            app.getCategories,
                            app.saveCategory,
                            app.deleteCategory,
                            app.deleteAllCategories,
                            app.dataCleaner,
                        )
                    },
                )
            }

            composable(Screen.Shortcuts.route) {
                ShortcutsScreen(
                    viewModel = remember {
                        ShortcutsViewModel(
                            context = app,
                            getWebApps = app.getWebApps,
                            updateWebApp = app.updateWebApp,
                            analyzer = app.pwaAnalyzer,
                            faviconFetcher = app.faviconFetcher,
                            simpleIconsManager = app.simpleIconsManager,
                            siteRouter = app.siteRouter,
                        )
                    },
                )
            }

            composable(Screen.GlobalSettings.route) {
                GlobalSettingsScreen(
                    viewModel = remember {
                        GlobalSettingsViewModel(
                            app.themeManager, app.dataCleaner,
                            app.getWebApps, app.updateWebApp,
                            app.passwordManager, app.backupSettings, app.backupManager, app,
                            app.geckoEngineManager, app.simpleIconsManager,
                            onGeckoInstalled = { app.injectAndLoadGeckoView() },
                            restartApp = AppRestart(app)::restart,
                        )
                    },
                    onLicenses = { navController.navigate(Screen.Licenses.route) },
                )
            }

            composable(
                route = Screen.Licenses.route,
                enterTransition = { slideInHorizontally(initialOffsetX = { it }) + fadeIn() },
                exitTransition = { ExitTransition.None },
                popEnterTransition = { EnterTransition.None },
                popExitTransition = { slideOutHorizontally(targetOffsetX = { it }) + fadeOut() },
            ) {
                LicensesScreen(onBack = { navController.popBackStack() })
            }

            composable(
                route = Screen.NotificationHistory.route,
                arguments = listOf(navArgument("appId") { type = NavType.LongType }),
                enterTransition = { slideInHorizontally(initialOffsetX = { it }) + fadeIn() },
                exitTransition = { ExitTransition.None },
                popEnterTransition = { EnterTransition.None },
                popExitTransition = { slideOutHorizontally(targetOffsetX = { it }) + fadeOut() },
            ) { back ->
                val appId = back.arguments!!.getLong("appId")
                NotificationHistoryScreen(
                    viewModel = remember(appId) {
                        NotificationHistoryViewModel(appId, app.getNotifications)
                    },
                    onBack = { navController.popBackStack() },
                )
            }

            composable(
                route = Screen.NetworkLog.route,
                arguments = listOf(navArgument("appId") { type = NavType.LongType }),
                enterTransition = { slideInHorizontally(initialOffsetX = { it }) + fadeIn() },
                exitTransition = { ExitTransition.None },
                popEnterTransition = { EnterTransition.None },
                popExitTransition = { slideOutHorizontally(targetOffsetX = { it }) + fadeOut() },
            ) { back ->
                val appId = back.arguments!!.getLong("appId")
                NetworkLogHistoryScreen(
                    viewModel = remember(appId) {
                        NetworkLogHistoryViewModel(appId, app.getNetworkLog, app.clearNetworkLogs)
                    },
                    onBack = { navController.popBackStack() },
                )
            }

            composable(Screen.Consent.route) {
                ConsentScreen(
                    onAccepted = {
                        coroutineScope.launch { app.themeManager.setConsentGiven() }
                        navController.navigate(Screen.Onboarding.route) {
                            popUpTo(Screen.Consent.route) { inclusive = true }
                        }
                    },
                )
            }

            composable(Screen.UpdateConsent.route) {
                UpdateConsentScreen(
                    onAccepted = {
                        coroutineScope.launch {
                            app.themeManager.setConsentVersion(ThemeManager.CURRENT_CONSENT_VERSION)
                        }
                        // An app update often brings new features too, so What's New may still be due.
                        val next = resolveStartDestination(
                            ThemeManager.CURRENT_CONSENT_VERSION,
                            onboardingDone == true,
                            whatsNewVersion!!,
                        )
                        navController.navigate(next) {
                            popUpTo(Screen.UpdateConsent.route) { inclusive = true }
                        }
                    },
                )
            }

            composable(Screen.WhatsNew.route) {
                // Kept, because "Got it" stores the new version while the screen is still fading out.
                val seenVersion = rememberSaveable { whatsNewVersion!! }
                WhatsNewScreen(
                    seenVersion = seenVersion,
                    onDismissed = {
                        coroutineScope.launch {
                            app.themeManager.setWhatsNewVersion(ThemeManager.CURRENT_WHATS_NEW_VERSION)
                        }
                        navController.navigate(Screen.Home.route) {
                            popUpTo(Screen.WhatsNew.route) { inclusive = true }
                        }
                    },
                )
            }

            composable(Screen.Onboarding.route) {
                OnboardingScreen(
                    viewModel = remember {
                        OnboardingViewModel(
                            themeManager = app.themeManager,
                            passwordManager = app.passwordManager,
                            backupSettings = app.backupSettings,
                            saveWebApp = app.saveWebApp,
                            pwaAnalyzer = app.pwaAnalyzer,
                            faviconFetcher = app.faviconFetcher,
                            onFinished = {
                                navController.navigate(Screen.Home.route) {
                                    popUpTo(Screen.Onboarding.route) { inclusive = true }
                                }
                            },
                        )
                    },
                    onFinished = {},
                    onLanguageChange = { code ->
                        coroutineScope.launch { app.themeManager.setLanguageCode(code) }
                        LocaleHelper.setLanguageCode(context, code)
                        (context as? Activity)?.recreate()
                    },
                )
            }
        }
    }
}

@Composable
internal fun DeepLinkConfirmDialog(url: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val host = remember(url) {
        runCatching { android.net.Uri.parse(url).host }.getOrNull()?.takeIf { it.isNotBlank() } ?: url
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { androidx.compose.material3.Text(stringResource(R.string.deeplink_confirm_title)) },
        text = {
            androidx.compose.material3.Text(
                "${stringResource(R.string.deeplink_confirm_body)}\n\n$host"
            )
        },
        confirmButton = {
            androidx.compose.material3.Button(onClick = onConfirm) {
                androidx.compose.material3.Text(stringResource(R.string.deeplink_confirm_add))
            }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) {
                androidx.compose.material3.Text(stringResource(R.string.common_cancel))
            }
        },
    )
}

internal fun resolveStartDestination(
    consentVersion: Int,
    onboardingDone: Boolean,
    whatsNewVersion: Int,
): String = when {
    consentVersion == 0 -> Screen.Consent.route
    consentVersion < ThemeManager.CURRENT_CONSENT_VERSION -> Screen.UpdateConsent.route
    !onboardingDone -> Screen.Onboarding.route
    whatsNewVersion < ThemeManager.CURRENT_WHATS_NEW_VERSION -> Screen.WhatsNew.route
    else -> Screen.Home.route
}

private data class NavItem(val route: String, val icon: ImageVector, val label: String)

@Composable
private fun BottomNavBar(currentRoute: String?, navController: NavHostController) {
    val items = listOf(
        NavItem(Screen.Home.route, Icons.Default.PhoneAndroid, stringResource(R.string.nav_apps)),
        NavItem(Screen.Categories.route, Icons.Default.Layers, stringResource(R.string.nav_categories)),
        NavItem(Screen.Shortcuts.route, Icons.AutoMirrored.Filled.Shortcut, stringResource(R.string.nav_shortcuts)),
        NavItem(Screen.GlobalSettings.route, Icons.Default.Settings, stringResource(R.string.nav_settings)),
    )
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Dimens.spaceXs, vertical = Dimens.spaceSm),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                items.forEach { item ->
                    BottomNavItem(
                        item = item,
                        active = currentRoute == item.route,
                        onClick = { navController.navigateToTab(item.route) },
                    )
                }
            }
        }
    }
}

@Composable
private fun RowScope.BottomNavItem(item: NavItem, active: Boolean, onClick: () -> Unit) {
    val activeColor = MaterialTheme.colorScheme.primary
    val inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = Modifier
            .weight(1f)
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onClick,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dimens.spaceXxs),
    ) {
        Box(
            modifier = Modifier
                .size(width = Dimens.sizeIllustrationTile, height = Dimens.size4xl)
                .background(
                    if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                    RoundedCornerShape(Dimens.cornerXl),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                item.icon, null,
                modifier = Modifier.size(Dimens.sizeLg),
                tint = if (active) activeColor else inactiveColor,
            )
        }
        Text(
            item.label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            color = if (active) activeColor else inactiveColor,
        )
    }
}

private fun NavHostController.navigateToTab(route: String) {
    navigate(route) {
        popUpTo(Screen.Home.route) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
