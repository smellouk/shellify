package io.shellify.app.screenshot

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import io.mockk.every
import io.mockk.mockk
import io.shellify.app.core.engine.GeckoEngineManager
import io.shellify.app.core.engine.GeckoInstallState
import io.shellify.app.domain.model.Category
import io.shellify.app.domain.model.EngineType
import io.shellify.app.presentation.add.AddScreen
import io.shellify.app.presentation.add.AddUiState
import io.shellify.app.presentation.add.AddViewModel
import io.shellify.app.presentation.theme.ShellifyTheme
import io.shellify.core.ui.R as CoreUiR
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AddScreenScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun buildVm(state: AddUiState): AddViewModel {
        val gecko = mockk<GeckoEngineManager>(relaxed = true).also {
            every { it.installState } returns MutableStateFlow(GeckoInstallState.NotInstalled)
        }
        return mockk<AddViewModel>(relaxed = true).also {
            every { it.uiState } returns MutableStateFlow(state)
            every { it.categories } returns MutableStateFlow(emptyList<Category>())
            every { it.geckoEngineManager } returns gecko
        }
    }

    @Test
    fun createNew_emptyForm() {
        composeTestRule.setContent {
            ShellifyTheme {
                AddScreen(viewModel = buildVm(AddUiState(name = "", url = "")), onSaved = {}, onBack = {})
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun editExisting_prefilledForm() {
        composeTestRule.setContent {
            ShellifyTheme {
                AddScreen(
                    viewModel = buildVm(AddUiState(name = "GitHub", url = "https://github.com", adBlockEnabled = true)),
                    onSaved = {},
                    onBack = {},
                )
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun analyzing_loadingIndicator() {
        composeTestRule.setContent {
            ShellifyTheme {
                AddScreen(
                    viewModel = buildVm(AddUiState(url = "https://notion.so", isAnalyzing = true)),
                    onSaved = {},
                    onBack = {},
                )
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun urlValidationError() {
        composeTestRule.setContent {
            ShellifyTheme {
                AddScreen(
                    viewModel = buildVm(AddUiState(url = "not-a-url", urlError = "Please enter a valid URL")),
                    onSaved = {},
                    onBack = {},
                )
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    private fun showState(state: AddUiState) = composeTestRule.setContent {
        ShellifyTheme { AddScreen(viewModel = buildVm(state), onSaved = {}, onBack = {}) }
    }

    @Test
    fun urlError_httpScheme() {
        val error = ApplicationProvider.getApplicationContext<Context>().getString(CoreUiR.string.add_url_error_http)
        showState(AddUiState(url = "http://example.com", urlError = error))
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun allowHttp_on() {
        showState(AddUiState(name = "Router", url = "http://192.168.1.1", allowHttp = true))
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun urlError_blankUrl() {
        composeTestRule.setContent {
            ShellifyTheme {
                AddScreen(
                    viewModel = buildVm(AddUiState(url = "", urlError = "Please enter a URL")),
                    onSaved = {},
                    onBack = {},
                )
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun nameError_blank() {
        composeTestRule.setContent {
            ShellifyTheme {
                AddScreen(
                    viewModel = buildVm(AddUiState(url = "https://example.com", nameError = "Please enter a name")),
                    onSaved = {},
                    onBack = {},
                )
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun notifications_globallyDisabled_showsInfoMessage() {
        composeTestRule.setContent {
            ShellifyTheme {
                AddScreen(
                    viewModel = buildVm(
                        AddUiState(
                            name = "GitHub",
                            url = "https://github.com",
                            notificationsEnabled = true,
                            globalNotificationsEnabled = false,
                        )
                    ),
                    onSaved = {},
                    onBack = {},
                )
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    private fun showWithAdBlock(engineType: EngineType) {
        composeTestRule.setContent {
            ShellifyTheme {
                AddScreen(
                    viewModel = buildVm(
                        AddUiState(name = "GitHub", url = "https://github.com", engineType = engineType, adBlockEnabled = true)
                    ),
                    onSaved = {},
                    onBack = {},
                )
            }
        }
    }

    private fun text(id: Int) = composeTestRule.onNodeWithText(ApplicationProvider.getApplicationContext<Context>().getString(id))

    @Test
    fun adBlockCard_systemWebView_hasCustomRules() {
        showWithAdBlock(EngineType.SYSTEM_WEBVIEW)
        text(CoreUiR.string.add_adblock_rule_placeholder).performScrollTo()
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun adBlockCard_geckoView_explainsAdBlock() {
        showWithAdBlock(EngineType.GECKOVIEW)
        text(CoreUiR.string.add_adblock_user_toggle_desc).performScrollTo()
        text(CoreUiR.string.add_adblock_custom_rules_label).assertDoesNotExist()
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }
}
