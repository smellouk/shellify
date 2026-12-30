package io.shellify.app.presentation.webview

import android.app.Application
import android.content.Intent
import android.os.Looper
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.shellify.app.core.clientcert.ClientCertificateRequest
import io.shellify.app.core.clientcert.ClientCertificateSession
import io.shellify.app.core.engine.GeckoRoute
import io.shellify.app.core.engine.RouteEntry
import io.shellify.app.core.engine.geckoRoute
import io.shellify.app.core.engine.installedChromeVersion
import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.model.SessionPartition
import io.shellify.app.domain.model.UserAgentMode
import io.shellify.app.domain.model.WebApp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.geckoview.GeckoSession
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.util.concurrent.CopyOnWriteArrayList

/** The background session follows the partition of its app, and a Tor app passes the Tor gate every time. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = BackgroundNotificationPartitionTest.ProviderApplication::class)
class BackgroundNotificationPartitionTest {

    private class Opened(val contextId: String?, val isBlocking: Boolean, val session: GeckoSession)

    private val provider get() = RuntimeEnvironment.getApplication() as ProviderApplication
    private val opened = CopyOnWriteArrayList<Opened>()
    private lateinit var service: BackgroundNotificationService

    @Before
    fun setUp() {
        checkNotNull(torManager)
        checkNotNull(torExit)
        checkNotNull(routing)
        service = Robolectric.buildService(BackgroundNotificationService::class.java).create().get()
        service.sessionFactory = { settings ->
            mockk<GeckoSession>(relaxed = true).also { opened += Opened(settings.contextId, settings.useTrackingProtection, it) }
        }
    }

    @Test
    fun `a change while the Tor app waits for Tor abandons that attempt`() {
        start(useTor = true)
        waitUntil { waits.size == 1 }

        partition.value = SessionPartition("cat_1", isIncognito = false, useTor = true)
        waitUntil { waits.size == 2 }
        released(waits[0])
        waits[0].isReady.complete(true)
        settle()
        assertTrue("Nothing may open before Tor is ready for the new attempt", opened.isEmpty())

        waits[1].isReady.complete(true)
        waitUntil { opened.size == 1 }
        settle()
        assertEquals(listOf("cat_1"), opened.map { it.contextId })
        released(waits[1], times = 0)
    }

    @Test
    fun `a change while the Tor app is open closes it and passes the Tor gate again`() {
        start(useTor = true)
        waitUntil { waits.size == 1 }
        waits[0].isReady.complete(true)
        waitUntil { opened.size == 1 }

        partition.value = SessionPartition("cat_1", isIncognito = false, useTor = true)
        waitUntil { waits.size == 2 }
        verify(exactly = 1) { opened[0].session.close() }
        released(waits[0])
        assertEquals("Nothing may open before Tor is ready again", 1, opened.size)

        waits[1].isReady.complete(true)
        waitUntil { opened.size == 2 }
        assertEquals(listOf("private", "cat_1"), opened.map { it.contextId })
        released(waits[1], times = 0)
    }

    @Test
    fun `a Tor app without a route after the change stays closed`() {
        start(useTor = true)
        waitUntil { waits.size == 1 }
        waits[0].isReady.complete(true)
        waitUntil { opened.size == 1 }

        partition.value = SessionPartition("cat_1", isIncognito = false, useTor = true)
        waitUntil { waits.size == 2 }
        waits[1].isReady.complete(false)
        waitUntil { isStopped }

        assertEquals(1, opened.size)
        released(waits[1])
    }

    @Test
    fun `Gecko runs before it is asked for the Tor route, and not before Tor is ready`() {
        start(useTor = true)
        waitUntil { waits.size == 1 }
        settle()
        verify(exactly = 0) { engineManager.getRuntime() }

        waits[0].isReady.complete(true)
        waitUntil { opened.size == 1 }
        coVerifyOrder {
            engineManager.getRuntime()
            routing.enter(GeckoRoute.Tor)
        }
    }

    @Test
    fun `without Tor neither Gecko nor a session is started`() {
        start(useTor = true)
        waitUntil { waits.size == 1 }
        waits[0].isReady.complete(false)
        waitUntil { isStopped }

        verify(exactly = 0) { engineManager.getRuntime() }
        coVerify(exactly = 0) { routing.enter(any()) }
        assertTrue(opened.isEmpty())
        released(waits[0])
    }

    @Test
    fun `every session gets the user agent that applies when it is opened, also behind Tor`() {
        start(useTor = true)
        waitUntil { waits.size == 1 }
        waits[0].isReady.complete(true)
        waitUntil { opened.size == 1 }
        verify { opened[0].session.settings.userAgentOverride = UserAgentMode.CHROME_MOBILE.uaString(installedChromeVersion()) }

        coEvery { provider.getWebAppById(APP_ID) } returns webApp(useTor = true).copy(uaMode = UserAgentMode.SAFARI_MOBILE)
        partition.value = SessionPartition("cat_1", isIncognito = false, useTor = true)
        waitUntil { waits.size == 2 }
        waits[1].isReady.complete(true)
        waitUntil { opened.size == 2 }
        verify { opened[1].session.settings.userAgentOverride = UserAgentMode.SAFARI_MOBILE.uaString(null) }
    }

    @Test
    fun `an app switched to Tor in the meantime does not come back without it`() {
        start(useTor = false)
        waitUntil { opened.size == 1 }

        coEvery { provider.getWebAppById(APP_ID) } returns webApp(useTor = true)
        partition.value = SessionPartition("cat_1", isIncognito = false, useTor = false)
        waitUntil { waits.size == 1 }

        settle()
        assertEquals(1, opened.size)
    }

    @Test
    fun `an http address loads in the background only if its app allows it`() {
        start(useTor = false)
        waitUntil { opened.size == 1 }

        val app = webApp(useTor = false).copy(url = "http://example.com")
        coEvery { provider.getWebAppById(APP_ID) } returns app
        partition.value = SessionPartition("cat_1", isIncognito = false, useTor = false)
        waitUntil { opened.size == 2 }
        settle()
        verify(exactly = 0) { opened[1].session.loadUri(any<String>()) }

        coEvery { provider.getWebAppById(APP_ID) } returns app.copy(allowHttp = true)
        partition.value = SessionPartition("cat_2", isIncognito = false, useTor = false)
        waitUntil { opened.size == 3 }
        settle()
        verify(exactly = 1) { opened[2].session.loadUri("http://example.com") }
    }

    @Test
    fun `switching Tor on closes the direct session and passes the Tor gate, in the same storage`() {
        start(useTor = false)
        waitUntil { opened.size == 1 }

        switchTor(true)
        waitUntil { waits.size == 1 }
        verify(exactly = 1) { opened[0].session.close() }
        settle()
        assertEquals("Nothing may open before Tor is ready", 1, opened.size)

        waits[0].isReady.complete(true)
        waitUntil { opened.size == 2 }
        coVerify(exactly = 1) { routing.enter(GeckoRoute.Tor) }
        assertEquals(listOf("private", "private"), opened.map { it.contextId })
    }

    @Test
    fun `switching Tor off closes the Tor session and opens a plain one`() {
        start(useTor = true)
        waitUntil { waits.size == 1 }
        waits[0].isReady.complete(true)
        waitUntil { opened.size == 1 }

        switchTor(false)
        waitUntil { opened.size == 2 }

        verify(exactly = 1) { opened[0].session.close() }
        released(waits[0])
        assertEquals(1, waits.size)
        coVerify(exactly = 1) { routing.enter(GeckoRoute.Tor) }
    }

    @Test
    fun `an app read before Tor was switched on does not open without it`() {
        partition.value = SessionPartition("private", isIncognito = false, useTor = true)
        coEvery { provider.getWebAppById(APP_ID) } returns webApp(useTor = false)
        service.onStartCommand(startIntent(), 0, 1)
        waitUntil { waits.size == 1 }
        settle()

        assertTrue(opened.isEmpty())
    }

    @Test
    fun `the session follows the ad-block switch of its app`() {
        start(useTor = false)
        waitUntil { opened.size == 1 }

        coEvery { provider.getWebAppById(APP_ID) } returns webApp(useTor = false).copy(adBlockEnabled = false)
        partition.value = SessionPartition("cat_1", isIncognito = false, useTor = false)
        waitUntil { opened.size == 2 }

        assertEquals(listOf(true, false), opened.map { it.isBlocking })
    }

    @Test
    fun `a removed app loses its session and stops the service`() = endsWith(null)

    @Test
    fun `an app that became incognito loses its session and stops the service`() =
        endsWith(SessionPartition("private", isIncognito = true, useTor = true))

    private fun endsWith(next: SessionPartition?) {
        start(useTor = true)
        waitUntil { waits.size == 1 }
        waits[0].isReady.complete(true)
        waitUntil { opened.size == 1 }

        partition.value = next
        waitUntil { isStopped }

        verify(exactly = 1) { opened[0].session.close() }
        released(waits[0])
        assertEquals(1, waits.size)
    }

    @Test
    fun `a certificate request goes to a session that cannot ask, which ends with the page`() {
        start(useTor = false)
        waitUntil { opened.size == 1 }
        val delegate = slot<GeckoSession.PromptDelegate>()
        verify { opened[0].session.promptDelegate = capture(delegate) }
        every { opened[0].session.promptDelegate } returns delegate.captured

        val prompt = mockk<GeckoSession.PromptDelegate.CertificateRequest>(relaxed = true)
        delegate.captured.onRequestCertificate(opened[0].session, prompt)

        val certificates = provider.clientCertificates
        val session = ClientCertificateSession.inBackground(webApp(useTor = false))
        assertFalse(session.canAsk)
        val request = slot<ClientCertificateRequest>()
        verify(exactly = 1) { certificates.request(session, capture(request)) }
        partition.value = null
        waitUntil { isStopped }
        verify(exactly = 1) { certificates.endSession(session) }
        // Gecko would remember "none" for the app itself.
        request.captured.answer(null)
        verify(exactly = 0) { prompt.confirm(any<String>()) }
    }

    @Test
    fun `the same command again keeps the running session`() {
        start(useTor = false)
        waitUntil { opened.size == 1 }

        start(useTor = false, startId = 2)
        settle()

        assertEquals(1, opened.size)
        verify(exactly = 0) { opened[0].session.close() }
    }

    @Test
    fun `closing Shellify during a start waits until the start is settled`() {
        start(useTor = true)
        waitUntil { waits.size == 1 }

        service.onTaskRemoved(null)
        verify(exactly = 0) { torExit.exitIfUnused() }

        waits[0].isReady.complete(true)
        waitUntil { opened.size == 1 }
        settle()
        verify(exactly = 1) { torExit.exitIfUnused() }

        service.onTaskRemoved(null)
        verify(exactly = 2) { torExit.exitIfUnused() }
    }

    @Test
    fun `an app opens on its own route only`() {
        start(webApp(useTor = false).copy(customProxy = PROXY))
        waitUntil { opened.size == 1 }

        coVerifyOrder {
            engineManager.getRuntime()
            routing.enter(GeckoRoute.Proxy(PROXY))
        }
        assertTrue("Tor is not needed", waits.isEmpty())
    }

    @Test
    fun `an app stays closed while Gecko belongs to the route of another one`() {
        listOf(webApp(useTor = false), webApp(useTor = false).copy(customProxy = PROXY)).forEachIndexed { index, app ->
            coEvery { routing.enter(app.geckoRoute) } returns if (index == 0) RouteEntry.TAKEN else RouteEntry.REFUSED
            start(app, startId = index + 1)
            waitUntil { isStopped }
            settle()
            assertTrue(opened.isEmpty())
        }
    }

    @Test
    fun `a new proxy closes the session, and the next one asks for the new route`() {
        start(useTor = false)
        waitUntil { opened.size == 1 }

        coEvery { routing.enter(GeckoRoute.Proxy(PROXY)) } returns RouteEntry.TAKEN
        switchTo(webApp(useTor = false).copy(customProxy = PROXY))
        waitUntil { isStopped }

        verify(exactly = 1) { opened[0].session.close() }
        assertEquals(1, opened.size)
    }

    @Test
    fun `an app read before its proxy was set, or before it was removed, waits for the partition that belongs to it`() {
        val app = webApp(useTor = false)
        listOf(app to PROXY, app.copy(customProxy = PROXY) to null).forEach { (stored, proxy) ->
            partition.value = SessionPartition("private", isIncognito = false, useTor = false, customProxy = proxy)
            coEvery { provider.getWebAppById(APP_ID) } returns stored
            service.onStartCommand(startIntent(), 0, 1)
            settle()
            assertTrue(opened.isEmpty())
        }
        switchTo(app.copy(customProxy = PROXY))
        waitUntil { opened.size == 1 }
    }

    private val partition get() = provider.partition
    private val waits get() = provider.waits

    // Read outside of verify {}, which would count the reads as well.
    private val torManager by lazy { provider.torManager }
    private val torExit by lazy { provider.torExit }
    private val engineManager by lazy { provider.geckoEngineManager }
    private val routing by lazy { engineManager.routing }

    private val isStopped get() = Shadows.shadowOf(service).isStoppedBySelf

    private fun released(wait: Wait, times: Int = 1) = verify(exactly = times) { torManager.release(wait.token) }

    private fun start(useTor: Boolean, startId: Int = 1) = start(webApp(useTor), startId)

    private fun start(app: WebApp, startId: Int = 1) {
        switchTo(app)
        service.onStartCommand(startIntent(), 0, startId)
        // The shadow also counts stopSelf(id), which only ends earlier commands.
        ReflectionHelpers.setField(Shadows.shadowOf(service), "selfStopped", false)
    }

    private fun startIntent() = Intent(provider, BackgroundNotificationService::class.java)
        .putExtra(BackgroundNotificationService.EXTRA_APP_ID, APP_ID)

    /** What a changed switch in the settings of the app leads to. */
    private fun switchTor(useTor: Boolean) = switchTo(webApp(useTor))

    private fun switchTo(app: WebApp) {
        coEvery { provider.getWebAppById(APP_ID) } returns app
        partition.value = SessionPartition(app.isolationId, isIncognito = false, useTor = app.useTor, customProxy = app.customProxy)
    }

    private fun webApp(useTor: Boolean) =
        WebApp(id = APP_ID, name = "App", url = "https://example.com", isolationId = "private", useTor = useTor)

    /** The service works on the main looper and on a background dispatcher in turn. */
    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TIMEOUT_NS
        while (!condition()) {
            assertTrue("Timed out", System.nanoTime() < deadline)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(POLL_MS)
        }
    }

    /** Gives anything unexpected the time to happen. */
    private fun settle() = repeat(SETTLE_ROUNDS) {
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(POLL_MS)
    }

    class Wait(val token: Any, val isReady: CompletableDeferred<Boolean> = CompletableDeferred())

    class ProviderApplication private constructor(
        provider: WebViewServiceProvider,
        val partition: MutableStateFlow<SessionPartition?>,
        val waits: CopyOnWriteArrayList<Wait>,
    ) : Application(), WebViewServiceProvider by provider {

        constructor() : this(mockk(relaxed = true), MutableStateFlow(null), CopyOnWriteArrayList())

        init {
            every { provider.torManager.isSharedByAllApps } returns MutableStateFlow(false)
            coEvery { provider.torManager.awaitReady(any(), any(), any()) } coAnswers {
                Wait(firstArg()).also { waits += it }.isReady.await()
            }
            coEvery { provider.geckoEngineManager.routing.enter(any()) } returns RouteEntry.READY
            every { provider.themeManager.defaultUaMode } returns MutableStateFlow(UserAgentMode.CHROME_MOBILE)
            every { provider.activeWebViewApps } returns MutableStateFlow(emptySet())
            every { provider.observeSessionPartition(APP_ID) } returns partition
        }
    }

    private companion object {
        const val APP_ID = 42L
        val PROXY = CustomProxy(ProxyType.SOCKS5, "proxy.test", 1080)
        const val TIMEOUT_NS = 10_000_000_000L
        const val POLL_MS = 10L
        const val SETTLE_ROUNDS = 20
    }
}
