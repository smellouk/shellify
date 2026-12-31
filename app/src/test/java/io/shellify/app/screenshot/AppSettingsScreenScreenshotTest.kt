package io.shellify.app.screenshot

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasParent
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import io.mockk.every
import io.mockk.mockk
import io.shellify.app.core.engine.GeckoEngineManager
import io.shellify.app.core.engine.GeckoInstallState
import io.shellify.app.domain.model.Category
import io.shellify.app.domain.model.ClientCertificateChoice
import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.PageTheme
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.model.UserAgentMode
import io.shellify.app.domain.model.WebApp
import io.shellify.app.presentation.settings.AppSettingsScreen
import io.shellify.app.presentation.settings.AppSettingsUiState
import io.shellify.app.presentation.settings.AppSettingsViewModel
import io.shellify.app.presentation.settings.ProxyForm
import io.shellify.app.presentation.theme.ShellifyTheme
import io.shellify.app.presentation.settings.AppSettingsCommand
import io.shellify.core.ui.R as CoreUiR
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppSettingsScreenScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun buildVm(state: AppSettingsUiState): AppSettingsViewModel {
        val gecko = mockk<GeckoEngineManager>(relaxed = true).also {
            every { it.installState } returns MutableStateFlow(GeckoInstallState.NotInstalled)
        }
        return mockk<AppSettingsViewModel>(relaxed = true).also {
            every { it.uiState } returns MutableStateFlow(state)
            every { it.categories } returns MutableStateFlow(emptyList<Category>())
            every { it.geckoEngineManager } returns gecko
            every { it.commands } returns MutableSharedFlow<AppSettingsCommand>()
        }
    }

    private fun app(name: String, url: String) = WebApp(
        id = 1L, name = name, url = url,
        isolationId = UUID.randomUUID().toString(),
        isFullscreen = false, adBlockEnabled = true, translateEnabled = false,
    )

    @Test
    fun loadingState() {
        composeTestRule.setContent {
            ShellifyTheme {
                AppSettingsScreen(
                    viewModel = buildVm(AppSettingsUiState(app = null, isLoading = true)),
                    onBack = {}, onDeleted = {},
                )
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun populatedApp() {
        composeTestRule.setContent {
            ShellifyTheme {
                AppSettingsScreen(
                    viewModel = buildVm(AppSettingsUiState(app = app("Notion", "https://notion.so"), isLoading = false)),
                    onBack = {}, onDeleted = {},
                )
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun deleteConfirmationDialog() {
        composeTestRule.setContent {
            ShellifyTheme {
                AppSettingsScreen(
                    viewModel = buildVm(
                        AppSettingsUiState(app = app("Asana", "https://asana.com"), isLoading = false, showDeleteDialog = true)
                    ),
                    onBack = {}, onDeleted = {},
                )
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun controlCenterToggle_enabled() {
        composeTestRule.setContent {
            ShellifyTheme {
                AppSettingsScreen(
                    viewModel = buildVm(
                        AppSettingsUiState(
                            app = app("Linear", "https://linear.app").copy(showControlCenter = true),
                            isLoading = false,
                        )
                    ),
                    onBack = {}, onDeleted = {},
                )
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun controlCenterToggle_disabled() {
        composeTestRule.setContent {
            ShellifyTheme {
                AppSettingsScreen(
                    viewModel = buildVm(
                        AppSettingsUiState(
                            app = app("Linear", "https://linear.app").copy(showControlCenter = false),
                            isLoading = false,
                        )
                    ),
                    onBack = {}, onDeleted = {},
                )
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun swipeToRefreshToggle_enabled() {
        composeTestRule.setContent {
            ShellifyTheme {
                AppSettingsScreen(
                    viewModel = buildVm(
                        AppSettingsUiState(
                            app = app("Notion", "https://notion.so").copy(swipeToRefreshEnabled = true),
                            isLoading = false,
                        )
                    ),
                    onBack = {}, onDeleted = {},
                )
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun swipeToRefreshToggle_disabled() {
        composeTestRule.setContent {
            ShellifyTheme {
                AppSettingsScreen(
                    viewModel = buildVm(
                        AppSettingsUiState(
                            app = app("Notion", "https://notion.so").copy(swipeToRefreshEnabled = false),
                            isLoading = false,
                        )
                    ),
                    onBack = {}, onDeleted = {},
                )
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun backgroundAudioToggle_enabled() {
        composeTestRule.setContent {
            ShellifyTheme {
                AppSettingsScreen(
                    viewModel = buildVm(
                        AppSettingsUiState(
                            app = app("Radio", "https://radio.example").copy(backgroundAudioEnabled = true),
                            isLoading = false,
                        )
                    ),
                    onBack = {}, onDeleted = {},
                )
            }
        }
        val label = ApplicationProvider.getApplicationContext<Context>().getString(CoreUiR.string.settings_background_audio)
        composeTestRule.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        composeTestRule.onNode(isToggleable() and hasParent(hasText(label))).assertIsOn()
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun pictureInPictureToggle_enabled() {
        composeTestRule.setContent {
            ShellifyTheme {
                AppSettingsScreen(
                    viewModel = buildVm(
                        AppSettingsUiState(
                            app = app("Videos", "https://videos.example").copy(pictureInPictureEnabled = true),
                            isLoading = false,
                        )
                    ),
                    onBack = {}, onDeleted = {},
                )
            }
        }
        val label = ApplicationProvider.getApplicationContext<Context>().getString(CoreUiR.string.settings_picture_in_picture)
        composeTestRule.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        composeTestRule.onNode(isToggleable() and hasParent(hasText(label))).assertIsOn()
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun pageAppearance_changed() {
        composeTestRule.setContent {
            ShellifyTheme {
                AppSettingsScreen(
                    viewModel = buildVm(
                        AppSettingsUiState(
                            app = app("News", "https://news.example").copy(textSizePercent = 125, pageTheme = PageTheme.DARK),
                            isLoading = false,
                        )
                    ),
                    onBack = {}, onDeleted = {},
                )
            }
        }
        val label = ApplicationProvider.getApplicationContext<Context>().getString(CoreUiR.string.settings_page_theme)
        composeTestRule.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun torSection_useTorEnabled_geckoView() {
        composeTestRule.setContent {
            ShellifyTheme {
                AppSettingsScreen(
                    viewModel = buildVm(
                        AppSettingsUiState(
                            app = app("ProtonMail", "https://mail.proton.me").copy(
                                useTor = true,
                                engineType = EngineType.GECKOVIEW,
                            ),
                            isLoading = false,
                        )
                    ),
                    onBack = {}, onDeleted = {},
                )
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun iconFetch_torUnavailable() {
        composeTestRule.setContent {
            ShellifyTheme {
                AppSettingsScreen(
                    viewModel = buildVm(
                        AppSettingsUiState(
                            app = app("ProtonMail", "https://mail.proton.me").copy(useTor = true, engineType = EngineType.GECKOVIEW),
                            isLoading = false,
                            isTorUnavailable = true,
                        )
                    ),
                    onBack = {}, onDeleted = {},
                )
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun torSection_useTorDisabled_systemWebView() {
        composeTestRule.setContent {
            ShellifyTheme {
                AppSettingsScreen(
                    viewModel = buildVm(
                        AppSettingsUiState(
                            app = app("Reddit", "https://reddit.com").copy(
                                useTor = false,
                                engineType = EngineType.SYSTEM_WEBVIEW,
                            ),
                            isLoading = false,
                        )
                    ),
                    onBack = {}, onDeleted = {},
                )
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun torSection_preserveIdentity_enabled() {
        composeTestRule.setContent {
            ShellifyTheme {
                AppSettingsScreen(
                    viewModel = buildVm(
                        AppSettingsUiState(
                            app = app("ProtonMail", "https://mail.proton.me").copy(
                                useTor = true,
                                preserveTorIdentity = true,
                                engineType = EngineType.GECKOVIEW,
                            ),
                            isLoading = false,
                        )
                    ),
                    onBack = {}, onDeleted = {},
                )
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun privacySection_alwaysIncognito_enabled() {
        composeTestRule.setContent {
            ShellifyTheme {
                AppSettingsScreen(
                    viewModel = buildVm(
                        AppSettingsUiState(
                            app = app("Twitter", "https://twitter.com").copy(alwaysIncognito = true),
                            isLoading = false,
                        )
                    ),
                    onBack = {}, onDeleted = {},
                )
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun clientCertificates_remembered() = clientCertificates(
        app("Nextcloud", "https://cloud.home.example"),
        ClientCertificateChoice(1L, "cloud.home.example", 443, "Phone of Sam"),
        ClientCertificateChoice(1L, "login.home.example", ClientCertificateChoice.UNKNOWN_PORT, "Phone of Sam"),
    )

    @Test
    fun clientCertificates_incognito() =
        clientCertificates(app("Nextcloud", "https://cloud.home.example").copy(alwaysIncognito = true))

    @Test
    @Config(qualifiers = "+ar-night")
    fun clientCertificates_arabicDark() = clientCertificates(
        app("Nextcloud", "https://cloud.home.example").copy(engineType = EngineType.GECKOVIEW),
        ClientCertificateChoice(1L, "cloud.home.example", ClientCertificateChoice.UNKNOWN_PORT, "Phone of Sam"),
    )

    private fun clientCertificates(app: WebApp, vararg choices: ClientCertificateChoice) {
        composeTestRule.setContent {
            ShellifyTheme {
                AppSettingsScreen(
                    viewModel = buildVm(AppSettingsUiState(app = app, isLoading = false, clientCertificates = choices.toList())),
                    onBack = {}, onDeleted = {},
                )
            }
        }
        val context = ApplicationProvider.getApplicationContext<Context>()
        // The section below, so that the whole card is on the screen.
        composeTestRule.onNodeWithText(context.getString(CoreUiR.string.settings_browser_network)).performScrollTo()
        composeTestRule.onNodeWithText(context.getString(CoreUiR.string.settings_client_certificates)).assertIsDisplayed()
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun userAgentRow_followsGlobalDefault() {
        composeTestRule.setContent {
            ShellifyTheme {
                AppSettingsScreen(
                    viewModel = buildVm(
                        AppSettingsUiState(
                            app = app("Notion", "https://notion.so"),
                            isLoading = false,
                            defaultUaMode = UserAgentMode.CHROME_DESKTOP,
                        )
                    ),
                    onBack = {}, onDeleted = {},
                )
            }
        }
        val context = ApplicationProvider.getApplicationContext<Context>()
        composeTestRule.onNodeWithText(context.getString(CoreUiR.string.settings_network_log)).performScrollTo()
        composeTestRule.onNodeWithText(context.getString(CoreUiR.string.settings_user_agent)).assertIsDisplayed()
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun userAgentSheet_followsGlobalDefault() {
        val app = app("Notion", "https://notion.so")
        composeTestRule.setContent {
            ShellifyTheme {
                AppSettingsScreen(
                    viewModel = buildVm(AppSettingsUiState(app = app, isLoading = false)),
                    onBack = {}, onDeleted = {},
                )
            }
        }
        val context = ApplicationProvider.getApplicationContext<Context>()
        composeTestRule.onNodeWithText(context.getString(CoreUiR.string.settings_network_log)).performScrollTo()
        val change = hasText(context.getString(CoreUiR.string.common_change))
        composeTestRule.onNode(change and hasAnyAncestor(hasText(context.getString(CoreUiR.string.settings_user_agent)))).performClick()
        composeTestRule.onNodeWithText(context.getString(CoreUiR.string.settings_user_agent_hint)).assertIsDisplayed()
        composeTestRule.onNode(isDialog()).captureRoboImage(roborazziOptions = screenshotOptions)
    }

    private fun showGeckoApp() = composeTestRule.setContent {
        ShellifyTheme {
            AppSettingsScreen(
                viewModel = buildVm(
                    AppSettingsUiState(app = app("Notion", "https://notion.so").copy(engineType = EngineType.GECKOVIEW), isLoading = false)
                ),
                onBack = {}, onDeleted = {},
            )
        }
    }

    @Test
    fun adBlockRow_geckoView_explainsAdBlock() {
        showGeckoApp()
        val context = ApplicationProvider.getApplicationContext<Context>()
        composeTestRule.onNodeWithText(context.getString(CoreUiR.string.adblock_gecko_desc)).performScrollTo().assertIsDisplayed()
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun privacySection_geckoView_hasNoTrackerSwitch() {
        showGeckoApp()
        val context = ApplicationProvider.getApplicationContext<Context>()
        composeTestRule.onNodeWithText(context.getString(CoreUiR.string.settings_applock)).performScrollTo()
        composeTestRule.onNodeWithText(context.getString(CoreUiR.string.settings_tracker_blocking)).assertDoesNotExist()
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun privacySection_allowHttp_enabled() {
        composeTestRule.setContent {
            ShellifyTheme {
                AppSettingsScreen(
                    viewModel = buildVm(
                        AppSettingsUiState(app = app("Router", "http://192.168.1.1").copy(allowHttp = true), isLoading = false)
                    ),
                    onBack = {}, onDeleted = {},
                )
            }
        }
        val context = ApplicationProvider.getApplicationContext<Context>()
        val label = context.getString(CoreUiR.string.settings_allow_http)
        composeTestRule.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        composeTestRule.onNode(isToggleable() and hasParent(hasText(label))).assertIsOn()
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    // ── Proxy ─────────────────────────────────────────────────────────────────

    private val httpProxy = CustomProxy(ProxyType.HTTP, "proxy.example.com", 3128, "work", "secret")

    private fun showProxy(engine: EngineType = EngineType.GECKOVIEW, proxy: CustomProxy? = null, form: ProxyForm? = null) =
        composeTestRule.setContent {
            ShellifyTheme {
                AppSettingsScreen(
                    viewModel = buildVm(
                        AppSettingsUiState(
                            app = app("Intranet", "https://intranet.example.com").copy(engineType = engine, customProxy = proxy),
                            isLoading = false,
                            proxyForm = form,
                        )
                    ),
                    onBack = {}, onDeleted = {},
                )
            }
        }

    private fun captureProxyRow() {
        val label = ApplicationProvider.getApplicationContext<Context>().getString(CoreUiR.string.settings_proxy_enable)
        composeTestRule.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    private fun captureProxyDialog() =
        composeTestRule.onNode(isDialog()).captureRoboImage(roborazziOptions = screenshotOptions)

    @Test
    fun proxyRow_set() {
        showProxy(proxy = httpProxy)
        captureProxyRow()
    }

    @Test
    fun proxyRow_systemWebView() {
        showProxy(engine = EngineType.SYSTEM_WEBVIEW)
        captureProxyRow()
    }

    @Test
    fun proxyDialog_socks5() {
        showProxy(form = ProxyForm(ProxyType.SOCKS5, "192.168.1.20", "1080"))
        captureProxyDialog()
    }

    @Test
    @Config(qualifiers = "+h891dp")
    fun proxyDialog_httpWithLogin() {
        showProxy(form = ProxyForm(httpProxy))
        captureProxyDialog()
    }

    @Test
    @Config(qualifiers = "+h891dp")
    fun proxyDialog_errors() {
        showProxy(form = ProxyForm(ProxyType.HTTP, "http://proxy", "0", password = "secret", showErrors = true))
        captureProxyDialog()
    }

    @Test
    @Config(qualifiers = "+ar-night")
    fun proxyDialog_arabicDark() {
        showProxy(form = ProxyForm(httpProxy))
        captureProxyDialog()
    }
}
