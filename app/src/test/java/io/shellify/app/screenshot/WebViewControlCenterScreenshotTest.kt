package io.shellify.app.screenshot

import android.graphics.Color as AndroidColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import io.shellify.app.core.engine.TorState
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.model.WebApp
import io.shellify.app.presentation.theme.ShellifyTheme
import io.shellify.app.presentation.webview.WebViewControlCenter
import io.shellify.app.presentation.webview.WebViewControlCenterSheet
import io.shellify.core.ui.R
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WebViewControlCenterScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val pwaAppWithTheme = WebApp(
        name = "Spotify",
        url = "https://open.spotify.com",
        themeColor = "#1DB954",
        adBlockEnabled = true,
    )

    private val pwaAppNoTheme = WebApp(
        name = "GitHub",
        url = "https://github.com",
    )

    private val torApp = WebApp(
        name = "ProtonMail",
        url = "https://mail.proton.me",
        useTor = true,
    )

    @Test
    fun fab_withPwaTheme() {
        composeTestRule.setContent {
            ShellifyTheme(accentColor = AndroidColor.parseColor("#1DB954")) {
                WebViewControlCenter(
                    pwaApp = pwaAppWithTheme,
                    hasGlobalPassword = true,
                    onAdBlockChanged = {},
                    onTranslateChanged = {},
                    onFullscreenChanged = {},
                    onLockChanged = {},
                    onClearData = {},
                    onNetworkLogClick = {},
                    isReadingModeActive = false,
                    onReadingModeToggled = {},
                )
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun fab_withoutPwaTheme() {
        composeTestRule.setContent {
            ShellifyTheme {
                WebViewControlCenter(
                    pwaApp = pwaAppNoTheme,
                    hasGlobalPassword = true,
                    onAdBlockChanged = {},
                    onTranslateChanged = {},
                    onFullscreenChanged = {},
                    onLockChanged = {},
                    onClearData = {},
                    onNetworkLogClick = {},
                    isReadingModeActive = false,
                    onReadingModeToggled = {},
                )
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    @Config(qualifiers = TALL_SCREEN)
    fun sheet_geckoView_explainsAdBlock() {
        composeTestRule.setContent {
            ShellifyTheme {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                    WebViewControlCenterSheet(
                        pwaApp = pwaAppNoTheme.copy(engineType = EngineType.GECKOVIEW),
                        hasGlobalPassword = true,
                        onAdBlockChanged = {},
                        onTranslateChanged = {},
                        onFullscreenChanged = {},
                        onLockChanged = {},
                        onClearData = {},
                        onNetworkLogClick = {},
                    )
                }
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    @Config(qualifiers = TALL_SCREEN)
    fun sheet_withPwaTheme() {
        composeTestRule.setContent {
            ShellifyTheme(accentColor = AndroidColor.parseColor("#1DB954")) {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                    WebViewControlCenterSheet(
                        pwaApp = pwaAppWithTheme,
                        hasGlobalPassword = true,
                        onAdBlockChanged = {},
                        onTranslateChanged = {},
                        onFullscreenChanged = {},
                        onLockChanged = {},
                        onClearData = {},
                        onNetworkLogClick = {},
                        isReadingModeActive = false,
                        onReadingModeToggled = {},
                    )
                }
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    @Config(qualifiers = TALL_SCREEN)
    fun sheet_withoutPwaTheme() {
        composeTestRule.setContent {
            ShellifyTheme {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                    WebViewControlCenterSheet(
                        pwaApp = pwaAppNoTheme,
                        hasGlobalPassword = true,
                        onAdBlockChanged = {},
                        onTranslateChanged = {},
                        onFullscreenChanged = {},
                        onLockChanged = {},
                        onClearData = {},
                        onNetworkLogClick = {},
                        isReadingModeActive = false,
                        onReadingModeToggled = {},
                    )
                }
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    @Config(qualifiers = TALL_SCREEN)
    fun sheet_torConnecting() {
        composeTestRule.setContent {
            ShellifyTheme {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                    WebViewControlCenterSheet(
                        pwaApp = torApp,
                        hasGlobalPassword = false,
                        torState = TorState.Connecting,
                        onAdBlockChanged = {},
                        onTranslateChanged = {},
                        onFullscreenChanged = {},
                        onLockChanged = {},
                        onClearData = {},
                        onNetworkLogClick = {},
                        onNewTorIdentity = {},
                        isReadingModeActive = false,
                        onReadingModeToggled = {},
                    )
                }
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    @Config(qualifiers = TALL_SCREEN)
    fun sheet_torReady() {
        composeTestRule.setContent {
            ShellifyTheme {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                    WebViewControlCenterSheet(
                        pwaApp = torApp,
                        hasGlobalPassword = false,
                        torState = TorState.Ready,
                        onAdBlockChanged = {},
                        onTranslateChanged = {},
                        onFullscreenChanged = {},
                        onLockChanged = {},
                        onClearData = {},
                        onNetworkLogClick = {},
                        onNewTorIdentity = {},
                        isReadingModeActive = false,
                        onReadingModeToggled = {},
                    )
                }
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    @Config(qualifiers = TALL_SCREEN)
    fun sheet_torError() {
        composeTestRule.setContent {
            ShellifyTheme {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                    WebViewControlCenterSheet(
                        pwaApp = torApp,
                        hasGlobalPassword = false,
                        torState = TorState.Error("SELinux denied"),
                        onAdBlockChanged = {},
                        onTranslateChanged = {},
                        onFullscreenChanged = {},
                        onLockChanged = {},
                        onClearData = {},
                        onNetworkLogClick = {},
                        onNewTorIdentity = {},
                        isReadingModeActive = false,
                        onReadingModeToggled = {},
                    )
                }
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    @Config(qualifiers = TALL_SCREEN)
    fun sheet_readingModeInactive() {
        composeTestRule.setContent {
            ShellifyTheme {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                    WebViewControlCenterSheet(
                        pwaApp = pwaAppNoTheme,
                        hasGlobalPassword = true,
                        onAdBlockChanged = {},
                        onTranslateChanged = {},
                        onFullscreenChanged = {},
                        onLockChanged = {},
                        onClearData = {},
                        onNetworkLogClick = {},
                        isReadingModeActive = false,
                        onReadingModeToggled = {},
                    )
                }
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    @Config(qualifiers = TALL_SCREEN)
    fun sheet_readingModeActive() {
        composeTestRule.setContent {
            ShellifyTheme {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                    WebViewControlCenterSheet(
                        pwaApp = pwaAppNoTheme,
                        hasGlobalPassword = true,
                        onAdBlockChanged = {},
                        onTranslateChanged = {},
                        onFullscreenChanged = {},
                        onLockChanged = {},
                        onClearData = {},
                        onNetworkLogClick = {},
                        isReadingModeActive = true,
                        onReadingModeToggled = {},
                    )
                }
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    @Config(qualifiers = TALL_SCREEN)
    fun sheet_customProxy() {
        composeTestRule.setContent {
            ShellifyTheme {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                    WebViewControlCenterSheet(
                        pwaApp = pwaAppNoTheme.copy(customProxy = CustomProxy(ProxyType.SOCKS5, "proxy.example.com", 1080)),
                        hasGlobalPassword = true,
                        onAdBlockChanged = {},
                        onTranslateChanged = {},
                        onFullscreenChanged = {},
                        onLockChanged = {},
                        onClearData = {},
                        onNetworkLogClick = {},
                    )
                }
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    @Config(qualifiers = TALL_SCREEN)
    fun openInBrowser_incognitoWarning() = captureIncognitoWarning()

    @Test
    @Config(qualifiers = "+ar-ldrtl-$TALL")
    fun openInBrowser_incognitoWarning_arabic() = captureIncognitoWarning()

    private fun captureIncognitoWarning() {
        composeTestRule.setContent {
            ShellifyTheme {
                WebViewControlCenterSheet(
                    pwaApp = pwaAppNoTheme.copy(alwaysIncognito = true),
                    hasGlobalPassword = true,
                    onAdBlockChanged = {},
                    onTranslateChanged = {},
                    onFullscreenChanged = {},
                    onLockChanged = {},
                    onClearData = {},
                    onNetworkLogClick = {},
                )
            }
        }
        val label = RuntimeEnvironment.getApplication().getString(R.string.webview_open_in_browser)
        composeTestRule.onNodeWithText(label).performClick()
        composeTestRule.onNode(isDialog()).captureRoboImage(roborazziOptions = screenshotOptions)
    }

    private companion object {
        // Tall enough for every row of the sheet, which scrolls on a small screen.
        const val TALL = "h1000dp"
        const val TALL_SCREEN = "+$TALL"
    }
}
