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
import io.mockk.verifyOrder
import io.shellify.app.core.audio.AudioCommand
import io.shellify.app.core.audio.AudioStatus
import io.shellify.app.core.audio.PageAudio
import io.shellify.app.core.engine.BrowserEngine
import io.shellify.app.core.engine.BrowserEngineCallback
import io.shellify.app.core.engine.GeckoViewEngine
import io.shellify.app.core.engine.TorState
import io.shellify.app.core.theme.ThemeMode
import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.LockType
import io.shellify.app.domain.model.NotificationPermission
import io.shellify.app.domain.model.PageTheme
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.model.SessionPartition
import io.shellify.app.domain.model.UserAgentMode
import io.shellify.app.domain.model.WebApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
    private val callbacks = mutableListOf<BrowserEngineCallback>()
    private lateinit var controller: ActivityController<WebViewActivity>

    @Before
    fun setUp() {
        WebViewActivity.engineFactory = { newEngine().also { engines += it } }
        launch()
    }

    private fun launch() {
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
    fun `background audio ends as soon as its app gets a proxy`() = audioEndsAtOnce(DIRECT, DIRECT.copy(customProxy = PROXY))

    @Test
    fun `background audio ends as soon as the proxy of its app changes`() =
        audioEndsAtOnce(DIRECT.copy(customProxy = PROXY), DIRECT.copy(customProxy = PROXY.copy(host = "other.test")))

    @Test
    fun `background audio ends as soon as the proxy of its app is removed`() =
        audioEndsAtOnce(DIRECT.copy(customProxy = PROXY), DIRECT)

    @Test
    fun `background audio ends as soon as its app is switched to Tor`() = audioEndsAtOnce(DIRECT, DIRECT.copy(useTor = true))

    @Test
    fun `background audio ends as soon as Tor is switched off for its app`() = audioEndsAtOnce(DIRECT.copy(useTor = true), DIRECT)

    @Test
    fun `background audio ends as soon as a proxy takes the place of Tor`() =
        audioEndsAtOnce(DIRECT.copy(useTor = true), DIRECT.copy(customProxy = PROXY))

    @Test
    fun `background audio goes on while other settings of its app change`() {
        play(DIRECT.copy(customProxy = PROXY))
        provider.stored.value = provider.stored.value?.copy(name = "Renamed", lockType = LockType.SYSTEM)
        settle()
        assertEquals(true, provider.backgroundAudio.session.value?.isPlaying)
        verify(exactly = 0) { engines.single().destroy() }
    }

    @Test
    fun `an app whose address was changed opens it once when the user returns`() {
        val engine = engines.single()
        every { engine.getCurrentUrl() } returns APP.url
        provider.stored.value = APP.copy(url = NEW_URL)
        settle()
        verify(exactly = 0) { engine.loadUrl(NEW_URL) }

        returnToApp()
        returnToApp()
        verify(exactly = 1) { engine.loadUrl(NEW_URL) }
        verify(exactly = 0) { engine.reload() }
    }

    @Test
    fun `an app keeps its page when anything but the address was changed`() {
        val engine = engines.single()
        every { engine.getCurrentUrl() } returns APP.url
        provider.stored.value = APP.copy(name = "Renamed", textSizePercent = 150, pageTheme = PageTheme.DARK, isFullscreen = true)

        returnToApp()
        verify(exactly = 1) { engine.loadUrl(any()) }
        verify(exactly = 0) { engine.reload() }
    }

    private fun returnToApp() {
        controller.start().resume()
        settle()
        controller.pause().stop()
        settle()
    }

    private fun play(start: SessionPartition) {
        controller.close()
        engines.clear()
        callbacks.clear()
        provider.store(start)
        launch()
        callbacks.single().onAudioChanged(PLAYING)
        assertEquals(true, provider.backgroundAudio.session.value?.isPlaying)
    }

    private fun audioEndsAtOnce(from: SessionPartition, to: SessionPartition) {
        play(from)
        val old = engines.single()
        provider.store(to)
        waitUntil { controller.get().findViewById<View>(android.R.id.content).visibility != View.VISIBLE }
        settle()
        verifyOrder {
            old.controlAudio(AudioCommand.STOP)
            old.keepInFront(false)
            old.destroy()
        }
        assertNull(provider.backgroundAudio.session.value)

        // Neither a late report of the closed page nor deleting the app brings anything back.
        callbacks.single().onAudioChanged(PLAYING)
        provider.stored.value = null
        settle()
        assertNull(provider.backgroundAudio.session.value)
        verify(exactly = 0) { old.loadUrl("about:blank") }
        assertEquals("Nothing new may start in the background", 1, engines.size)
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
            every { createView(any<Context>(), any<WebApp>(), any<BrowserEngineCallback>()) } answers {
                callbacks += thirdArg<BrowserEngineCallback>()
                view
            }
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
        val stored: MutableStateFlow<WebApp?>,
    ) : Application(), WebViewServiceProvider by provider {

        constructor() : this(mockk(relaxed = true), MutableStateFlow(DIRECT), MutableStateFlow(APP))

        /** Both flows come from the same row. */
        fun store(partition: SessionPartition) {
            stored.value = APP.copy(useTor = partition.useTor, customProxy = partition.customProxy)
            this.partition.value = partition
        }

        init {
            coEvery { provider.getWebAppById(APP_ID) } answers { stored.value }
            every { provider.observeWebApp(APP_ID) } returns stored
            val interruptions = mockk<AudioInterruptions>(relaxed = true) { every { onPlaying(any()) } returns true }
            every { provider.backgroundAudio } returns
                BackgroundAudioController(CoroutineScope(Dispatchers.Main), startService = { true }) { _, _ -> interruptions }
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
        val APP = WebApp(
            id = APP_ID,
            name = "App",
            url = "https://site.test/",
            isolationId = DIRECT.isolationId,
            notificationPermission = NotificationPermission.GRANTED,
            backgroundAudioEnabled = true,
        )
        const val NEW_URL = "https://new.test/"
        val PLAYING = PageAudio(AudioStatus.PLAYING)
        val PROXY = CustomProxy(ProxyType.SOCKS5, "proxy.test", 1080)
        const val TIMEOUT_NS = 10_000_000_000L
        const val POLL_MS = 10L
        const val SETTLE_ROUNDS = 20
    }
}
