package io.shellify.app.presentation.webview

import io.mockk.coEvery
import io.mockk.every
import io.mockk.coVerify
import io.mockk.verify
import io.mockk.mockk
import io.shellify.app.core.clientcert.ClientCertificateManager
import io.shellify.app.core.isolation.IsolationManager
import io.shellify.app.core.security.PasswordManager
import io.shellify.app.domain.model.LockType
import io.shellify.app.domain.model.SessionPartition
import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.repository.WebAppRepository
import io.shellify.app.domain.usecase.UpdateWebAppUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WebViewViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val isolationManager = mockk<IsolationManager>(relaxed = true)
    private val repository = mockk<WebAppRepository>(relaxed = true)
    private val passwordManager = mockk<PasswordManager>(relaxed = true)

    private val clientCertificates = mockk<ClientCertificateManager>(relaxed = true)

    private val app = WebApp(id = 1L, name = "Test", url = "https://test.com", lockType = LockType.NONE)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { passwordManager.passwordHash } returns MutableStateFlow(null)
        every { passwordManager.wipeOnFailedAttempts } returns MutableStateFlow(false)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun newVm(initialApp: WebApp = app) = WebViewViewModel(
        initialApp = initialApp,
        isolationManager = isolationManager,
        updateWebApp = UpdateWebAppUseCase(repository),
        passwordManager = passwordManager,
        clientCertificates = clientCertificates,
    )

    @Test
    fun `clearing the data also forgets the client certificates of the session`() {
        val vm = newVm()
        vm.onClearData()
        coVerify(exactly = 1) { clientCertificates.clear(vm.certificateSession) }
    }

    // ── isPageLoaded ──────────────────────────────────────────────────────────

    @Test
    fun `initial state has isPageLoaded false`() {
        val vm = newVm()
        assertFalse(vm.uiState.value.isPageLoaded)
    }

    @Test
    fun `onPageFinished sets isPageLoaded true`() {
        val vm = newVm()
        vm.onPageFinished("https://test.com")
        assertTrue(vm.uiState.value.isPageLoaded)
    }

    @Test
    fun `onError sets isPageLoaded true`() {
        val vm = newVm()
        vm.onError(-2, "net::ERR_INTERNET_DISCONNECTED")
        assertTrue(vm.uiState.value.isPageLoaded)
    }

    @Test
    fun `onSslError sets isPageLoaded true`() {
        val vm = newVm()
        vm.onSslError("SSL handshake failed")
        assertTrue(vm.uiState.value.isPageLoaded)
    }

    @Test
    fun `onPageStarted resets isPageLoaded to false after a finished load`() {
        val vm = newVm()
        vm.onPageFinished("https://test.com")
        assertTrue(vm.uiState.value.isPageLoaded)
        vm.onPageStarted("https://test.com/page2")
        assertFalse(vm.uiState.value.isPageLoaded)
    }

    // ── onPageFinished side-effects ───────────────────────────────────────────

    @Test
    fun `onPageFinished clears error when load did not fail`() {
        val vm = newVm()
        vm.onPageFinished("https://test.com")
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `onPageFinished clears isRetrying`() {
        val vm = newVm()
        vm.onRetry()
        vm.onPageFinished("https://test.com")
        assertFalse(vm.uiState.value.isRetrying)
    }

    @Test
    fun `onPageFinished preserves error set by onError`() {
        val vm = newVm()
        vm.onError(-2, "net::ERR_INTERNET_DISCONNECTED")
        vm.onPageFinished(null)
        assertNotNull(vm.uiState.value.error)
    }

    // ── onRetry ───────────────────────────────────────────────────────────────

    @Test
    fun `onRetry sets isRetrying true and emits Reload command`() = runTest {
        val vm = newVm()
        vm.onRetry()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isRetrying)
        assertEquals(WebViewCommand.Reload, vm.commands.replayCache.last())
    }

    // ── settings toggles ──────────────────────────────────────────────────────

    @Test
    fun `onAdBlockChanged updates app and emits LoadUrl command`() = runTest {
        val vm = newVm()
        advanceUntilIdle()
        vm.onAdBlockChanged(false)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.app?.adBlockEnabled ?: true)
        val cmd = vm.commands.replayCache.last()
        assertTrue(cmd is WebViewCommand.LoadUrl)
    }

    @Test
    fun `onTranslateChanged updates translateEnabled`() {
        val vm = newVm()
        vm.onTranslateChanged(true)
        assertTrue(vm.uiState.value.app?.translateEnabled ?: false)
    }

    @Test
    fun `onFullscreenChanged updates isFullscreen`() {
        val vm = newVm()
        vm.onFullscreenChanged(true)
        assertTrue(vm.uiState.value.app?.isFullscreen ?: false)
    }

    @Test
    fun `onLockChanged true sets lockType PASSWORD`() {
        val vm = newVm()
        vm.onLockChanged(true)
        assertEquals(LockType.PASSWORD, vm.uiState.value.app?.lockType)
    }

    @Test
    fun `onLockChanged false sets lockType NONE`() {
        val vm = newVm()
        vm.onLockChanged(false)
        assertEquals(LockType.NONE, vm.uiState.value.app?.lockType)
    }

    // ── reading mode ──────────────────────────────────────────────────────────

    @Test
    fun `toggleReadingMode activates reading mode and emits LoadReadingMode command`() = runTest {
        val vm = newVm()
        vm.toggleReadingMode()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isReadingModeActive)
        assertEquals(WebViewCommand.LoadReadingMode, vm.commands.replayCache.last())
    }

    @Test
    fun `toggleReadingMode deactivates reading mode and emits Reload command`() = runTest {
        val vm = newVm()
        vm.toggleReadingMode()
        advanceUntilIdle()
        vm.toggleReadingMode()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isReadingModeActive)
        assertEquals(WebViewCommand.Reload, vm.commands.replayCache.last())
    }

    // ── returning to the app ──────────────────────────────────────────────────

    @Test
    fun `a reload that is still loading is not repeated on return`() = runTest(dispatcher) {
        val vm = newVm()
        val firstVisit = visit(vm)
        vm.onRetry()
        assertEquals(listOf(WebViewCommand.Reload), firstVisit.leave())
        assertEquals(emptyList<WebViewCommand>(), visit(vm).leave())
        assertEquals(emptyList<WebViewCommand>(), visit(vm).leave())
    }

    @Test
    fun `leaving reading mode does not reload again on return`() = runTest(dispatcher) {
        val vm = newVm()
        val firstVisit = visit(vm)
        vm.toggleReadingMode()
        vm.toggleReadingMode()
        assertEquals(listOf(WebViewCommand.LoadReadingMode, WebViewCommand.Reload), firstVisit.leave())
        assertEquals(emptyList<WebViewCommand>(), visit(vm).leave())
    }

    @Test
    fun `reading mode is not applied again on return`() = runTest(dispatcher) {
        val vm = newVm()
        val firstVisit = visit(vm)
        vm.toggleReadingMode()
        assertEquals(listOf(WebViewCommand.LoadReadingMode), firstVisit.leave())
        assertEquals(emptyList<WebViewCommand>(), visit(vm).leave())
    }

    @Test
    fun `a reload asked for in the background runs once on return`() = runTest(dispatcher) {
        val vm = newVm()
        vm.onRetry()
        assertFalse("It already brings the new user agent", vm.onUserAgentChanged())
        assertEquals(listOf(WebViewCommand.Reload), visit(vm).leave())
        assertEquals(emptyList<WebViewCommand>(), visit(vm).leave())
        assertTrue("Nothing is waiting any more", vm.onUserAgentChanged())
    }

    @Test
    fun `a reload skipped for a left partition does not run in the next session`() = runTest(dispatcher) {
        val vm = newVm()
        vm.onPartitionLeft()
        vm.onRetry()
        assertEquals(emptyList<WebViewCommand>(), visit(vm).leave())
        vm.onEngineCreated(null)
        assertEquals(emptyList<WebViewCommand>(), visit(vm).leave())
    }

    @Test
    fun `a link that waits in the background survives the end of the old page's load`() = runTest(dispatcher) {
        val vm = newVm()
        val firstVisit = visit(vm)
        vm.onAppReady(app)
        assertEquals(listOf(WebViewCommand.LoadUrl(app.url)), firstVisit.leave())

        vm.onLinkReceived("https://test.com/linked")
        vm.onPageFinished(app.url)

        assertEquals(listOf(WebViewCommand.LoadUrl("https://test.com/linked")), visit(vm).leave())
        assertEquals(emptyList<WebViewCommand>(), visit(vm).leave())
    }

    @Test
    fun `a reload that waits in the background survives the end of the old page's load`() = runTest(dispatcher) {
        val vm = newVm()
        vm.onRetry()
        vm.onPageFinished(app.url)

        assertEquals(listOf(WebViewCommand.Reload), visit(vm).leave())
        assertEquals(emptyList<WebViewCommand>(), visit(vm).leave())
    }

    /** Collects the commands as the Activity does while it is visible. No page load ever finishes here. */
    private fun TestScope.visit(vm: WebViewViewModel): Visit {
        val handled = mutableListOf<WebViewCommand>()
        val job = backgroundScope.launch(dispatcher) {
            vm.commands.collect { command ->
                if (vm.isPartitionLeft) return@collect
                handled += command
                if (command is WebViewCommand.LoadUrl) vm.onLoadHandled(command) else vm.onPageCommandHandled(command)
            }
        }
        return Visit(job, handled)
    }

    private class Visit(private val job: Job, private val handled: List<WebViewCommand>) {
        fun leave(): List<WebViewCommand> {
            job.cancel()
            return handled
        }
    }

    @Test
    fun `onPageStarted resets isReadingModeActive to false`() = runTest {
        val vm = newVm()
        vm.toggleReadingMode()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isReadingModeActive)
        vm.onPageStarted("https://example.com")
        assertFalse(vm.uiState.value.isReadingModeActive)
    }

    // ── auth ──────────────────────────────────────────────────────────────────

    @Test
    fun `onPasswordVerified sets authState Authenticated`() = runTest {
        val vm = newVm()
        advanceUntilIdle()
        vm.onPasswordVerified()
        assertEquals(AuthState.Authenticated, vm.uiState.value.authState)
    }

    @Test
    fun `recordFailedAttempt increments failedAttempts`() = runTest {
        val lockedApp = app.copy(lockType = LockType.PASSWORD)
        every { passwordManager.passwordHash } returns MutableStateFlow("hash")
        coEvery { passwordManager.getFailedAttempts(any()) } returns 0
        val vm = newVm(lockedApp)
        advanceUntilIdle()
        vm.recordFailedAttempt()
        val state = vm.uiState.value.authState
        assertTrue(state is AuthState.PasswordRequired)
        assertEquals(1, (state as AuthState.PasswordRequired).failedAttempts)
    }

    // ── isolation partition ───────────────────────────────────────────────────

    @Test
    fun `saving an app that runs in a shared space keeps its private isolation id`() = runTest {
        coEvery { repository.update(1L, any()) } coAnswers {
            secondArg<(WebApp) -> WebApp>()(app.copy(isolationId = "private")).also { repository.save(it) }
        }
        val vm = newSharedVm()
        vm.onAdBlockChanged(true)
        coVerify(timeout = 2_000) { repository.save(match { it.isolationId == "private" }) }
        coVerify(exactly = 0) { repository.save(match { it.isolationId != "private" }) }
    }

    @Test
    fun `session end flushes the partition the session ran in`() {
        newSharedVm().onSessionEnd()
        verify(exactly = 1) { isolationManager.onSessionEnd("cat_1", any()) }
    }

    @Test
    fun `clearing data clears the shared and the private partition`() = runTest {
        newSharedVm().onClearData()
        advanceUntilIdle()
        coVerify(exactly = 1) { isolationManager.clearData("cat_1") }
        coVerify(exactly = 1) { isolationManager.clearData("private") }
    }

    @Test
    fun `an incognito session is discarded and never flushed`() {
        val vm = newSharedVm(app.copy(isolationId = "private", alwaysIncognito = true), sessionIsolationId = "ephemeral")
        vm.flushSession()
        vm.onSessionEnd()
        verify(exactly = 1) { isolationManager.discardSession("ephemeral") }
        verify(exactly = 0) { isolationManager.flush(any()) }
        verify(exactly = 0) { isolationManager.onSessionEnd(any(), any()) }
    }

    @Test
    fun `a session has left its partition when the app resolves to another one`() {
        val vm = newSharedVm()
        assertFalse(vm.hasLeftPartition(SessionPartition("cat_1", isIncognito = false, useTor = false)))
        assertTrue(vm.hasLeftPartition(SessionPartition("private", isIncognito = false, useTor = false)))
        assertTrue(vm.hasLeftPartition(SessionPartition("cat_2", isIncognito = false, useTor = false)))
        assertTrue(vm.hasLeftPartition(SessionPartition("private", isIncognito = true, useTor = false)))
    }

    @Test
    fun `an incognito session only leaves its partition when incognito is switched off`() {
        val vm = newSharedVm(app.copy(isolationId = "private", alwaysIncognito = true), sessionIsolationId = "ephemeral")
        assertFalse(vm.hasLeftPartition(SessionPartition("private", isIncognito = true, useTor = false)))
        assertTrue(vm.hasLeftPartition(SessionPartition("private", isIncognito = false, useTor = false)))
    }

    @Test
    fun `a session leaves its partition when Tor is switched on or off, incognito or not`() {
        listOf(false, true).forEach { incognito ->
            listOf(false, true).forEach { tor ->
                val vm = newSharedVm(
                    app.copy(isolationId = "private", alwaysIncognito = incognito, useTor = tor),
                    sessionIsolationId = if (incognito) "ephemeral" else "private",
                )
                assertFalse(vm.hasLeftPartition(SessionPartition("private", incognito, useTor = tor)))
                assertTrue(vm.hasLeftPartition(SessionPartition("private", incognito, useTor = !tor)))
            }
        }
    }

    private fun newSharedVm(
        initialApp: WebApp = app.copy(isolationId = "private"),
        sessionIsolationId: String = "cat_1",
    ) = WebViewViewModel(
        initialApp = initialApp,
        isolationManager = isolationManager,
        updateWebApp = UpdateWebAppUseCase(repository),
        passwordManager = passwordManager,
        sessionIsolationId = sessionIsolationId,
    )
}
