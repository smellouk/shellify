package io.shellify.app.presentation.shortcuts

import android.content.Context
import androidx.lifecycle.viewModelScope
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import io.shellify.app.core.iconpack.SimpleIconEntry
import io.shellify.app.core.iconpack.SimpleIconsManager
import io.shellify.app.core.iconpack.SimpleIconsState
import io.shellify.app.core.pwa.FaviconFetcher
import io.shellify.app.core.pwa.PwaAnalyzer
import io.shellify.app.core.shortcut.PwaShortcutManager
import io.shellify.app.core.shortcut.ShortcutIconBuilder
import io.shellify.app.core.shortcut.SvgIconRenderer
import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.IconSource
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.usecase.GetWebAppsUseCase
import io.shellify.app.domain.usecase.SaveWebAppUseCase
import io.shellify.app.domain.usecase.UpdateWebAppUseCase
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ShortcutsViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val context = mockk<Context>(relaxed = true)
    private val getWebApps = mockk<GetWebAppsUseCase>()
    private val saveWebApp = mockk<SaveWebAppUseCase>()
    private val updateWebApp = mockk<UpdateWebAppUseCase>()
    private val analyzer = mockk<PwaAnalyzer>(relaxed = true)
    private val faviconFetcher = mockk<FaviconFetcher>(relaxed = true)
    private val simpleIconsManager = mockk<SimpleIconsManager>(relaxed = true)

    private val testApp = WebApp(id = 1L, name = "Gmail", url = "https://gmail.com", isolationId = "iso-gmail")
    private val testItem = ShortcutItem(app = testApp, shortcutId = "pwa_iso-gmail", label = "Gmail")

    private lateinit var viewModel: ShortcutsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        mockkObject(PwaShortcutManager, SvgIconRenderer, ShortcutIconBuilder)
        every { getWebApps() } returns flowOf(listOf(testApp))
        every { PwaShortcutManager.getPinnedShortcuts(any()) } returns emptyList()
        every { PwaShortcutManager.removeShortcut(any(), any()) } returns Unit
        every { PwaShortcutManager.createShortcut(any(), any()) } returns true
        every { PwaShortcutManager.rename(any(), any(), any()) } returns true
        every { PwaShortcutManager.changeIcon(any(), any(), any(), any()) } returns true
        every { ShortcutIconBuilder.build(any(), any()) } returns mockk(relaxed = true)
        coEvery { SvgIconRenderer.render(any(), any(), any(), any(), any()) } returns null
        every { simpleIconsManager.state } returns MutableStateFlow(SimpleIconsState.NotImported)
        coEvery { saveWebApp(any()) } returns 1L
        // Changes the stored app, as the real one does. What it stores is passed to saveWebApp.
        coEvery { updateWebApp(any(), any()) } coAnswers {
            getWebApps().first().find { it.id == firstArg() }?.let(secondArg<(WebApp) -> WebApp>())?.also { saveWebApp(it) }
        }
        viewModel = ShortcutsViewModel(context, getWebApps, updateWebApp, analyzer, faviconFetcher, simpleIconsManager)
        viewModel.awaitBackgroundWork()
    }

    /**
     * The ViewModel works on the real Dispatchers.IO, which advanceUntilIdle() does not wait for. MockK
     * breaks when a mock is called on another thread while the test is stubbing or verifying.
     */
    private fun ShortcutsViewModel.awaitBackgroundWork() = runBlocking {
        val work = viewModelScope.coroutineContext.job
        while (true) (work.children.firstOrNull() ?: break).join()
    }

    @After
    fun tearDown() {
        unmockkObject(PwaShortcutManager, SvgIconRenderer, ShortcutIconBuilder)
        Dispatchers.resetMain()
    }

    // ── Rename ────────────────────────────────────────────────────────────────

    @Test
    fun `startRename sets renameTarget and renameText`() {
        viewModel.startRename(testItem)
        val state = viewModel.uiState.value
        assertEquals(testItem, state.renameTarget)
        assertEquals("Gmail", state.renameText)
    }

    @Test
    fun `setRenameText updates renameText`() {
        viewModel.startRename(testItem)
        viewModel.setRenameText("My Gmail")
        assertEquals("My Gmail", viewModel.uiState.value.renameText)
    }

    @Test
    fun `dismissRename clears rename state`() {
        viewModel.startRename(testItem)
        viewModel.dismissRename()
        assertNull(viewModel.uiState.value.renameTarget)
        assertEquals("", viewModel.uiState.value.renameText)
    }

    // ── Icon sheet ────────────────────────────────────────────────────────────

    @Test
    fun `showIconSheet sets iconSheetTarget`() {
        viewModel.showIconSheet(testItem)
        assertEquals(testItem, viewModel.uiState.value.iconSheetTarget)
        assertEquals(IconRefreshState.Idle, viewModel.uiState.value.iconRefreshState)
    }

    @Test
    fun `dismissIconSheet clears iconSheetTarget`() {
        viewModel.showIconSheet(testItem)
        viewModel.dismissIconSheet()
        assertNull(viewModel.uiState.value.iconSheetTarget)
    }

    // ── Remove ────────────────────────────────────────────────────────────────

    @Test
    fun `showRemove sets removeTarget`() {
        viewModel.showRemove(testItem)
        assertEquals(testItem, viewModel.uiState.value.removeTarget)
    }

    @Test
    fun `dismissRemove clears removeTarget`() {
        viewModel.showRemove(testItem)
        viewModel.dismissRemove()
        assertNull(viewModel.uiState.value.removeTarget)
    }

    @Test
    fun `confirmRemove clears removeTarget`() = runTest {
        viewModel.showRemove(testItem)
        viewModel.confirmRemove()
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.removeTarget)
    }

    // ── Add sheet ─────────────────────────────────────────────────────────────

    @Test
    fun `showAddSheet sets showAddSheet true`() {
        viewModel.showAddSheet()
        assertTrue(viewModel.uiState.value.showAddSheet)
    }

    @Test
    fun `dismissAddSheet sets showAddSheet false`() {
        viewModel.showAddSheet()
        viewModel.dismissAddSheet()
        assertFalse(viewModel.uiState.value.showAddSheet)
    }

    // ── Icon picker ───────────────────────────────────────────────────────────

    @Test
    fun `setIconPickerQuery updates query`() {
        viewModel.setIconPickerQuery("slack")
        assertEquals("slack", viewModel.uiState.value.iconPickerQuery)
    }

    @Test
    fun `closeIconPackPicker clears picker state`() {
        viewModel.closeIconPackPicker()
        assertFalse(viewModel.uiState.value.showIconPackPicker)
        assertTrue(viewModel.uiState.value.packIcons.isEmpty())
    }

    // ── isIconPackAvailable ───────────────────────────────────────────────────

    @Test
    fun `isIconPackAvailable is false when SimpleIconsManager state is NotImported`() {
        every { simpleIconsManager.state } returns MutableStateFlow(SimpleIconsState.NotImported)
        val vm = ShortcutsViewModel(context, getWebApps, updateWebApp, analyzer, faviconFetcher, simpleIconsManager)
        vm.awaitBackgroundWork()
        assertFalse(vm.uiState.value.isIconPackAvailable)
    }

    @Test
    fun `isIconPackAvailable is true when SimpleIconsManager state is Imported`() {
        every { simpleIconsManager.state } returns MutableStateFlow(SimpleIconsState.Imported(iconCount = 3000))
        val vm = ShortcutsViewModel(context, getWebApps, updateWebApp, analyzer, faviconFetcher, simpleIconsManager)
        vm.awaitBackgroundWork()
        assertTrue(vm.uiState.value.isIconPackAvailable)
    }

    // ── deleteAllShortcuts ────────────────────────────────────────────────────

    private val appA = WebApp(id = 2L, name = "App A", url = "https://a.com", isolationId = "iso-a", hasLauncherShortcut = true)
    private val appB = WebApp(id = 3L, name = "App B", url = "https://b.com", isolationId = "iso-b", hasLauncherShortcut = true)

    @Test
    fun `deleteAllShortcuts saves every app with hasLauncherShortcut false`() {
        every { getWebApps() } returns flowOf(listOf(appA, appB))
        viewModel.deleteAllShortcuts()
        viewModel.awaitBackgroundWork()
        coVerify(exactly = 1) { saveWebApp(appA.copy(hasLauncherShortcut = false)) }
        coVerify(exactly = 1) { saveWebApp(appB.copy(hasLauncherShortcut = false)) }
    }

    @Test
    fun `deleteAllShortcuts removes launcher shortcut for each app`() {
        every { getWebApps() } returns flowOf(listOf(appA, appB))
        viewModel.deleteAllShortcuts()
        viewModel.awaitBackgroundWork()
        verify(exactly = 1) { PwaShortcutManager.removeShortcut(any(), appA) }
        verify(exactly = 1) { PwaShortcutManager.removeShortcut(any(), appB) }
    }

    @Test
    fun `deleteAllShortcuts with empty app list does not call saveWebApp`() {
        every { getWebApps() } returns flowOf(emptyList())
        viewModel.deleteAllShortcuts()
        viewModel.awaitBackgroundWork()
        coVerify(exactly = 0) { saveWebApp(any()) }
        verify(exactly = 0) { PwaShortcutManager.removeShortcut(any(), any()) }
    }

    @Test
    fun `the icon of an app that uses Tor by now is not requested while Tor is not connected`() = runBlocking {
        every { getWebApps() } returns flowOf(listOf(testApp.copy(useTor = true)))
        viewModel.showIconSheet(testItem)

        viewModel.refreshIconFromSource()

        withTimeout(2_000) { viewModel.uiState.first { it.iconRefreshState == IconRefreshState.TorUnavailable } }
        assertEquals("the message must stay readable", testItem, viewModel.uiState.value.iconSheetTarget)
        coVerify(exactly = 0) { analyzer.analyze(any(), any()) }
        coVerify(exactly = 0) { faviconFetcher.fetch(any(), any(), any(), any()) }
        coVerify(exactly = 0) { saveWebApp(any()) }
    }

    @Test
    fun `refreshing an icon keeps Tor on if it was turned on meanwhile`() {
        val saved = CompletableDeferred<WebApp>()
        val apps = MutableStateFlow(listOf(testApp))
        every { getWebApps() } returns apps
        coEvery { faviconFetcher.fetch(any(), any(), any(), any()) } coAnswers {
            apps.value = listOf(testApp.copy(useTor = true))
            "/icon.png"
        }
        coEvery { saveWebApp(any()) } answers { saved.complete(firstArg()); 1L }
        viewModel.showIconSheet(testItem)

        viewModel.refreshIconFromSource()

        assertTrue(runBlocking { withTimeout(2_000) { saved.await() } }.useTor)
    }

    @Test
    fun `a shortcut that is changed after the list was loaded keeps the route set meanwhile`() {
        val proxy = CustomProxy(ProxyType.SOCKS5, "proxy.test", 1080)
        val icon = IconSource.SvgIcon("mail", "#000000", "/icon.png")
        val saved = CopyOnWriteArrayList<WebApp>()
        coEvery { saveWebApp(any()) } answers { saved += firstArg<WebApp>(); 1L }
        coEvery { SvgIconRenderer.render(any(), any(), any(), any(), any()) } returns icon
        every { getWebApps() } returns flowOf(listOf(testApp.copy(customProxy = proxy)))

        viewModel.showIconSheet(testItem)
        viewModel.applyPackIcon(SimpleIconEntry("mail", "Mail", "000000"), 0)
        viewModel.awaitBackgroundWork()
        viewModel.createShortcut(testApp)
        viewModel.showRemove(testItem)
        viewModel.confirmRemove()
        viewModel.awaitBackgroundWork()

        assertEquals(3, saved.size)
        assertEquals(listOf(proxy), saved.map { it.customProxy }.distinct())
        assertEquals(icon, saved.first().iconSource)
        assertEquals(listOf(true, false), saved.drop(1).map { it.hasLauncherShortcut })
    }
}
