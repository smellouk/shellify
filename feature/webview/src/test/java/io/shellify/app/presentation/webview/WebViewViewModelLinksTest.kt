package io.shellify.app.presentation.webview

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.shellify.app.core.engine.TorManager
import io.shellify.app.core.engine.TorState
import io.shellify.app.core.security.PasswordManager
import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.LockType
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.model.WebApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WebViewViewModelLinksTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val passwordManager = mockk<PasswordManager>(relaxed = true)
    private val torState = MutableStateFlow<TorState>(TorState.Connecting)
    private val torManager = mockk<TorManager>(relaxed = true) { every { torState } returns this@WebViewViewModelLinksTest.torState }

    private val app = WebApp(id = 1L, name = "Test", url = "https://test.com", lockType = LockType.NONE)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { passwordManager.passwordHash } returns MutableStateFlow("hash")
        every { passwordManager.wipeOnFailedAttempts } returns MutableStateFlow(false)
        coEvery { passwordManager.getFailedAttempts(any()) } returns 0
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun newVm(initialApp: WebApp = app) = WebViewViewModel(
        initialApp = initialApp,
        isolationManager = mockk(relaxed = true),
        updateWebApp = mockk(relaxed = true),
        passwordManager = passwordManager,
        torManager = torManager,
    )

    private fun TestScope.eventsOf(vm: WebViewViewModel): List<WebViewLinkEvent> {
        val events = mutableListOf<WebViewLinkEvent>()
        backgroundScope.launch(dispatcher) { vm.linkEvents.collect { events += it } }
        return events
    }

    private fun loadedUrl(vm: WebViewViewModel): String? =
        (vm.commands.replayCache.lastOrNull() as? WebViewCommand.LoadUrl)?.url

    // ── Share and copy ────────────────────────────────────────────────────────

    @Test
    fun `share and copy use the address the engine reports, not the start page`() = runTest(dispatcher) {
        val vm = newVm()
        val events = eventsOf(vm)
        vm.onShareLink("https://test.com/spa/route#x")
        vm.onCopyLink("https://test.com/spa/other")
        assertEquals(
            listOf(
                WebViewLinkEvent.Share("https://test.com/spa/route#x"),
                WebViewLinkEvent.Copy("https://test.com/spa/other", isSensitive = false),
            ),
            events,
        )
    }

    @Test
    fun `pages without a web address have nothing to share`() = runTest(dispatcher) {
        val vm = newVm()
        val events = eventsOf(vm)
        listOf(null, "", "about:blank", "data:text/html,x", "resource://android/x").forEach(vm::onShareLink)
        assertEquals(List(5) { WebViewLinkEvent.NothingToShare }, events)
    }

    @Test
    fun `a shared address is not replayed to a new collector`() = runTest(dispatcher) {
        val vm = newVm()
        eventsOf(vm)
        vm.onShareLink("https://test.com")
        assertTrue(eventsOf(vm).isEmpty())
    }

    @Test
    fun `copy is sensitive for incognito and tor apps only`() = runTest(dispatcher) {
        listOf(app.copy(alwaysIncognito = true) to true, app.copy(useTor = true) to true, app to false)
            .forEach { (webApp, isSensitive) ->
                val vm = newVm(webApp)
                val events = eventsOf(vm)
                vm.onCopyLink("https://test.com")
                assertEquals(listOf(WebViewLinkEvent.Copy("https://test.com", isSensitive)), events)
            }
    }

    @Test
    fun `the browser gets the current page, but never one of an app with tor or a proxy`() = runTest(dispatcher) {
        val vm = newVm()
        val events = eventsOf(vm)
        vm.onOpenInBrowser("https://test.com/spa/route")
        vm.onOpenInBrowser("about:blank")
        assertEquals(
            listOf(WebViewLinkEvent.OpenInBrowser("https://test.com/spa/route"), WebViewLinkEvent.NothingToShare),
            events,
        )

        val torVm = newVm(app.copy(useTor = true))
        val torEvents = eventsOf(torVm)
        torVm.onOpenInBrowser("https://test.com")
        assertTrue(torEvents.isEmpty())

        val proxyVm = newVm(app.copy(customProxy = CustomProxy(ProxyType.SOCKS5, "proxy.example.com", 1080)))
        val proxyEvents = eventsOf(proxyVm)
        proxyVm.onOpenInBrowser("https://test.com")
        assertTrue(proxyEvents.isEmpty())
    }

    @Test
    fun `a locked app reveals and loads nothing until it is unlocked`() = runTest(dispatcher) {
        listOf(LockType.PASSWORD, LockType.SYSTEM).forEach { lock ->
            val vm = newVm(app.copy(lockType = lock))
            val events = eventsOf(vm)
            vm.onShareLink("https://test.com/private")
            vm.onCopyLink("https://test.com/private")
            vm.onOpenInBrowser("https://test.com/private")
            vm.onOpenLinkClicked()
            vm.onOpenLinkSubmitted("https://example.com")
            assertTrue(events.isEmpty())
            assertFalse(vm.uiState.value.showOpenLinkDialog)
            assertNull(loadedUrl(vm))

            vm.onPasswordVerified()
            vm.onShareLink("https://test.com/private")
            assertEquals(listOf(WebViewLinkEvent.Share("https://test.com/private")), events)
        }
    }

    // ── Open link ─────────────────────────────────────────────────────────────

    @Test
    fun `a valid link loads in the current app and closes the dialog`() = runTest(dispatcher) {
        val vm = newVm()
        vm.onOpenLinkClicked()
        assertTrue(vm.uiState.value.showOpenLinkDialog)
        vm.onOpenLinkSubmitted("other-domain.com/page")
        assertEquals("https://other-domain.com/page", loadedUrl(vm))
        assertFalse(vm.uiState.value.showOpenLinkDialog)
    }

    /** No page finish is reported, as for a link that only changes the #fragment in GeckoView. */
    @Test
    fun `an opened link is not loaded again on return to the app`() = runTest(dispatcher) {
        val vm = newVm()
        val loaded = mutableListOf<String>()
        fun enterForeground() = backgroundScope.launch(dispatcher) {
            vm.commands.collect { command ->
                if (command is WebViewCommand.LoadUrl) {
                    loaded += command.url
                    vm.onLoadHandled(command)
                }
            }
        }
        val foreground = enterForeground()
        vm.onOpenLinkSubmitted("https://test.com/#part")
        foreground.cancel()
        enterForeground()
        assertEquals(listOf("https://test.com/#part"), loaded)

        vm.onOpenLinkSubmitted("https://test.com/#part")
        assertEquals("The same link can be opened again", 2, loaded.size)
    }

    @Test
    fun `a rejected link keeps the dialog open with the reason`() = runTest(dispatcher) {
        val vm = newVm()
        vm.onOpenLinkClicked()
        vm.onOpenLinkSubmitted("javascript:alert(document.cookie)")
        assertEquals(OpenLinkError.UNSUPPORTED_SCHEME, vm.uiState.value.openLinkError)
        vm.onOpenLinkTextChanged()
        assertNull(vm.uiState.value.openLinkError)
        vm.onOpenLinkSubmitted("hello world")
        assertEquals(OpenLinkError.INVALID, vm.uiState.value.openLinkError)
        assertTrue(vm.uiState.value.showOpenLinkDialog)
        assertNull(loadedUrl(vm))
    }

    @Test
    fun `a tor app opens links only once the circuit is ready`() = runTest(dispatcher) {
        val vm = newVm(app.copy(useTor = true))
        vm.onOpenLinkClicked()
        vm.onOpenLinkSubmitted("https://example.com")
        assertEquals(OpenLinkError.TOR_NOT_READY, vm.uiState.value.openLinkError)
        assertNull(loadedUrl(vm))

        torState.value = TorState.Ready
        vm.onOpenLinkSubmitted("https://example.com")
        assertEquals("https://example.com", loadedUrl(vm))
    }

    // ── The app moves to another partition ────────────────────────────────────

    @Test
    fun `a partition the app has left reveals and loads nothing`() = runTest(dispatcher) {
        val vm = newVm()
        val events = eventsOf(vm)
        vm.onOpenLinkClicked()
        vm.onPartitionLeft()
        assertFalse(vm.uiState.value.showOpenLinkDialog)

        vm.onShareLink("https://test.com/private")
        vm.onCopyLink("https://test.com/private")
        vm.onOpenInBrowser("https://test.com/private")
        vm.onOpenLinkClicked()
        vm.onOpenLinkSubmitted("https://example.com")
        assertTrue(events.isEmpty())
        assertFalse(vm.uiState.value.showOpenLinkDialog)
        assertNull(loadedUrl(vm))
        assertNull(vm.linkForNextSession)
    }

    @Test
    fun `the next session takes over a typed link`() = runTest(dispatcher) {
        val vm = newVm()
        vm.onOpenLinkSubmitted("https://test.com/typed")
        vm.onLoadHandled(WebViewCommand.LoadUrl("https://test.com/typed"))
        assertNull(vm.pendingLink)
        vm.onPartitionLeft()
        assertEquals("https://test.com/typed", vm.linkForNextSession)
    }
}
