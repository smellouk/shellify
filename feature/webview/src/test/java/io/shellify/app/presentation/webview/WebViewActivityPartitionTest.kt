package io.shellify.app.presentation.webview

import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.shellify.app.core.engine.BrowserEngine
import io.shellify.app.core.engine.BrowserEngineCallback
import io.shellify.app.core.engine.GeckoViewEngine
import io.shellify.app.core.engine.TorState
import io.shellify.app.core.theme.ThemeMode
import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.NotificationPermission
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.model.SessionPartition
import io.shellify.app.domain.model.UserAgentMode
import io.shellify.app.domain.model.WebApp
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** An open app whose session no longer fits its settings must stop at once, not when the user returns. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = WebViewActivityPartitionTest.ProviderApplication::class)
class WebViewActivityPartitionTest {

    private val provider get() = RuntimeEnvironment.getApplication() as ProviderApplication
    private val engines = mutableListOf<BrowserEngine>()
    private lateinit var controller: ActivityController<WebViewActivity>

    @Before
    fun setUp() {
        WebViewActivity.engineFactory = { newEngine().also { engines += it } }
        val intent = WebViewActivity.launchIntent(provider, APP_ID)
        controller = Robolectric.buildActivity(WebViewActivity::class.java, intent)
        controller.setup()
        waitUntil { engines.size == 1 && controller.get().viewOf(engines[0]) != null }
        controller.pause().stop()
        settle()
    }

    @After
    fun tearDown() {
        WebViewActivity.engineFactory = null
        controller.close()
    }

    @Test
    fun `a session in the background ends as soon as its app gets a proxy`() = endsAtOnce(DIRECT.copy(customProxy = PROXY))

    @Test
    fun `a session in the background ends as soon as its app is switched to Tor`() = endsAtOnce(DIRECT.copy(useTor = true))

    @Test
    fun `a session in the background ends as soon as its app leaves the shared space`() =
        endsAtOnce(DIRECT.copy(isolationId = "other"))

    @Test
    fun `a session goes on while its partition stays the same`() {
        provider.partition.value = DIRECT.copy()
        settle()
        verify(exactly = 0) { engines.single().destroy() }
    }

    @Test
    fun `leaving an app starts the notification service, but not while the process is about to end`() {
        assertEquals(1, serviceStarts())

        every { provider.processRestart.isRestarting } returns true
        controller.start().resume().pause().stop()
        assertEquals("The new process would get the service, too", 0, serviceStarts())
    }

    /** Since the last call, without the requests to stop it. */
    private fun serviceStarts(): Int = generateSequence { Shadows.shadowOf(provider).nextStartedService }
        .count { it.component?.className == BackgroundNotificationService::class.java.name && it.action == null }

    private fun endsAtOnce(changed: SessionPartition) {
        val old = engines.single()
        provider.partition.value = changed
        waitUntil { controller.get().findViewById<View>(android.R.id.content).visibility != View.VISIBLE }
        settle()
        verify(atLeast = 1) { old.destroy() }
        assertNull("The page must be gone from the screen", controller.get().viewOf(old))
        assertEquals("Nothing new may start in the background", 1, engines.size)
    }

    private fun WebViewActivity.viewOf(engine: BrowserEngine): ViewGroup? = engine.getView()?.parent as? ViewGroup

    private fun newEngine(): BrowserEngine {
        val view = FrameLayout(RuntimeEnvironment.getApplication())
        // The background service is for Gecko only.
        return mockk<GeckoViewEngine>(relaxed = true) {
            every { createView(any<Context>(), any<WebApp>(), any<BrowserEngineCallback>()) } returns view
            every { getView() } returns view
        }
    }

    private fun waitUntil(condition: () -> Boolean) {
        val end = System.nanoTime() + TIMEOUT_NS
        while (!condition() && System.nanoTime() < end) idle()
        assertTrue("Timed out", condition())
    }

    private fun settle() = repeat(SETTLE_ROUNDS) { idle() }

    private fun idle() {
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(POLL_MS)
    }

    class ProviderApplication private constructor(
        provider: WebViewServiceProvider,
        val partition: MutableStateFlow<SessionPartition?>,
    ) : Application(), WebViewServiceProvider by provider {

        constructor() : this(mockk(relaxed = true), MutableStateFlow(DIRECT))

        init {
            coEvery { provider.getWebAppById(APP_ID) } returns
                WebApp(id = APP_ID, name = "App", url = "https://site.test/", isolationId = DIRECT.isolationId)
                    .copy(notificationPermission = NotificationPermission.GRANTED)
            every { provider.resolveIsolationId(any(), any()) } returns DIRECT.isolationId
            every { provider.observeSessionPartition(APP_ID) } returns partition
            every { provider.passwordManager.screenshotProtection } returns MutableStateFlow(false)
            every { provider.passwordManager.passwordHash } returns MutableStateFlow(null)
            every { provider.passwordManager.wipeOnFailedAttempts } returns MutableStateFlow(false)
            every { provider.themeManager.themeMode } returns MutableStateFlow(ThemeMode.SYSTEM)
            every { provider.themeManager.dynamicColor } returns MutableStateFlow(false)
            every { provider.themeManager.defaultUaMode } returns MutableStateFlow(UserAgentMode.CHROME_MOBILE)
            every { provider.torManager.torState } returns MutableStateFlow(TorState.Stopped)
            every { provider.torManager.isSharedByAllApps } returns MutableStateFlow(false)
            every { provider.activeWebViewApps } returns MutableStateFlow(emptySet())
            every { provider.geckoEngineManager.isInstalled() } returns false
        }
    }

    private companion object {
        const val APP_ID = 42L
        val DIRECT = SessionPartition("private", isIncognito = false, useTor = false, customProxy = null)
        val PROXY = CustomProxy(ProxyType.SOCKS5, "proxy.test", 1080)
        const val TIMEOUT_NS = 10_000_000_000L
        const val POLL_MS = 10L
        const val SETTLE_ROUNDS = 20
    }
}
