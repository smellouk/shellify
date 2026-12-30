package io.shellify.app.e2e

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.shellify.app.ShellifyApplication
import io.shellify.app.core.engine.GeckoViewEngine
import io.shellify.app.core.engine.installedChromeVersion
import io.shellify.app.domain.model.Category
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.UserAgentMode
import io.shellify.app.domain.model.WebApp
import io.shellify.app.presentation.webview.BackgroundNotificationService
import io.shellify.app.presentation.webview.WebViewActivity
import io.shellify.app.presentation.webview.WebViewServiceProvider
import io.shellify.app.util.LocalTestServer
import io.shellify.core.ui.R as CoreUiR
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/**
 * The user agent chosen in Settings must reach the server and the page. A local server records the
 * User-Agent header; the page then posts navigator.userAgent to /js so both sides are checked.
 *
 * The GeckoView cases skip when its runtime is not installed (CI), as in [WebViewPopupE2ETest].
 */
@RunWith(AndroidJUnit4::class)
class WebViewUserAgentE2ETest {

    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val provider get() = context.applicationContext as WebViewServiceProvider
    private val app get() = context.applicationContext as ShellifyApplication

    private val server = LocalTestServer { request ->
        LocalTestServer.Response(if (request.path == "/") PAGE.toByteArray() else ByteArray(0))
    }
    private lateinit var initialMode: UserAgentMode

    @Before
    fun setUp() {
        initialMode = runBlocking { provider.themeManager.defaultUaMode.first() }
    }

    @After
    fun tearDown() {
        WebViewActivity.engineFactory = null
        setGlobal(initialMode)
        server.close()
    }

    @Test
    fun systemWebView_usesGlobalDefault() = globalDefaultReachesTheSite()

    @Test
    fun geckoView_usesGlobalDefault() {
        useGecko()
        globalDefaultReachesTheSite()
    }

    /** Not the raw one: its "; wv" marker stops the Google sign-in. */
    @Test
    fun systemWebView_systemDefault_isChromeInTheInstalledVersion() {
        setGlobal(UserAgentMode.DEFAULT)
        ActivityScenario.launch<WebViewActivity>(preview()).use { assertUserAgent(UserAgentMode.CHROME_MOBILE) }
    }

    @Test
    fun geckoView_systemDefault_isItsOwn() {
        useGecko()
        setGlobal(UserAgentMode.DEFAULT)
        ActivityScenario.launch<WebViewActivity>(preview()).use {
            val sent = server.awaitRequest("GET", "/", TIMEOUT_S)?.headers?.get("user-agent").orEmpty()
            assertTrue(sent, "Firefox/" in sent)
            assertEquals("navigator.userAgent", sent, server.awaitRequest("POST", "/js", TIMEOUT_S)?.bodyText)
        }
    }

    @Test
    fun systemWebView_changeWhileOpen_reloadsOnReturn() = changeWhileOpenReloads()

    @Test
    fun geckoView_changeWhileOpen_reloadsOnReturn() {
        useGecko()
        changeWhileOpenReloads()
    }

    @Test
    fun appOverride_winsOverGlobalDefault() {
        setGlobal(UserAgentMode.SAFARI_MOBILE)
        val name = context.getString(CoreUiR.string.test_app_name)
        val id = runBlocking {
            provider.saveWebApp(
                WebApp(name = name, url = "${server.baseUrl}/", isolationId = "ua-test", uaMode = UserAgentMode.CHROME_MOBILE),
            )
        }
        try {
            val intent = Intent(context, WebViewActivity::class.java).putExtra(WebViewActivity.EXTRA_APP_ID, id)
            ActivityScenario.launch<WebViewActivity>(intent).use { assertUserAgent(UserAgentMode.CHROME_MOBILE) }
        } finally {
            runBlocking { app.deleteWebApp(provider.getWebAppById(id)!!) }
        }
    }

    @Test
    fun systemWebView_sharingAndUserAgentChanged_restartsOnce() = sharingAndUserAgentChangedRestartsOnce(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_sharingAndUserAgentChanged_restartsOnce() = sharingAndUserAgentChangedRestartsOnce(EngineType.GECKOVIEW)

    /** The background session is reopened for the new partition while the service keeps running. */
    @Test
    fun geckoView_backgroundSessionReopened_usesCurrentUserAgent() = withSharedApp(EngineType.GECKOVIEW) { category, saved ->
        val service = Intent(context, BackgroundNotificationService::class.java)
            .putExtra(BackgroundNotificationService.EXTRA_APP_ID, saved.id)
        ContextCompat.startForegroundService(context, service)
        try {
            assertUserAgent(UserAgentMode.CHROME_MOBILE)
            runBlocking {
                app.saveWebApp(saved.copy(uaMode = UserAgentMode.CHROME_DESKTOP))
                app.saveCategory(category.copy(sharedSpace = false))
            }
            assertUserAgent(UserAgentMode.CHROME_DESKTOP)
        } finally {
            context.stopService(service)
        }
    }

    /** Leaving a shared space recreates the activity; the page must load once, in the new session only. */
    private fun sharingAndUserAgentChangedRestartsOnce(engine: EngineType) = withSharedApp(engine) { category, saved ->
        val intent = Intent(context, WebViewActivity::class.java).putExtra(WebViewActivity.EXTRA_APP_ID, saved.id)
        ActivityScenario.launch<WebViewActivity>(intent).use { scenario ->
            assertUserAgent(UserAgentMode.CHROME_MOBILE)
            scenario.moveToState(Lifecycle.State.CREATED)
            setGlobal(UserAgentMode.SAFARI_MOBILE)
            runBlocking { app.saveCategory(category.copy(sharedSpace = false)) }
            scenario.moveToState(Lifecycle.State.RESUMED)
            assertUserAgent(UserAgentMode.SAFARI_MOBILE)
            assertNull("must not load a second time", server.awaitRequest("GET", "/", QUIET_S))
        }
    }

    private fun withSharedApp(engine: EngineType, block: (Category, WebApp) -> Unit) {
        if (engine == EngineType.GECKOVIEW) {
            assumeTrue("GeckoView runtime not installed", provider.geckoEngineManager.isInstalled())
            provider.injectAndLoadGeckoView()
        }
        setGlobal(UserAgentMode.CHROME_MOBILE)
        val name = context.getString(CoreUiR.string.test_app_name)
        val category = Category(name = name, sharedSpace = true).let { it.copy(id = runBlocking { app.saveCategory(it) }) }
        val saved = WebApp(
            name = name,
            url = "${server.baseUrl}/",
            isolationId = UUID.randomUUID().toString(),
            engineType = engine,
            categoryId = category.id,
        ).let { it.copy(id = runBlocking { app.saveWebApp(it) }) }
        try {
            block(category, saved)
        } finally {
            runBlocking {
                app.deleteWebApp(saved)
                app.deleteCategory(category)
            }
        }
    }

    private fun globalDefaultReachesTheSite() {
        setGlobal(UserAgentMode.SAFARI_MOBILE)
        ActivityScenario.launch<WebViewActivity>(preview()).use { assertUserAgent(UserAgentMode.SAFARI_MOBILE) }
        setGlobal(UserAgentMode.CHROME_DESKTOP)
        ActivityScenario.launch<WebViewActivity>(preview()).use { assertUserAgent(UserAgentMode.CHROME_DESKTOP) }
    }

    private fun changeWhileOpenReloads() {
        setGlobal(UserAgentMode.CHROME_MOBILE)
        ActivityScenario.launch<WebViewActivity>(preview()).use { scenario ->
            assertUserAgent(UserAgentMode.CHROME_MOBILE)
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            assertNull("an unchanged user agent must not reload the page", server.awaitRequest("GET", "/", QUIET_S))
            scenario.moveToState(Lifecycle.State.CREATED)
            setGlobal(UserAgentMode.SAFARI_MOBILE)
            scenario.moveToState(Lifecycle.State.RESUMED)
            assertUserAgent(UserAgentMode.SAFARI_MOBILE)
        }
    }

    private fun assertUserAgent(mode: UserAgentMode) {
        val expected = mode.uaString(installedChromeVersion())
        assertEquals("User-Agent header", expected, server.awaitRequest("GET", "/", TIMEOUT_S)?.headers?.get("user-agent"))
        assertEquals("navigator.userAgent", expected, server.awaitRequest("POST", "/js", TIMEOUT_S)?.bodyText)
    }

    private fun setGlobal(mode: UserAgentMode) = runBlocking { provider.themeManager.setDefaultUaMode(mode) }

    private fun useGecko() {
        val manager = provider.geckoEngineManager
        assumeTrue("GeckoView runtime not installed", manager.isInstalled())
        provider.injectAndLoadGeckoView()
        WebViewActivity.engineFactory = { GeckoViewEngine(context, manager) }
    }

    private fun preview() = Intent(context, WebViewActivity::class.java)
        .putExtra(WebViewActivity.EXTRA_PREVIEW_URL, "${server.baseUrl}/")
        .putExtra(WebViewActivity.EXTRA_PREVIEW_NAME, context.getString(CoreUiR.string.test_app_name))

    private companion object {
        const val TIMEOUT_S = 30L
        const val QUIET_S = 3L
        const val PAGE = "<!doctype html><script>fetch('/js', { method: 'POST', body: navigator.userAgent })</script>"
    }
}
