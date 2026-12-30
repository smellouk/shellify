package io.shellify.app.presentation.shortcut

import android.content.Intent
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.usecase.GetWebAppsUseCase
import io.shellify.app.domain.usecase.SaveWebAppUseCase
import io.shellify.app.domain.usecase.UpdateWebAppUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CreateShortcutViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val getWebApps = mockk<GetWebAppsUseCase>()
    private val saveWebApp = mockk<SaveWebAppUseCase>(relaxed = true)
    private val updateWebApp = mockk<UpdateWebAppUseCase>()
    private val result = mockk<Intent>()
    private val news = WebApp(id = 1L, name = "news", url = "https://news.test")
    private val mail = WebApp(id = 2L, name = "Mail", url = "https://mail.test")
    private val built = mutableListOf<WebApp>()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { getWebApps() } returns MutableStateFlow(listOf(news, mail))
        // Changes the stored app, as the real one does. What it stores is passed to saveWebApp.
        coEvery { updateWebApp(any(), any()) } coAnswers {
            getWebApps().first().find { it.id == firstArg() }?.let(secondArg<(WebApp) -> WebApp>())?.also { saveWebApp(it) }
        }
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun newVm(answer: Intent? = result) =
        CreateShortcutViewModel(getWebApps, updateWebApp, buildResult = { built += it; answer }, ioDispatcher = dispatcher)

    @Test
    fun `apps are listed by name whatever the case`() {
        val state = newVm().uiState.value
        assertEquals(listOf(mail, news), state.apps)
        assertFalse(state.isLoading)
    }

    @Test
    fun `it is loading until the first list arrives`() {
        every { getWebApps() } returns emptyFlow()
        assertTrue(newVm().uiState.value.isLoading)
    }

    @Test
    fun `nothing is returned before the user picks an app`() {
        assertTrue(newVm().commands.replayCache.isEmpty())
        assertTrue(built.isEmpty())
    }

    @Test
    fun `picking an app marks it and returns its shortcut only`() {
        val vm = newVm()
        vm.onAppPicked(mail)
        assertEquals(listOf(mail), built)
        assertEquals(listOf(CreateShortcutCommand.Finish(result)), vm.commands.replayCache)
        coVerify(exactly = 1) { saveWebApp(match { it.id == mail.id && it.hasLauncherShortcut }) }
    }

    @Test
    fun `a failure is shown and the user can pick again`() {
        val vm = newVm(answer = null)
        vm.onAppPicked(mail)
        assertTrue(vm.uiState.value.hasFailed)
        assertFalse(vm.uiState.value.isCreating)
        assertTrue(vm.commands.replayCache.isEmpty())
        coVerify(exactly = 0) { saveWebApp(any()) }
        vm.onAppPicked(news)
        assertEquals(listOf(mail, news), built)
    }

    @Test
    fun `a second tap while the shortcut is being made is ignored`() {
        val io = StandardTestDispatcher(dispatcher.scheduler)
        val vm = CreateShortcutViewModel(getWebApps, updateWebApp, { built += it; result }, io)
        vm.onAppPicked(mail)
        vm.onAppPicked(news)
        io.scheduler.advanceUntilIdle()
        assertEquals(listOf(mail), built)
    }
}
