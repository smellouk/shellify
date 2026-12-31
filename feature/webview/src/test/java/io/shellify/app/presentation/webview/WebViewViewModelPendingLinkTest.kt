package io.shellify.app.presentation.webview

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.coVerify
import io.mockk.verify
import io.shellify.app.core.engine.TorManager
import io.shellify.app.core.engine.TorState
import io.shellify.app.core.isolation.IsolationManager
import io.shellify.app.core.security.PasswordManager
import io.shellify.app.domain.model.LockType
import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.repository.WebAppRepository
import io.shellify.app.domain.usecase.UpdateWebAppUseCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A link opened in a saved app: what the engine is told to load, and when. */
@OptIn(ExperimentalCoroutinesApi::class)
class WebViewViewModelPendingLinkTest {

    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private val torState = MutableStateFlow<TorState>(TorState.Connecting)
    private val torManager = mockk<TorManager>(relaxed = true) {
        every { torState } returns this@WebViewViewModelPendingLinkTest.torState
    }
    private val app = WebApp(id = 1L, name = "App", url = HOME, lockType = LockType.NONE)
    private val repository = mockk<WebAppRepository>(relaxed = true) {
        coEvery { getById(1L) } returns app
        coEvery { update(any(), any()) } coAnswers {
            getById(firstArg())?.let(secondArg<(WebApp) -> WebApp>())?.also { save(it) }
        }
    }
    private val torApp = app.copy(useTor = true)

    /** What the engine was told to load, in order. */
    private val loaded = mutableListOf<String>()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `link replaces the first page only`() = scope.runTest {
        val vm = createViewModel(app)
        val activity = startActivity(vm, LINK)
        vm.onAppReady(app)
        runCurrent()
        assertEquals(listOf(LINK), loaded)

        vm.onClearData()
        runCurrent()
        assertEquals(listOf(LINK, HOME), loaded)
        activity.cancel()
    }

    @Test
    fun `link is never saved as the address of the app`() = scope.runTest {
        val vm = createViewModel(app)
        val activity = startActivity(vm, LINK)
        vm.onTranslateChanged(true)
        vm.onAppReady(app)
        runCurrent()
        vm.onAdBlockChanged(false)
        runCurrent()

        coVerify(timeout = SAVE_TIMEOUT_MS, exactly = 2) { repository.save(match { it.url == HOME }) }
        coVerify(exactly = 0) { repository.save(match { it.url != HOME }) }
        assertEquals(HOME, vm.uiState.value.app?.url)
        activity.cancel()
    }

    @Test
    fun `without a usable link the app opens at its own address`() = scope.runTest {
        listOf(null, "", "javascript:alert(1)", "file:///sdcard/a.html", "intent://x#Intent;end", "content://a/b").forEach { link ->
            loaded.clear()
            val vm = createViewModel(app)
            val activity = startActivity(vm, link)
            vm.onAppReady(app)
            runCurrent()
            assertEquals("link: $link", listOf(HOME), loaded)
            activity.cancel()
        }
    }

    @Test
    fun `nothing loads before the app is unlocked`() = scope.runTest {
        val vm = createViewModel(app.copy(lockType = LockType.SYSTEM))
        val activity = startActivity(vm, LINK)
        vm.onLinkReceived(OTHER_LINK)
        runCurrent()
        assertTrue(loaded.isEmpty())

        vm.onPasswordVerified()
        vm.onAppReady(app)
        runCurrent()
        assertEquals(listOf(OTHER_LINK), loaded)
        activity.cancel()
    }

    @Test
    fun `tor app loads the link only once Tor is ready`() = scope.runTest {
        val vm = createViewModel(torApp)
        val activity = startActivity(vm, LINK)
        vm.onAppReady(torApp)
        runCurrent()
        assertTrue(loaded.isEmpty())

        torState.value = TorState.Ready
        runCurrent()
        assertEquals(listOf(LINK), loaded)
        activity.cancel()
    }

    @Test
    fun `link arriving while Tor starts is the only page loaded`() = scope.runTest {
        val vm = createViewModel(torApp)
        val activity = startActivity(vm, link = null)
        vm.onAppReady(torApp)
        runCurrent()
        vm.onLinkReceived(LINK)
        runCurrent()
        assertTrue(loaded.isEmpty())

        torState.value = TorState.Ready
        runCurrent()
        assertEquals(listOf(LINK), loaded)
        activity.cancel()
    }

    @Test
    fun `link for an open Tor app waits when Tor has stopped meanwhile`() = scope.runTest {
        torState.value = TorState.Ready
        val vm = createViewModel(torApp)
        val activity = startActivity(vm, link = null)
        vm.onAppReady(torApp)
        runCurrent()
        torState.value = TorState.Stopped
        vm.onLinkReceived(LINK)
        runCurrent()
        assertEquals(listOf(HOME), loaded)

        torState.value = TorState.Ready
        runCurrent()
        assertEquals(listOf(HOME, LINK), loaded)
        activity.cancel()
    }

    @Test
    fun `link is kept when Tor fails to start`() = scope.runTest {
        val vm = createViewModel(torApp)
        val activity = startActivity(vm, LINK)
        vm.onAppReady(torApp)
        torState.value = TorState.Error("no network")
        runCurrent()

        assertTrue(loaded.isEmpty())
        assertEquals(LINK, vm.pendingLink)
        activity.cancel()
    }

    @Test
    fun `link survives a failed start and loads once after Retry`() = scope.runTest {
        val vm = createViewModel(torApp)
        val activity = startActivity(vm, LINK)
        vm.onAppReady(torApp)
        torState.value = TorState.Error("no network")
        runCurrent()
        vm.onTorRetry()
        torState.value = TorState.Connecting
        runCurrent()
        assertTrue(loaded.isEmpty())
        verify(exactly = 1) { torManager.retry() }

        torState.value = TorState.Ready
        runCurrent()
        assertEquals(listOf(LINK), loaded)

        // The page is open. Tor failing and coming back must not send the user back to the link.
        torState.value = TorState.Error("lost")
        runCurrent()
        vm.onTorRetry()
        torState.value = TorState.Ready
        runCurrent()
        assertEquals(listOf(LINK), loaded)
        activity.cancel()
    }

    @Test
    fun `newer link after a failed start tries Tor again and is the only page loaded`() = scope.runTest {
        val vm = createViewModel(torApp)
        val activity = startActivity(vm, LINK)
        vm.onAppReady(torApp)
        torState.value = TorState.Error("no network")
        runCurrent()
        vm.onLinkReceived(OTHER_LINK)
        runCurrent()
        assertTrue(loaded.isEmpty())
        verify(exactly = 1) { torManager.retry() }

        torState.value = TorState.Ready
        runCurrent()
        assertEquals(listOf(OTHER_LINK), loaded)
        activity.cancel()
    }

    @Test
    fun `link for an open Tor app starts Tor again when it is down`() = scope.runTest {
        torState.value = TorState.Ready
        val vm = createViewModel(torApp)
        val activity = startActivity(vm, link = null)
        vm.onAppReady(torApp)
        runCurrent()
        torState.value = TorState.Error("lost")
        runCurrent()
        vm.onLinkReceived(LINK)
        runCurrent()

        verify(exactly = 2) { torManager.ensureStarted(vm, any()) }
        assertEquals(listOf(HOME), loaded)
        torState.value = TorState.Ready
        runCurrent()
        assertEquals(listOf(HOME, LINK), loaded)
        activity.cancel()
    }

    @Test
    fun `without a TorManager a Tor app loads no link`() = scope.runTest {
        val vm = createViewModel(torApp, torManager = null)
        val activity = startActivity(vm, LINK)
        vm.onAppReady(torApp)
        runCurrent()
        vm.onLinkReceived(OTHER_LINK)
        vm.onAdBlockChanged(false)
        vm.onClearData()
        runCurrent()

        assertTrue(loaded.isEmpty())
        assertEquals(WebLoadError.TorUnavailable, vm.uiState.value.error)
        activity.cancel()
    }

    @Test
    fun `link waiting for Tor is not lost to a setting or to clearing the data`() = scope.runTest {
        val vm = createViewModel(torApp)
        val activity = startActivity(vm, LINK)
        vm.onAppReady(torApp)
        runCurrent()
        vm.onAdBlockChanged(false)
        vm.onClearData()
        runCurrent()
        assertTrue(loaded.isEmpty())

        torState.value = TorState.Ready
        runCurrent()
        assertEquals(listOf(LINK), loaded)
        activity.cancel()
    }

    @Test
    fun `Activity recreated after a failed start loads the link once after Retry`() = scope.runTest {
        val vm = createViewModel(torApp)
        val first = startActivity(vm, LINK)
        vm.onAppReady(torApp)
        torState.value = TorState.Error("no network")
        runCurrent()
        first.cancel()

        val second = startActivity(vm, vm.pendingLink)
        vm.onAppReady(torApp)
        vm.onTorRetry()
        torState.value = TorState.Ready
        runCurrent()
        assertEquals(listOf(LINK), loaded)
        second.cancel()

        val third = startActivity(vm, vm.pendingLink)
        vm.onAppReady(torApp)
        runCurrent()
        assertEquals("Like any recreation after the link was opened", listOf(LINK, HOME), loaded)
        third.cancel()
    }

    @Test
    fun `Tor becoming ready loads nothing before the recreated app is unlocked`() = scope.runTest {
        val vm = createViewModel(torApp)
        val first = startActivity(vm, LINK)
        vm.onAppReady(torApp)
        runCurrent()
        first.cancel()

        val second = startActivity(vm, vm.pendingLink)
        vm.onClearData()
        torState.value = TorState.Ready
        runCurrent()
        assertTrue(loaded.isEmpty())

        vm.onAppReady(torApp)
        runCurrent()
        assertEquals(listOf(LINK), loaded)
        second.cancel()
    }

    @Test
    fun `link for an open app loads at once`() = scope.runTest {
        val vm = createViewModel(app)
        val activity = startActivity(vm, link = null)
        vm.onAppReady(app)
        runCurrent()
        vm.onLinkReceived(LINK)
        runCurrent()

        assertEquals(listOf(HOME, LINK), loaded)
        assertNull(vm.pendingLink)
        activity.cancel()
    }

    @Test
    fun `unusable link leaves an open app where it is`() = scope.runTest {
        val vm = createViewModel(app)
        val activity = startActivity(vm, link = null)
        vm.onAppReady(app)
        runCurrent()
        vm.onLinkReceived("javascript:alert(1)")
        runCurrent()

        assertEquals(listOf(HOME), loaded)
        activity.cancel()
    }

    /** No page finish is reported here, as when the user leaves before the page has loaded. */
    @Test
    fun `returning to the foreground does not load the link again`() = scope.runTest {
        val vm = createViewModel(app)
        val foreground = startActivity(vm, LINK)
        vm.onAppReady(app)
        runCurrent()
        foreground.cancel()

        val again = launchCollector(vm)
        runCurrent()
        assertEquals(listOf(LINK), loaded)
        again.cancel()
    }

    @Test
    fun `link received in the background loads on return`() = scope.runTest {
        val vm = createViewModel(app)
        val foreground = startActivity(vm, link = null)
        vm.onAppReady(app)
        runCurrent()
        foreground.cancel()
        vm.onLinkReceived(LINK)
        runCurrent()
        assertEquals("Still waiting, so saved state must keep it", LINK, vm.pendingLink)

        val again = launchCollector(vm)
        runCurrent()
        assertEquals(listOf(HOME, LINK), loaded)
        again.cancel()
    }

    @Test
    fun `recreated Activity does not load an opened link again`() = scope.runTest {
        val vm = createViewModel(app)
        val first = startActivity(vm, LINK)
        vm.onAppReady(app)
        runCurrent()
        first.cancel()

        val second = startActivity(vm, vm.pendingLink)
        vm.onAppReady(app)
        runCurrent()
        assertEquals(listOf(LINK, HOME), loaded)
        second.cancel()
    }

    @Test
    fun `recreated Activity loads a waiting link once`() = scope.runTest {
        val vm = createViewModel(app)
        vm.onEngineCreated(LINK)
        vm.onAppReady(app)
        runCurrent()

        val second = startActivity(vm, vm.pendingLink)
        runCurrent()
        assertTrue("The new engine is not ready yet", loaded.isEmpty())
        vm.onAppReady(app)
        runCurrent()
        assertEquals(listOf(LINK), loaded)
        second.cancel()
    }

    @Test
    fun `Activity recreated while Tor starts loads the link once`() = scope.runTest {
        val vm = createViewModel(torApp)
        val first = startActivity(vm, LINK)
        vm.onAppReady(torApp)
        runCurrent()
        first.cancel()

        val second = startActivity(vm, vm.pendingLink)
        vm.onAppReady(torApp)
        torState.value = TorState.Ready
        runCurrent()
        assertEquals(listOf(LINK), loaded)
        second.cancel()
    }

    // ── The address of the app is changed while it is open ────────────────────────

    @Test
    fun `a changed address is loaded once and used from then on`() = scope.runTest {
        val vm = createViewModel(app)
        val activity = startActivity(vm, LINK)
        vm.onAppReady(app)
        runCurrent()
        assertTrue(vm.onAddressRead(NEW_HOME))
        assertFalse(vm.onAddressRead(NEW_HOME))
        runCurrent()
        assertEquals(listOf(LINK, NEW_HOME), loaded)
        assertNull("The link is no longer what the app shows", vm.linkForNextSession)
        coVerify(exactly = 0) { repository.save(any()) }

        vm.onClearData()
        runCurrent()
        assertEquals(listOf(LINK, NEW_HOME, NEW_HOME), loaded)
        activity.cancel()
    }

    @Test
    fun `an unchanged or unusable address loads nothing`() = scope.runTest {
        val vm = createViewModel(app)
        val activity = startActivity(vm, link = null)
        vm.onAppReady(app)
        runCurrent()
        listOf(HOME, "", "https://", "javascript:alert(1)").forEach { assertFalse(it, vm.onAddressRead(it)) }
        runCurrent()
        assertEquals(listOf(HOME), loaded)
        activity.cancel()
    }

    @Test
    fun `an address changed while the app is locked is its first page`() = scope.runTest {
        val vm = createViewModel(app.copy(lockType = LockType.SYSTEM))
        val activity = startActivity(vm, link = null)
        assertFalse(vm.onAddressRead(NEW_HOME))
        runCurrent()
        assertTrue(loaded.isEmpty())

        vm.onAppReady(app)
        runCurrent()
        assertEquals(listOf(NEW_HOME), loaded)
        activity.cancel()
    }

    @Test
    fun `a waiting link goes before a changed address`() = scope.runTest {
        val vm = createViewModel(app)
        val before = startActivity(vm, link = null)
        vm.onAppReady(app)
        runCurrent()
        before.cancel()
        vm.onLinkReceived(LINK)
        assertFalse(vm.onAddressRead(NEW_HOME))
        val after = launchCollector(vm)
        runCurrent()
        assertEquals(listOf(HOME, LINK), loaded)
        after.cancel()
    }

    @Test
    fun `a changed address of a Tor app waits for Tor`() = scope.runTest {
        torState.value = TorState.Ready
        val vm = createViewModel(torApp)
        val activity = startActivity(vm, link = null)
        vm.onAppReady(torApp)
        runCurrent()
        torState.value = TorState.Stopped
        assertTrue(vm.onAddressRead(NEW_HOME))
        runCurrent()
        assertEquals(listOf(HOME), loaded)

        torState.value = TorState.Ready
        runCurrent()
        assertEquals(listOf(HOME, NEW_HOME), loaded)
        activity.cancel()
    }

    @Test
    fun `a recreated Activity opens the address it has read`() = scope.runTest {
        val vm = createViewModel(app)
        val first = startActivity(vm, link = null)
        vm.onAppReady(app)
        runCurrent()
        first.cancel()

        val second = startActivity(vm, link = null)
        vm.onAppReady(app.copy(url = NEW_HOME))
        assertFalse(vm.onAddressRead(NEW_HOME))
        runCurrent()
        assertEquals(listOf(HOME, NEW_HOME), loaded)
        second.cancel()
    }

    @Test
    fun `a changed address does not load in a partition the app has left`() = scope.runTest {
        val vm = createViewModel(app)
        val activity = startActivity(vm, link = null)
        vm.onAppReady(app)
        runCurrent()
        vm.onPartitionLeft()
        assertFalse(vm.onAddressRead(NEW_HOME))
        runCurrent()
        assertEquals(listOf(HOME), loaded)
        activity.cancel()
    }

    // ── The app moves to another partition ───────────────────────────────────────

    @Test
    fun `next session takes over an opened link`() = scope.runTest {
        val vm = createViewModel(app)
        val activity = startActivity(vm, LINK)
        vm.onAppReady(app)
        runCurrent()
        assertNull(vm.pendingLink)
        assertEquals(LINK, vm.linkForNextSession)

        vm.onClearData()
        runCurrent()
        assertNull("The app is back at its own address", vm.linkForNextSession)
        activity.cancel()
    }

    @Test
    fun `next session prefers a waiting link to the opened one`() = scope.runTest {
        val vm = createViewModel(app)
        val foreground = startActivity(vm, LINK)
        vm.onAppReady(app)
        runCurrent()
        foreground.cancel()
        vm.onPartitionLeft()
        vm.onLinkReceived(OTHER_LINK)

        assertEquals(OTHER_LINK, vm.linkForNextSession)
    }

    @Test
    fun `link opened in incognito does not reach the normal session`() = scope.runTest {
        val incognitoApp = app.copy(alwaysIncognito = true)
        val incognito = createViewModel(incognitoApp)
        val before = startActivity(incognito, LINK)
        incognito.onAppReady(incognitoApp)
        runCurrent()
        assertEquals(listOf(LINK), loaded)
        incognito.onPartitionLeft()
        before.cancel()

        val normal = createViewModel(app)
        val after = startActivity(normal, incognito.linkForNextSession)
        normal.onAppReady(app)
        runCurrent()
        assertEquals(listOf(LINK, HOME), loaded)
        after.cancel()
    }

    @Test
    fun `link opened through Tor does not reach the session without Tor`() = scope.runTest {
        val vm = createViewModel(torApp)
        torState.value = TorState.Ready
        val activity = startActivity(vm, LINK)
        vm.onAppReady(torApp)
        runCurrent()
        assertEquals(listOf(LINK), loaded)
        vm.onPartitionLeft()

        assertNull(vm.linkForNextSession)
        activity.cancel()
    }

    @Test
    fun `link still waiting in incognito opens in the normal session`() = scope.runTest {
        val incognito = createViewModel(app.copy(alwaysIncognito = true, lockType = LockType.SYSTEM))
        val before = startActivity(incognito, LINK)
        incognito.onPartitionLeft()
        before.cancel()

        val normal = createViewModel(app)
        val after = startActivity(normal, incognito.linkForNextSession)
        normal.onAppReady(app)
        runCurrent()
        assertEquals(listOf(LINK), loaded)
        after.cancel()
    }

    @Test
    fun `nothing loads in a partition the app has left`() = scope.runTest {
        val vm = createViewModel(app)
        val foreground = startActivity(vm, link = null)
        vm.onAppReady(app)
        runCurrent()
        foreground.cancel()
        vm.onLinkReceived(LINK)
        runCurrent()

        vm.onPartitionLeft()
        val again = launchCollector(vm)
        vm.onLinkReceived(OTHER_LINK)
        vm.onAppReady(app)
        runCurrent()
        assertEquals(listOf(HOME), loaded)
        assertEquals("Saved state must keep it", OTHER_LINK, vm.pendingLink)
        again.cancel()
    }

    @Test
    fun `link waiting for Tor does not load in a partition the app has left`() = scope.runTest {
        val vm = createViewModel(torApp)
        val activity = startActivity(vm, LINK)
        vm.onAppReady(torApp)
        runCurrent()
        vm.onPartitionLeft()
        torState.value = TorState.Ready
        runCurrent()

        assertTrue(loaded.isEmpty())
        assertEquals(LINK, vm.linkForNextSession)
        activity.cancel()
    }

    @Test
    fun `Retry after a failed start loads nothing in a partition the app has left`() = scope.runTest {
        val vm = createViewModel(torApp)
        val activity = startActivity(vm, LINK)
        vm.onAppReady(torApp)
        torState.value = TorState.Error("no network")
        runCurrent()
        vm.onPartitionLeft()
        vm.onTorRetry()
        torState.value = TorState.Ready
        runCurrent()

        assertTrue(loaded.isEmpty())
        assertEquals(LINK, vm.linkForNextSession)
        activity.cancel()
    }

    @Test
    fun `app that returns to its partition before the restart opens the link again once`() = scope.runTest {
        val vm = createViewModel(app)
        val first = startActivity(vm, LINK)
        vm.onAppReady(app)
        runCurrent()
        vm.onPartitionLeft()
        first.cancel()

        val second = startActivity(vm, vm.pendingLink)
        vm.onAppReady(app)
        runCurrent()
        assertEquals(listOf(LINK, LINK), loaded)
        second.cancel()

        val third = startActivity(vm, vm.pendingLink)
        vm.onAppReady(app)
        runCurrent()
        assertEquals(listOf(LINK, LINK, HOME), loaded)
        third.cancel()
    }

    private fun createViewModel(app: WebApp, torManager: TorManager? = this.torManager) = WebViewViewModel(
        initialApp = app,
        isolationManager = mockk<IsolationManager>(relaxed = true),
        updateWebApp = UpdateWebAppUseCase(repository),
        passwordManager = mockk<PasswordManager>(relaxed = true) {
            every { passwordHash } returns MutableStateFlow(null)
        },
        torManager = torManager,
    )

    private fun CoroutineScope.startActivity(vm: WebViewViewModel, link: String?): Job {
        vm.onEngineCreated(link)
        return launchCollector(vm)
    }

    /** Handles commands the way WebViewActivity does while it is started. */
    private fun CoroutineScope.launchCollector(vm: WebViewViewModel): Job = launch {
        vm.commands.collect { command ->
            if (command is WebViewCommand.LoadUrl) {
                loaded += command.url
                vm.onLoadHandled(command)
            }
        }
    }

    private companion object {
        const val HOME = "https://example.com/"
        const val NEW_HOME = "https://new.example.com/"
        const val LINK = "https://example.com/article?id=7#part"
        const val OTHER_LINK = "https://example.com/other"
        const val SAVE_TIMEOUT_MS = 2_000L
    }
}
