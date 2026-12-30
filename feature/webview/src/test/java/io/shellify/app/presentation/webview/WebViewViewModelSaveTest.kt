package io.shellify.app.presentation.webview

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.shellify.app.core.isolation.IsolationManager
import io.shellify.app.core.security.PasswordManager
import io.shellify.app.domain.model.LockType
import io.shellify.app.domain.model.NotificationPermission
import io.shellify.app.domain.model.UserAgentMode
import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.repository.WebAppRepository
import io.shellify.app.domain.usecase.UpdateWebAppUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** Changing one setting from the open web app must not undo what was saved elsewhere since it was opened. */
@OptIn(ExperimentalCoroutinesApi::class)
class WebViewViewModelSaveTest {

    private val isolationManager = mockk<IsolationManager>(relaxed = true)
    private val opened = WebApp(id = 1L, name = "Test", url = "https://test.com")

    // What the settings screens have saved while the app was open.
    private val newer = opened.copy(name = "Renamed", uaMode = UserAgentMode.CHROME_DESKTOP, categoryId = 7L, lockType = LockType.SYSTEM)
    private val repository = FakeRepository(newer)

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `ad block keeps newer settings`() {
        newVm().onAdBlockChanged(false)
        assertStored(newer.copy(adBlockEnabled = false))
    }

    @Test
    fun `translate keeps newer settings`() {
        newVm().onTranslateChanged(true)
        assertStored(newer.copy(translateEnabled = true))
    }

    @Test
    fun `fullscreen keeps newer settings`() {
        newVm().onFullscreenChanged(true)
        assertStored(newer.copy(isFullscreen = true))
    }

    @Test
    fun `lock keeps newer settings`() {
        newVm().onLockChanged(true)
        assertStored(newer.copy(lockType = LockType.PASSWORD))
    }

    @Test
    fun `notification permission keeps newer settings`() {
        val vm = newVm()
        vm.onNotificationPermissionRequested { }
        vm.onPermissionDialogResult(true)
        assertStored(newer.copy(notificationPermission = NotificationPermission.GRANTED))
    }

    @Test
    fun `wipe and unlock keeps newer settings and saves between clearing and closing`() {
        val steps = repository.steps
        coEvery { isolationManager.clearData(any()) } answers { steps.value += "clear" }
        val vm = newVm()

        vm.onWipeAndUnlock()
        vm.awaitFinish()

        assertEquals(listOf("clear", "save"), steps.value)
        assertStored(newer.copy(lockType = LockType.NONE))
    }

    @Test
    fun `a toggle does not bring newer settings into the running page`() {
        val vm = newVm()
        vm.onFullscreenChanged(true)
        assertStored(newer.copy(isFullscreen = true))
        assertEquals(opened.copy(isFullscreen = true), vm.uiState.value.app)
    }

    @Test
    fun `two quick changes both survive a slow first save`() {
        repository.isFirstSaveSlow = true
        val vm = newVm()
        vm.onFullscreenChanged(true)
        vm.onTranslateChanged(true)
        assertStored(newer.copy(isFullscreen = true, translateEnabled = true), saves = 2)
    }

    @Test
    fun `a quick double tap ends with the last choice`() {
        repository.isFirstSaveSlow = true
        val vm = newVm()
        vm.onFullscreenChanged(true)
        vm.onFullscreenChanged(false)
        assertStored(newer, saves = 2)
    }

    @Test
    fun `a deleted app is not saved again`() {
        repository.stored = null
        val vm = newVm()
        vm.onNotificationPermissionRequested { }

        vm.onAdBlockChanged(false)
        vm.onTranslateChanged(true)
        vm.onFullscreenChanged(true)
        vm.onLockChanged(true)
        vm.onPermissionDialogResult(true)
        // Queued last, so everything before it is done once the app closes.
        vm.onWipeAndUnlock()
        vm.awaitFinish()

        assertEquals(emptyList<String>(), repository.steps.value)
    }

    private fun WebViewViewModel.awaitFinish() = runBlocking {
        withTimeout(SAVE_TIMEOUT_MS) { commands.first { it == WebViewCommand.Finish } }
    }

    private fun assertStored(expected: WebApp, saves: Int = 1) {
        runBlocking { withTimeout(SAVE_TIMEOUT_MS) { repository.steps.first { steps -> steps.count { it == "save" } == saves } } }
        assertEquals(expected, repository.stored?.copy(updatedAt = expected.updatedAt))
    }

    private fun newVm() = WebViewViewModel(
        initialApp = opened,
        isolationManager = isolationManager,
        updateWebApp = UpdateWebAppUseCase(repository),
        passwordManager = mockk<PasswordManager>(relaxed = true) { every { passwordHash } returns MutableStateFlow(null) },
    )

    private class FakeRepository(@Volatile var stored: WebApp?) : WebAppRepository by mockk() {
        val steps = MutableStateFlow(emptyList<String>())

        @Volatile var isFirstSaveSlow = false

        override suspend fun getById(id: Long): WebApp? = stored

        override suspend fun update(id: Long, change: (WebApp) -> WebApp): WebApp? = getById(id)?.let(change)?.also { save(it) }

        override suspend fun save(app: WebApp): Long {
            if (isFirstSaveSlow) {
                isFirstSaveSlow = false
                delay(SLOW_SAVE_MS)
            }
            stored = app
            steps.value += "save"
            return app.id
        }
    }

    private companion object {
        const val SAVE_TIMEOUT_MS = 2_000L
        const val SLOW_SAVE_MS = 200L
    }
}
