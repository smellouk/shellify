package io.shellify.app.mock.screen

import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasParent
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.shellify.app.R
import io.shellify.app.core.engine.GeckoEngineManager
import io.shellify.app.domain.model.PageTheme
import io.shellify.core.ui.R as CoreUiR
import io.shellify.app.core.engine.GeckoInstallState
import io.shellify.app.domain.model.ClientCertificateChoice
import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.model.WebApp
import io.shellify.app.presentation.settings.AppSettingsScreen
import io.shellify.app.presentation.settings.AppSettingsUiState
import io.shellify.app.presentation.settings.AppSettingsViewModel
import io.shellify.app.presentation.settings.ProxyForm
import io.shellify.app.presentation.theme.ShellifyTheme
import io.shellify.app.util.FakeData
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compose UI tests for AppSettingsScreen.
 *
 * AppSettingsViewModel is mocked so we can control the loaded WebApp and
 * visible dialog states without touching real use-cases or DI.
 */
@RunWith(AndroidJUnit4::class)
class AppSettingsScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun buildViewModel(uiState: AppSettingsUiState): AppSettingsViewModel {
        val geckoManager = mockk<GeckoEngineManager>(relaxed = true)
        every { geckoManager.installState } returns MutableStateFlow(GeckoInstallState.NotInstalled)

        val vm = mockk<AppSettingsViewModel>(relaxed = true)
        every { vm.uiState } returns MutableStateFlow(uiState)
        every { vm.geckoEngineManager } returns geckoManager
        every { vm.commands } returns MutableSharedFlow()
        every { vm.categories } returns MutableStateFlow(emptyList())
        return vm
    }

    private fun setAppSettingsScreen(uiState: AppSettingsUiState) {
        composeTestRule.setContent {
            ShellifyTheme {
                AppSettingsScreen(
                    viewModel = buildViewModel(uiState),
                    onBack = {},
                    onDeleted = {},
                )
            }
        }
    }

    // ─── Loading state ─────────────────────────────────────────────────────────

    @Test
    fun loadingState_showsSettingsTitleWhenAppIsNull() {
        setAppSettingsScreen(AppSettingsUiState(app = null, isLoading = true))
        composeTestRule
            .onNodeWithText(context.getString(CoreUiR.string.settings_title))
            .assertIsDisplayed()
    }

    // ─── Allow HTTP ───────────────────────────────────────────────────────────

    @Test
    fun allowHttp_isShownAndCanBeToggled() {
        val viewModel = buildViewModel(AppSettingsUiState(app = FakeData.webApp(), isLoading = false))
        composeTestRule.setContent {
            ShellifyTheme { AppSettingsScreen(viewModel = viewModel, onBack = {}, onDeleted = {}) }
        }
        val label = context.getString(CoreUiR.string.settings_allow_http)
        composeTestRule.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        composeTestRule.onNode(isToggleable() and hasParent(hasText(label))).performClick()
        verify(exactly = 1) { viewModel.toggleAllowHttp() }
    }

    // ─── Proxy ────────────────────────────────────────────────────────────────

    private fun showProxy(app: WebApp, form: ProxyForm? = null): AppSettingsViewModel {
        val viewModel = buildViewModel(AppSettingsUiState(app = app, isLoading = false, proxyForm = form))
        composeTestRule.setContent {
            ShellifyTheme { AppSettingsScreen(viewModel = viewModel, onBack = {}, onDeleted = {}) }
        }
        return viewModel
    }

    private fun proxySwitch(): SemanticsNodeInteraction {
        val label = context.getString(CoreUiR.string.settings_proxy_enable)
        composeTestRule.onNodeWithText(label).performScrollTo()
        return composeTestRule.onNode(isToggleable() and hasAnyAncestor(hasText(label)))
    }

    @Test
    fun proxy_ofAGeckoApp_opensTheForm() {
        val viewModel = showProxy(FakeData.webApp().copy(engineType = EngineType.GECKOVIEW))
        proxySwitch().assertIsOff().performClick()
        verify(exactly = 1) { viewModel.openProxyForm() }
    }

    @Test
    fun proxy_ofASystemWebViewApp_cannotBeTurnedOn() {
        showProxy(FakeData.webApp().copy(engineType = EngineType.SYSTEM_WEBVIEW))
        proxySwitch().assertIsNotEnabled()
    }

    @Test
    fun proxy_thatIsSet_asksBeforeItIsTurnedOff() {
        val proxy = CustomProxy(ProxyType.SOCKS5, "proxy.test", 1080)
        val viewModel = showProxy(FakeData.webApp().copy(engineType = EngineType.GECKOVIEW, customProxy = proxy))
        proxySwitch().assertIsOn().performClick()
        verify(exactly = 1) { viewModel.requestProxyOff() }
    }

    @Test
    fun proxyLogin_isOfferedForHttpOnly() {
        showProxy(FakeData.webApp().copy(engineType = EngineType.GECKOVIEW), ProxyForm(type = ProxyType.SOCKS5))
        composeTestRule.onNodeWithText(context.getString(CoreUiR.string.settings_proxy_host)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(CoreUiR.string.settings_proxy_password)).assertDoesNotExist()
    }

    // ─── Background audio and picture-in-picture ──────────────────────────────

    @Test
    fun backgroundAudio_isShownAndCanBeToggled() {
        val viewModel = buildViewModel(AppSettingsUiState(app = FakeData.webApp(), isLoading = false))
        composeTestRule.setContent {
            ShellifyTheme { AppSettingsScreen(viewModel = viewModel, onBack = {}, onDeleted = {}) }
        }
        val label = context.getString(CoreUiR.string.settings_background_audio)
        composeTestRule.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        composeTestRule.onNode(isToggleable() and hasParent(hasText(label))).performClick()
        verify(exactly = 1) { viewModel.toggleBackgroundAudio() }
    }

    @Test
    fun pictureInPicture_isShownAndCanBeToggled() {
        val viewModel = buildViewModel(AppSettingsUiState(app = FakeData.webApp(), isLoading = false))
        composeTestRule.setContent {
            ShellifyTheme { AppSettingsScreen(viewModel = viewModel, onBack = {}, onDeleted = {}) }
        }
        val label = context.getString(CoreUiR.string.settings_picture_in_picture)
        composeTestRule.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        composeTestRule.onNode(isToggleable() and hasParent(hasText(label))).performClick()
        verify(exactly = 1) { viewModel.togglePictureInPicture() }
    }

    // ─── Page appearance ──────────────────────────────────────────────────────

    @Test
    fun pageTheme_canBeChanged() {
        val viewModel = buildViewModel(AppSettingsUiState(app = FakeData.webApp(), isLoading = false))
        composeTestRule.setContent {
            ShellifyTheme { AppSettingsScreen(viewModel = viewModel, onBack = {}, onDeleted = {}) }
        }
        val label = context.getString(CoreUiR.string.settings_page_theme)
        val change = context.getString(CoreUiR.string.common_change)
        composeTestRule.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        composeTestRule.onNode(hasText(change) and hasAnyAncestor(hasText(label))).performClick()
        composeTestRule.onNodeWithText(context.getString(CoreUiR.string.settings_page_theme_dark)).performClick()
        verify(exactly = 1) { viewModel.setPageTheme(PageTheme.DARK) }
    }

    // ─── Client certificates ──────────────────────────────────────────────────

    @Test
    fun rememberedClientCertificate_isShown_andCanBeReset() {
        val choice = ClientCertificateChoice(appId = 1L, host = "cloud.home", port = 443, alias = "my phone")
        val viewModel = buildViewModel(
            AppSettingsUiState(app = FakeData.webApp(id = 1L), isLoading = false, clientCertificates = listOf(choice)),
        )
        composeTestRule.setContent {
            ShellifyTheme { AppSettingsScreen(viewModel = viewModel, onBack = {}, onDeleted = {}) }
        }

        composeTestRule.onNodeWithText(choice.alias).performScrollTo().assertIsDisplayed()
        composeTestRule
            .onNodeWithContentDescription(context.getString(CoreUiR.string.settings_client_certificate_reset_for, "cloud.home:443"))
            .performScrollTo()
            .performClick()

        verify(exactly = 1) { viewModel.resetClientCertificate(choice) }
    }

    @Test
    fun geckoApp_tellsWhichSitesCannotAskForAClientCertificate() {
        val app = FakeData.webApp(id = 1L).copy(engineType = EngineType.GECKOVIEW)
        setAppSettingsScreen(AppSettingsUiState(app = app, isLoading = false))

        composeTestRule
            .onNodeWithText(context.getString(CoreUiR.string.settings_client_certificates_gecko))
            .performScrollTo()
            .assertIsDisplayed()
    }

    // ─── Populated app state ──────────────────────────────────────────────────

    @Test
    fun populatedState_showsAppNameInTopBar() {
        val app = FakeData.webApp(id = 1L, name = "Notion", url = "https://notion.so")
        setAppSettingsScreen(AppSettingsUiState(app = app, isLoading = false))
        composeTestRule
            .onAllNodesWithText("Notion")[0]
            .assertIsDisplayed()
    }

    @Test
    fun populatedState_showsAppInfoSection() {
        val app = FakeData.webApp(id = 1L, name = "Jira", url = "https://atlassian.net")
        setAppSettingsScreen(AppSettingsUiState(app = app, isLoading = false))
        composeTestRule
            .onNodeWithText(context.getString(CoreUiR.string.settings_app_info))
            .assertIsDisplayed()
    }

    @Test
    fun populatedState_showsUrlLabel() {
        val app = FakeData.webApp(id = 1L, name = "Slack", url = "https://slack.com")
        setAppSettingsScreen(AppSettingsUiState(app = app, isLoading = false))
        composeTestRule
            .onNodeWithText(context.getString(CoreUiR.string.add_url_label))
            .assertIsDisplayed()
    }

    @Test
    fun populatedState_showsControlCenterSection() {
        val app = FakeData.webApp(id = 1L, name = "Figma", url = "https://figma.com")
        setAppSettingsScreen(AppSettingsUiState(app = app, isLoading = false))
        composeTestRule
            .onNodeWithText(context.getString(CoreUiR.string.settings_control_center_title))
            .assertIsDisplayed()
    }

    @Test
    fun populatedState_showsAdBlockToggle() {
        val app = FakeData.webApp(id = 1L, name = "Reddit", url = "https://reddit.com")
        setAppSettingsScreen(AppSettingsUiState(app = app, isLoading = false))
        composeTestRule
            .onNodeWithText(context.getString(CoreUiR.string.settings_adblock))
            .assertIsDisplayed()
    }

    @Test
    fun populatedState_showsFullscreenToggle() {
        val app = FakeData.webApp(id = 1L, name = "YouTube", url = "https://youtube.com")
        setAppSettingsScreen(AppSettingsUiState(app = app, isLoading = false))
        composeTestRule
            .onNodeWithText(context.getString(CoreUiR.string.settings_fullscreen))
            .assertIsDisplayed()
    }

    @Test
    fun populatedState_showsDangerZoneSection() {
        val app = FakeData.webApp(id = 1L, name = "Twitter", url = "https://x.com")
        setAppSettingsScreen(AppSettingsUiState(app = app, isLoading = false))
        composeTestRule
            .onNodeWithText(context.getString(CoreUiR.string.settings_danger_zone))
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun populatedState_showsDeleteAppOption() {
        val app = FakeData.webApp(id = 1L, name = "Mastodon", url = "https://mastodon.social")
        setAppSettingsScreen(AppSettingsUiState(app = app, isLoading = false))
        composeTestRule
            .onNodeWithText(context.getString(CoreUiR.string.settings_delete_app), substring = true)
            .performScrollTo()
            .assertIsDisplayed()
    }

    // ─── Delete confirmation dialog ────────────────────────────────────────────

    @Test
    fun deleteDialog_isShownWhenShowDeleteDialogIsTrue() {
        val app = FakeData.webApp(id = 1L, name = "Asana", url = "https://asana.com")
        setAppSettingsScreen(
            AppSettingsUiState(app = app, isLoading = false, showDeleteDialog = true)
        )
        composeTestRule
            .onNodeWithText(context.getString(CoreUiR.string.settings_delete_confirm, "Asana"))
            .assertIsDisplayed()
    }

    @Test
    fun swipeToRefreshToggle_isDisplayed() {
        val app = FakeData.webApp(id = 1L, name = "Notion", url = "https://notion.so")
        setAppSettingsScreen(AppSettingsUiState(app = app, isLoading = false))
        composeTestRule
            .onNodeWithText(context.getString(CoreUiR.string.settings_swipe_to_refresh))
            .performScrollTo()
            .assertIsDisplayed()
    }

    // ─── Network log row ──────────────────────────────────────────────────────

    @Test
    fun networkLogRow_isDisplayed() {
        val app = FakeData.webApp(id = 1L, name = "Notion", url = "https://notion.so")
        setAppSettingsScreen(AppSettingsUiState(app = app, isLoading = false))
        composeTestRule
            .onNodeWithText(context.getString(CoreUiR.string.settings_network_log))
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun networkLogRow_downloadIconIsDisplayed() {
        val app = FakeData.webApp(id = 1L, name = "Notion", url = "https://notion.so")
        setAppSettingsScreen(AppSettingsUiState(app = app, isLoading = false))
        composeTestRule
            .onNodeWithContentDescription(context.getString(CoreUiR.string.network_log_export_cd))
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun networkLogRow_downloadIconClick_invokesExportOnViewModel() {
        val app = FakeData.webApp(id = 1L, name = "Notion", url = "https://notion.so")
        // hasNetworkLogs = true is required: the download button is disabled otherwise.
        val vm = buildViewModel(AppSettingsUiState(app = app, isLoading = false, hasNetworkLogs = true))
        composeTestRule.setContent {
            ShellifyTheme {
                AppSettingsScreen(viewModel = vm, onBack = {}, onDeleted = {})
            }
        }
        composeTestRule
            .onNodeWithContentDescription(context.getString(CoreUiR.string.network_log_export_cd))
            .performScrollTo()
            .performClick()
        verify { vm.onExportNetworkLogsClick() }
    }
}
