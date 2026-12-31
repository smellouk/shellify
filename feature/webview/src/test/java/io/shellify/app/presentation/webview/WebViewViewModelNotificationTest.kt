package io.shellify.app.presentation.webview

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.shellify.app.core.isolation.IsolationManager
import io.shellify.app.core.security.PasswordManager
import io.shellify.app.domain.model.NotificationPermission
import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.repository.WebAppRepository
import io.shellify.app.domain.usecase.UpdateWebAppUseCase
import io.shellify.app.presentation.webview.PwaNotificationDispatcher.DispatchResult
import io.shellify.app.presentation.webview.WebViewViewModel.PermissionDialogState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WebViewViewModelNotificationTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val isolationManager = mockk<IsolationManager>(relaxed = true)
    private val repository = mockk<WebAppRepository>(relaxed = true)
    private val passwordManager = mockk<PasswordManager>(relaxed = true)
    private val dispatcher = mockk<PwaNotificationDispatcher>(relaxed = true)

    private val grantedApp = WebApp(
        id = 1L, name = "TestApp", url = "https://test.com",
        notificationPermission = NotificationPermission.GRANTED,
    )
    private val deniedApp = grantedApp.copy(notificationPermission = NotificationPermission.DENIED)
    private val notAskedApp = grantedApp.copy(notificationPermission = NotificationPermission.NOT_ASKED)

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        coEvery { repository.getById(1L) } returns notAskedApp
        coEvery { repository.update(any(), any()) } coAnswers {
            repository.getById(firstArg())?.let(secondArg<(WebApp) -> WebApp>())?.also { repository.save(it) }
        }
        every { passwordManager.passwordHash } returns MutableStateFlow(null)
        every { passwordManager.wipeOnFailedAttempts } returns MutableStateFlow(false)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun vmWith(app: WebApp) = WebViewViewModel(
        initialApp = app,
        isolationManager = isolationManager,
        updateWebApp = UpdateWebAppUseCase(repository),
        passwordManager = passwordManager,
        notificationDispatcher = dispatcher,
    )

    @Test
    fun `onNotificationPermissionRequested when granted invokes callback true immediately`() = runTest {
        val vm = vmWith(grantedApp)
        var callbackResult: Boolean? = null

        vm.onNotificationPermissionRequested { granted -> callbackResult = granted }

        assertEquals(true, callbackResult)
        assertTrue(vm.permissionDialog.value is PermissionDialogState.Hidden)
    }

    @Test
    fun `onNotificationPermissionRequested when denied invokes callback false immediately`() = runTest {
        val vm = vmWith(deniedApp)
        var callbackResult: Boolean? = null

        vm.onNotificationPermissionRequested { granted -> callbackResult = granted }

        assertEquals(false, callbackResult)
        assertTrue(vm.permissionDialog.value is PermissionDialogState.Hidden)
    }

    @Test
    fun `notification settings changed while the app is open apply at once and leave the rest`() = runTest {
        val vm = vmWith(deniedApp)

        vm.onNotificationSettingsRead(grantedApp.copy(name = "Renamed", dndStartHour = 22, dndEndHour = 7))

        var callbackResult: Boolean? = null
        vm.onNotificationPermissionRequested { granted -> callbackResult = granted }
        assertEquals(true, callbackResult)
        assertEquals(grantedApp.copy(dndStartHour = 22, dndEndHour = 7), vm.uiState.value.app)
        coVerify(exactly = 0) { repository.save(any()) }
    }

    @Test
    fun `a question answered in the settings closes and is not saved again`() = runTest {
        val vm = vmWith(notAskedApp)
        var callbackResult: Boolean? = null
        vm.onNotificationPermissionRequested { granted -> callbackResult = granted }

        vm.onNotificationSettingsRead(notAskedApp.copy(dndStartHour = 22))
        assertTrue(vm.permissionDialog.value is PermissionDialogState.Shown)
        assertEquals(null, callbackResult)

        vm.onNotificationSettingsRead(grantedApp)
        assertTrue(vm.permissionDialog.value is PermissionDialogState.Hidden)
        assertEquals(true, callbackResult)
        coVerify(exactly = 0) { repository.save(any()) }
    }

    @Test
    fun `onNotificationPermissionRequested when not asked shows dialog`() = runTest {
        val vm = vmWith(notAskedApp)
        var callbackInvoked = false

        vm.onNotificationPermissionRequested { callbackInvoked = true }

        assertFalse(callbackInvoked)
        val state = vm.permissionDialog.value
        assertTrue(state is PermissionDialogState.Shown)
        assertEquals("TestApp", (state as PermissionDialogState.Shown).appName)
    }

    @Test
    fun `onPermissionDialogResult true persists granted and invokes pending callback`() = runTest {
        val vm = vmWith(notAskedApp)
        var callbackResult: Boolean? = null
        vm.onNotificationPermissionRequested { granted -> callbackResult = granted }

        vm.onPermissionDialogResult(true)
        advanceUntilIdle()

        assertEquals(true, callbackResult)
        coVerify(timeout = SAVE_TIMEOUT_MS) { repository.save(match { it.notificationPermission == NotificationPermission.GRANTED }) }
        assertTrue(vm.permissionDialog.value is PermissionDialogState.Hidden)
    }

    @Test
    fun `onPermissionDialogResult false persists denied and invokes pending callback`() = runTest {
        val vm = vmWith(notAskedApp)
        var callbackResult: Boolean? = null
        vm.onNotificationPermissionRequested { granted -> callbackResult = granted }

        vm.onPermissionDialogResult(false)
        advanceUntilIdle()

        assertEquals(false, callbackResult)
        coVerify(timeout = SAVE_TIMEOUT_MS) { repository.save(match { it.notificationPermission == NotificationPermission.DENIED }) }
        assertTrue(vm.permissionDialog.value is PermissionDialogState.Hidden)
    }

    @Test
    fun `onNotificationReceived calls dispatcher`() = runTest {
        val vm = vmWith(grantedApp)
        coEvery { dispatcher.dispatch(any(), any(), any(), any(), any()) } returns DispatchResult.Posted("web:1:x")

        vm.onNotificationReceived("Title", "Body", null, null)
        advanceUntilIdle()

        coVerify { dispatcher.dispatch(grantedApp, "Title", "Body", null, null) }
    }

    @Test
    fun `onNotificationReceived dropped NotAsked shows permission dialog`() = runTest {
        val vm = vmWith(notAskedApp)
        coEvery { dispatcher.dispatch(any(), any(), any(), any(), any()) } returns DispatchResult.Dropped.NotAsked

        vm.onNotificationReceived("Title", "Body", null, null)
        advanceUntilIdle()

        val state = vm.permissionDialog.value
        assertTrue("dialog must be shown when dispatch returns NotAsked", state is PermissionDialogState.Shown)
    }

    @Test
    fun `onNotificationClosed closes the notification of this app`() = runTest {
        val vm = vmWith(grantedApp)

        vm.onNotificationClosed("chat")
        advanceUntilIdle()

        coVerify(exactly = 1) { dispatcher.close(1L, "chat") }
    }

    @Test
    fun `notification waiting for permission is shown once it is granted`() = runTest {
        val vm = vmWith(notAskedApp)
        coEvery { dispatcher.dispatch(any(), any(), any(), any(), any()) } returns DispatchResult.Dropped.NotAsked
        vm.onNotificationReceived("Title", null, null, "chat")

        vm.onNotificationClosed("another")
        vm.onPermissionDialogResult(true)
        advanceUntilIdle()

        coVerify(exactly = 2) { dispatcher.dispatch(any(), "Title", null, null, "chat") }
    }

    @Test
    fun `notification closed while waiting for permission is not shown`() = runTest {
        val vm = vmWith(notAskedApp)
        coEvery { dispatcher.dispatch(any(), any(), any(), any(), any()) } returns DispatchResult.Dropped.NotAsked
        vm.onNotificationReceived("Title", null, null, "chat")

        vm.onNotificationClosed("chat")
        vm.onPermissionDialogResult(true)
        advanceUntilIdle()

        coVerify(exactly = 1) { dispatcher.dispatch(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `onPermissionDialogResult with no dialog showing is a no-op`() = runTest {
        val vm = vmWith(notAskedApp)

        // Dialog was never shown: onPermissionDialogResult must be a no-op.
        vm.onPermissionDialogResult(true)
        advanceUntilIdle()

        assertEquals(NotificationPermission.NOT_ASKED, vm.uiState.value.app?.notificationPermission)
        coVerify(exactly = 0) { repository.save(any()) }
    }

    @Test
    fun `second onPermissionDialogResult call is a no-op after first handles the result`() = runTest {
        val vm = vmWith(notAskedApp)
        val results = mutableListOf<Boolean>()
        vm.onNotificationPermissionRequested { granted -> results += granted }

        vm.onPermissionDialogResult(true)
        advanceUntilIdle()
        // Simulate onDismissRequest firing after the confirm button (Material3 behaviour)
        vm.onPermissionDialogResult(false)
        advanceUntilIdle()

        assertEquals(1, results.size)
        assertEquals(true, results[0])
        // State from the first (granted) call must not be overwritten by the second (denied)
        assertEquals(NotificationPermission.GRANTED, vm.uiState.value.app?.notificationPermission)
    }

    private companion object {
        // The save runs on the real Dispatchers.IO, which advanceUntilIdle() does not wait for.
        const val SAVE_TIMEOUT_MS = 5_000L
    }
}
