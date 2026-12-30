package io.shellify.app.presentation.webview

import androidx.lifecycle.ViewModelStore
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.shellify.app.core.isolation.IsolatedDataCleaner
import io.shellify.app.core.engine.BrowserEngine
import io.shellify.app.core.engine.GeckoViewEngine
import io.shellify.app.core.engine.TorManager
import io.shellify.app.core.engine.TorState
import io.shellify.app.core.isolation.IsolationManager
import io.shellify.app.core.security.PasswordManager
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.LockType
import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.usecase.DeleteAllAppsUseCase
import io.shellify.app.domain.usecase.UpdateWebAppUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Verifies Tor integration in WebViewViewModel per Plan 02-05 Task 1.
 *
 * Behaviours:
 *  1. When useTor == false, onAppReady emits LoadUrl immediately (no torState observation)
 *  2. When useTor == true, onAppReady does NOT emit LoadUrl until torState reaches TorState.Ready
 *  3. A plain GeckoView app that shares the Tor route says so when Tor is down, and recovers with it
 *  4. onSessionEnd releases the Tor session
 *  5. onNewTorIdentity invokes torManager.newIdentity once and emits NewTorIdentityRequested
 *  6. uiState.torState forwards the latest TorState from torManager.torState
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WebViewViewModelTorTest {

    private val testDispatcher = StandardTestDispatcher()
    private val testScope = TestScope(testDispatcher)

    private val torStateFlow = MutableStateFlow<TorState>(TorState.Stopped)
    private val torManager = mockk<TorManager>(relaxed = true) {
        every { torState } returns torStateFlow
    }

    private val isolationManager = mockk<IsolationManager>(relaxed = true)
    private val updateWebApp = mockk<UpdateWebAppUseCase>(relaxed = true)
    private val passwordManager = mockk<PasswordManager>(relaxed = true) {
        every { passwordHash } returns MutableStateFlow(null)
    }
    private val deleteAllApps = mockk<DeleteAllAppsUseCase>(relaxed = true)
    private val dataCleaner = mockk<IsolatedDataCleaner>(relaxed = true)

    private val nonTorApp = WebApp(
        id = 1L,
        name = "Test App",
        url = "https://example.com",
        lockType = LockType.NONE,
        useTor = false,
        preserveTorIdentity = false,
    )

    private val torApp = WebApp(
        id = 2L,
        name = "Tor App",
        url = "https://example.onion",
        lockType = LockType.NONE,
        useTor = true,
        preserveTorIdentity = false,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(
        app: WebApp,
        torManager: TorManager? = this.torManager,
        sessionIsolationId: String = app.isolationId,
    ): WebViewViewModel =
        WebViewViewModel(
            initialApp = app,
            isolationManager = isolationManager,
            updateWebApp = updateWebApp,
            passwordManager = passwordManager,
            deleteAllAppsUseCase = deleteAllApps,
            dataCleaner = dataCleaner,
            torManager = torManager,
            sessionIsolationId = sessionIsolationId,
        )

    /**
     * Test 1: When useTor == false, onAppReady emits LoadUrl immediately without waiting.
     */
    @Test
    fun `when useTor false, onAppReady emits LoadUrl immediately`() = testScope.runTest {
        val vm = createViewModel(nonTorApp)
        advanceUntilIdle()

        vm.onAppReady(nonTorApp)
        advanceUntilIdle()

        val cmd = vm.commands.first()
        assertEquals(WebViewCommand.LoadUrl(nonTorApp.url), cmd)
    }

    /**
     * Test 2: When useTor == true, onAppReady does NOT emit LoadUrl until torState == Ready.
     */
    @Test
    fun `when useTor true, onAppReady gates LoadUrl on TorState Ready`() = testScope.runTest {
        torStateFlow.value = TorState.Connecting
        val vm = createViewModel(torApp)
        advanceUntilIdle()  // Safe: no withTimeoutOrNull in play yet during vm init.

        vm.onAppReady(torApp)
        // Use runCurrent() instead of advanceUntilIdle() here and below.
        // advanceUntilIdle() advances virtual time through ALL pending delays, including
        // the TOR_STARTUP_TIMEOUT_MS delay, which would fire the timeout and emit an error
        // before TorState.Ready ever arrives, causing a false failure.
        runCurrent()

        // Should NOT have emitted LoadUrl yet while Connecting
        val commands = mutableListOf<WebViewCommand>()
        val job = launch { vm.commands.collect { commands += it } }

        // No LoadUrl should be emitted while Connecting
        runCurrent()
        assertFalse("No LoadUrl while Connecting", commands.any { it is WebViewCommand.LoadUrl })

        // Emit Ready: now LoadUrl should be dispatched.
        // advanceUntilIdle() is safe here because withTimeoutOrNull cancels its internal timer
        // the moment filter.first() returns TorState.Ready, leaving no residual delayed tasks.
        torStateFlow.value = TorState.Ready
        advanceUntilIdle()

        val loadUrlCommands = commands.filterIsInstance<WebViewCommand.LoadUrl>()
        assertEquals("Exactly one LoadUrl emitted on Ready", 1, loadUrlCommands.size)
        assertEquals(torApp.url, loadUrlCommands[0].url)

        job.cancel()
    }

    /**
     * Test 4: onSessionEnd releases exactly the session that onAppReady opened.
     */
    @Test
    fun `onSessionEnd releases the Tor session opened by onAppReady`() = testScope.runTest {
        val vm = createViewModel(torApp)
        vm.onAppReady(torApp)
        runCurrent()

        vm.onSessionEnd()

        verify(exactly = 1) { torManager.ensureStarted(vm, keepIdentity = false) }
        verify(exactly = 1) { torManager.release(vm) }
    }

    /**
     * Test 5: onNewTorIdentity invokes torManager.newIdentity once and emits NewTorIdentityRequested.
     */
    @Test
    fun `onNewTorIdentity calls torManager newIdentity and emits NewTorIdentityRequested`() = testScope.runTest {
        val vm = createViewModel(torApp)
        advanceUntilIdle()

        vm.onNewTorIdentity()
        advanceUntilIdle()

        verify(exactly = 1) { torManager.newIdentity() }
        val cmd = vm.commands.first()
        assertEquals(WebViewCommand.NewTorIdentityRequested, cmd)
    }

    /**
     * Test 6: uiState.torState forwards the latest TorState from torManager.torState.
     */
    @Test
    fun `uiState torState reflects torManager torState flow`() = testScope.runTest {
        torStateFlow.value = TorState.Stopped
        val vm = createViewModel(torApp)
        advanceUntilIdle()

        assertEquals(TorState.Stopped, vm.uiState.value.torState)

        torStateFlow.value = TorState.Connecting
        advanceUntilIdle()
        assertEquals(TorState.Connecting, vm.uiState.value.torState)

        torStateFlow.value = TorState.Ready
        advanceUntilIdle()
        assertEquals(TorState.Ready, vm.uiState.value.torState)
    }

    /**
     * Test 7: When TorService never emits Ready or Error within TOR_STARTUP_TIMEOUT_MS,
     * onAppReady must surface a WebLoadError instead of freezing the UI forever (CR-07).
     */
    @Test
    fun `when tor startup exceeds timeout, onAppReady surfaces error instead of freezing`() =
        testScope.runTest {
            // TorService is stuck at Connecting, no Ready/Error broadcast ever arrives.
            torStateFlow.value = TorState.Connecting
            val vm = createViewModel(torApp)
            runCurrent()  // Run vm init without advancing virtual time.

            vm.onAppReady(torApp)
            runCurrent()  // Run the coroutine to its filter.first() suspension point.

            // Just before the deadline: no error yet.
            // advanceTimeBy runs all tasks that become due at the new virtual time, so
            // no explicit runCurrent() is needed after it.
            advanceTimeBy(WebViewViewModel.TOR_STARTUP_TIMEOUT_MS - 1_000L)
            assertEquals(null, vm.uiState.value.error)

            // Cross the deadline: timeout fires, withTimeoutOrNull returns null, error is set.
            advanceTimeBy(2_000L)
            val error = vm.uiState.value.error
            assertTrue("Expected a WebLoadError after timeout but got $error", error != null)
        }

    private fun TestScope.loadedViewModel(commands: MutableList<WebViewCommand>): WebViewViewModel {
        torStateFlow.value = TorState.Ready
        val vm = createViewModel(torApp)
        backgroundScope.launch { vm.commands.collect { commands += it } }
        vm.onAppReady(torApp)
        runCurrent()
        assertEquals(listOf(WebViewCommand.LoadUrl(torApp.url)), commands)
        return vm
    }

    @Test
    fun `without a TorManager a Tor app shows an error and loads nothing`() = testScope.runTest {
        val vm = createViewModel(torApp, torManager = null)
        val commands = mutableListOf<WebViewCommand>()
        backgroundScope.launch { vm.commands.collect { commands += it } }

        vm.onAppReady(torApp)
        advanceUntilIdle()

        assertTrue(commands.isEmpty())
        assertEquals(WebLoadError.TorUnavailable, vm.uiState.value.error)
    }

    @Test
    fun `returning to the app keeps Tor running without loading the page again`() = testScope.runTest {
        val commands = mutableListOf<WebViewCommand>()
        val vm = loadedViewModel(commands)

        vm.onSessionStart()
        runCurrent()

        verify(exactly = 2) { torManager.ensureStarted(vm, keepIdentity = false) }
        verify(exactly = 0) { torManager.release(any()) }
        assertEquals(1, commands.size)
    }

    @Test
    fun `returning before the app was unlocked does not start Tor`() = testScope.runTest {
        val vm = createViewModel(torApp)

        vm.onSessionStart()
        runCurrent()

        verify(exactly = 0) { torManager.ensureStarted(any(), any()) }
    }

    @Test
    fun `a Tor restart does not load a healthy page again`() = testScope.runTest {
        val commands = mutableListOf<WebViewCommand>()
        loadedViewModel(commands)

        torStateFlow.value = TorState.Connecting
        runCurrent()
        torStateFlow.value = TorState.Ready
        runCurrent()

        assertEquals(1, commands.size)
    }

    @Test
    fun `a page that failed while Tor was down is loaded again once Tor is back`() = testScope.runTest {
        val commands = mutableListOf<WebViewCommand>()
        val vm = loadedViewModel(commands)
        torStateFlow.value = TorState.Connecting
        runCurrent()

        vm.onError(-1, "proxy refused")
        assertEquals(null, vm.uiState.value.error)
        torStateFlow.value = TorState.Ready
        runCurrent()

        assertEquals(WebViewCommand.Reload, commands.last())
        assertEquals(2, commands.size)
    }

    @Test
    fun `a new user agent waits for Tor and then reloads the page once`() = testScope.runTest {
        val commands = mutableListOf<WebViewCommand>()
        val vm = loadedViewModel(commands)
        vm.onLoadHandled(commands.single() as WebViewCommand.LoadUrl)
        assertTrue("Tor is connected", vm.onUserAgentChanged())

        torStateFlow.value = TorState.Connecting
        runCurrent()
        assertFalse(vm.onUserAgentChanged())
        assertEquals(1, commands.size)
        torStateFlow.value = TorState.Ready
        runCurrent()

        assertEquals(WebViewCommand.Reload, commands.last())
        assertEquals(2, commands.size)
        assertFalse("That reload already brings the new user agent", vm.onUserAgentChanged())
    }

    @Test
    fun `a new user agent neither loses nor repeats a link that waits for Tor`() = testScope.runTest {
        val commands = mutableListOf<WebViewCommand>()
        val vm = loadedViewModel(commands)
        vm.onLoadHandled(commands.single() as WebViewCommand.LoadUrl)
        torStateFlow.value = TorState.Connecting
        runCurrent()

        vm.onLinkReceived(LINK)
        runCurrent()
        assertFalse(vm.onUserAgentChanged())
        assertEquals(LINK, vm.pendingLink)
        assertEquals("Nothing may load before Tor is back", 1, commands.size)

        torStateFlow.value = TorState.Ready
        runCurrent()
        assertFalse("The link is about to load", vm.onUserAgentChanged())
        vm.onLoadHandled(commands.last() as WebViewCommand.LoadUrl)
        advanceUntilIdle()
        assertEquals(listOf(torApp.url, LINK), commands.map { (it as WebViewCommand.LoadUrl).url })
        assertEquals(null, vm.pendingLink)
    }

    @Test
    fun `a new user agent does not reload a plain app that is cut off with Tor`() = testScope.runTest {
        val commands = mutableListOf<WebViewCommand>()
        val vm = cutOffPlainApp(TorState.Connecting, commands)

        assertFalse(vm.onUserAgentChanged())
        torStateFlow.value = TorState.Ready
        runCurrent()

        assertEquals(listOf<WebViewCommand>(WebViewCommand.Reload), commands)
    }

    @Test
    fun `a refused route is shown even while Tor is not connected`() = testScope.runTest {
        val vm = createViewModel(torApp)
        torStateFlow.value = TorState.Connecting
        runCurrent()

        vm.onError(GeckoViewEngine.ERROR_TOR_ROUTING, "")

        assertEquals(WebLoadError.TorUnavailable, vm.uiState.value.error)
    }

    @Test
    fun `retry after a failed start loads the page once Tor is connected`() = testScope.runTest {
        val vm = createViewModel(torApp)
        val commands = mutableListOf<WebViewCommand>()
        backgroundScope.launch { vm.commands.collect { commands += it } }
        vm.onAppReady(torApp)
        torStateFlow.value = TorState.Error("failed")
        runCurrent()
        assertTrue(vm.uiState.value.error != null)

        vm.onTorRetry()
        torStateFlow.value = TorState.Ready
        runCurrent()

        verify(exactly = 1) { torManager.retry() }
        assertEquals(null, vm.uiState.value.error)
        assertEquals(listOf(WebViewCommand.LoadUrl(torApp.url)), commands)
    }

    private fun TestScope.cutOffPlainApp(state: TorState, commands: MutableList<WebViewCommand>): WebViewViewModel {
        every { torManager.isSharedByAllApps } returns MutableStateFlow(true)
        torStateFlow.value = state
        val vm = createViewModel(nonTorApp.copy(engineType = EngineType.GECKOVIEW))
        backgroundScope.launch { vm.commands.collect { commands += it } }
        runCurrent()
        vm.onError(-1, "proxy refused")
        vm.onPageFinished(nonTorApp.url)
        runCurrent()
        assertEquals(WebLoadError.SharedTorDown, vm.uiState.value.error)
        commands.clear()
        return vm
    }

    @Test
    fun `a plain app cut off by a Tor failure retries Tor first and then its page`() = testScope.runTest {
        val commands = mutableListOf<WebViewCommand>()
        val vm = cutOffPlainApp(TorState.Error("gave up"), commands)

        vm.onRetry()
        runCurrent()
        verify(exactly = 1) { torManager.retry() }
        assertTrue(vm.uiState.value.isRetrying)
        assertEquals("the reason stays visible", WebLoadError.SharedTorDown, vm.uiState.value.error)
        assertTrue(commands.isEmpty())

        torStateFlow.value = TorState.Connecting
        runCurrent()
        torStateFlow.value = TorState.Ready
        runCurrent()
        assertEquals(listOf<WebViewCommand>(WebViewCommand.Reload), commands)
    }

    @Test
    fun `retry of a plain app gives a connecting Tor its time, and replaces it when it hangs`() = testScope.runTest {
        val vm = cutOffPlainApp(TorState.Connecting, mutableListOf())

        repeat(2) { vm.onRetry() }
        runCurrent()
        verify(exactly = 0) { torManager.retry() }

        advanceTimeBy(WebViewViewModel.TOR_STARTUP_TIMEOUT_MS + 1)
        assertFalse(vm.uiState.value.isRetrying)
        assertEquals(WebLoadError.SharedTorDown, vm.uiState.value.error)

        vm.onRetry()
        verify(exactly = 1) { torManager.retry() }
    }

    @Test
    fun `a retry that fails again stops the spinner and keeps the reason`() = testScope.runTest {
        val vm = cutOffPlainApp(TorState.Error("gave up"), mutableListOf())
        vm.onRetry()
        torStateFlow.value = TorState.Connecting
        runCurrent()

        torStateFlow.value = TorState.Error("gave up again")
        runCurrent()

        assertFalse(vm.uiState.value.isRetrying)
        assertEquals(WebLoadError.SharedTorDown, vm.uiState.value.error)
    }

    @Test
    fun `an ordinary failure of a plain app does not blame Tor`() = testScope.runTest {
        torStateFlow.value = TorState.Error("gave up")
        val direct = createViewModel(nonTorApp.copy(engineType = EngineType.GECKOVIEW))
        every { torManager.isSharedByAllApps } returns MutableStateFlow(false)
        runCurrent()
        direct.onError(-1, "net::ERR_CONNECTION_REFUSED")
        assertEquals(WebLoadError.CannotReach, direct.uiState.value.error)

        every { torManager.isSharedByAllApps } returns MutableStateFlow(true)
        val system = createViewModel(nonTorApp.copy(engineType = EngineType.SYSTEM_WEBVIEW))
        runCurrent()
        system.onError(-1, "net::ERR_CONNECTION_REFUSED")
        assertEquals(WebLoadError.CannotReach, system.uiState.value.error)
    }

    /** What the Activity does when it is created again for another partition. */
    private fun TestScope.moveTo(isolationId: String, old: WebViewViewModel, commands: MutableList<WebViewCommand>): WebViewViewModel {
        val store = ViewModelStore().apply { put("vm", old) }
        old.onSessionEnd()
        store.clear()
        val new = createViewModel(torApp, sessionIsolationId = isolationId)
        backgroundScope.launch { new.commands.collect { commands += it } }
        new.onAppReady(torApp)
        runCurrent()
        return new
    }

    @Test
    fun `a partition change while the app waits for Tor starts a new wait and drops the old one`() = testScope.runTest {
        torStateFlow.value = TorState.Connecting
        val old = createViewModel(torApp)
        val oldCommands = mutableListOf<WebViewCommand>()
        backgroundScope.launch { old.commands.collect { oldCommands += it } }
        old.onAppReady(torApp)
        runCurrent()

        val newCommands = mutableListOf<WebViewCommand>()
        val new = moveTo("cat_1", old, newCommands)
        verify(atLeast = 1) { torManager.release(old) }
        verify(exactly = 1) { torManager.ensureStarted(new, any()) }
        assertTrue(newCommands.isEmpty())

        torStateFlow.value = TorState.Ready
        runCurrent()
        assertTrue("The abandoned session must not load anything", oldCommands.isEmpty())
        assertEquals(listOf(WebViewCommand.LoadUrl(torApp.url)), newCommands)
        verify(exactly = 0) { torManager.release(new) }
    }

    @Test
    fun `a partition change of an open app passes the Tor gate again before anything loads`() = testScope.runTest {
        val old = loadedViewModel(mutableListOf())
        // Without a session left, the daemon is replaced.
        every { torManager.release(old) } answers { torStateFlow.value = TorState.Connecting }

        val newCommands = mutableListOf<WebViewCommand>()
        val new = moveTo("cat_1", old, newCommands)
        verify(exactly = 1) { torManager.ensureStarted(new, any()) }
        assertTrue(newCommands.isEmpty())

        torStateFlow.value = TorState.Ready
        runCurrent()
        assertEquals(listOf(WebViewCommand.LoadUrl(torApp.url)), newCommands)
        verify(exactly = 0) { torManager.release(new) }
    }

    private companion object {
        const val LINK = "https://example.onion/linked"
    }

    @Test
    fun `a blocked HTTP page is never blamed on Tor, and retry only loads it again`() = testScope.runTest {
        every { torManager.isSharedByAllApps } returns MutableStateFlow(true)
        torStateFlow.value = TorState.Error("gave up")
        val vm = createViewModel(nonTorApp.copy(engineType = EngineType.GECKOVIEW))
        val commands = mutableListOf<WebViewCommand>()
        backgroundScope.launch { vm.commands.collect { commands += it } }
        runCurrent()

        vm.onError(BrowserEngine.ERROR_HTTP_BLOCKED, "")
        assertEquals(WebLoadError.HttpBlocked, vm.uiState.value.error)

        vm.onRetry()
        runCurrent()
        verify(exactly = 0) { torManager.retry() }
        assertEquals(listOf<WebViewCommand>(WebViewCommand.Reload), commands)

        vm.onError(BrowserEngine.ERROR_HTTP_BLOCKED, "")
        assertFalse(vm.uiState.value.isRetrying)
    }

    @Test
    fun `going back from a blocked HTTP page removes the error`() = testScope.runTest {
        val vm = createViewModel(nonTorApp)
        vm.onError(BrowserEngine.ERROR_HTTP_BLOCKED, "")

        vm.onBlockedPageLeft()

        assertEquals(null, vm.uiState.value.error)
        assertTrue(vm.uiState.value.isPageLoaded)
    }
}
