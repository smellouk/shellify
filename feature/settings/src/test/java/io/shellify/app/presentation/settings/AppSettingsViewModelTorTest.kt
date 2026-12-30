package io.shellify.app.presentation.settings

import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.Context
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.shellify.app.core.engine.GeckoEngineManager
import io.shellify.app.core.iconpack.SimpleIconsManager
import io.shellify.app.core.iconpack.SimpleIconsState
import io.shellify.app.core.isolation.IsolatedDataCleaner
import io.shellify.app.core.pwa.FaviconFetcher
import io.shellify.app.core.pwa.PwaAnalyzer
import io.shellify.app.core.pwa.SiteRoute
import io.shellify.app.core.security.PasswordManager
import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.usecase.DeleteWebAppUseCase
import io.shellify.app.domain.usecase.ExportNetworkLogsUseCase
import io.shellify.app.domain.usecase.GetCategoriesUseCase
import io.shellify.app.domain.usecase.GetNetworkLogUseCase
import io.shellify.app.domain.usecase.GetWebAppByIdUseCase
import io.shellify.app.domain.usecase.SaveWebAppUseCase
import io.shellify.app.domain.usecase.UpdateWebAppUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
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

/**
 * Verifies Tor toggle methods in AppSettingsViewModel (Plan 02-05 Task 3).
 *
 * Three behaviours:
 *  S1: toggleUseTor() flips useTor and persists via saveWebApp
 *  S2: togglePreserveTorIdentity() flips preserveTorIdentity and persists
 *  S3: onNewTorIdentity() emits AppSettingsCommand.NewTorIdentity
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AppSettingsViewModelTorTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val getWebAppById = mockk<GetWebAppByIdUseCase>()
    private val saveWebApp = mockk<SaveWebAppUseCase>()
    private val updateWebApp = mockk<UpdateWebAppUseCase>()
    private val deleteWebApp = mockk<DeleteWebAppUseCase>()
    private val dataCleaner = mockk<IsolatedDataCleaner>(relaxed = true)
    private val context = mockk<Context>(relaxed = true)
    private val analyzer = mockk<PwaAnalyzer>(relaxed = true)
    private val faviconFetcher = mockk<FaviconFetcher>(relaxed = true)
    private val simpleIconsManager = mockk<SimpleIconsManager>(relaxed = true)
    private val passwordManager = mockk<PasswordManager>(relaxed = true)
    private val geckoEngineManager = mockk<GeckoEngineManager>(relaxed = true)
    private val exportNetworkLog = mockk<ExportNetworkLogsUseCase>(relaxed = true)
    private val getNetworkLog = mockk<GetNetworkLogUseCase>(relaxed = true)
    private val getCategories = mockk<GetCategoriesUseCase>().also { every { it() } returns MutableStateFlow(emptyList()) }

    private val testApp = WebApp(
        id = 1L,
        name = "TestApp",
        url = "https://test.com",
        isolationId = "iso-abc",
        useTor = false,
        preserveTorIdentity = false,
    )

    private lateinit var viewModel: AppSettingsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { simpleIconsManager.state } returns MutableStateFlow(SimpleIconsState.NotImported)
        coEvery { getWebAppById(1L) } returns testApp
        coEvery { saveWebApp(any()) } returns 1L
        // Changes the stored app, as the real one does. What it stores is passed to saveWebApp.
        coEvery { updateWebApp(any(), any()) } coAnswers {
            getWebAppById(firstArg())?.let(secondArg<(WebApp) -> WebApp>())?.also { saveWebApp(it) }
        }
        coEvery { deleteWebApp(any()) } returns Unit
        every { passwordManager.passwordHash } returns MutableStateFlow(null)
        every { context.getSystemService(Context.NOTIFICATION_SERVICE) } returns mockk<NotificationManager>(relaxed = true)
        every { context.getSystemService(Context.APP_OPS_SERVICE) } returns mockk<AppOpsManager>(relaxed = true)
        every { getNetworkLog(any()) } returns MutableStateFlow(emptyList())
        viewModel = AppSettingsViewModel(
            appId = 1L,
            getWebAppById = getWebAppById,
            updateWebApp = updateWebApp,
            deleteWebApp = deleteWebApp,
            dataCleaner = dataCleaner,
            context = context,
            analyzer = analyzer,
            faviconFetcher = faviconFetcher,
            simpleIconsManager = simpleIconsManager,
            passwordManager = passwordManager,
            geckoEngineManager = geckoEngineManager,
            exportNetworkLog = exportNetworkLog,
            getNetworkLog = getNetworkLog,
            getCategories = getCategories,
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** S1: toggleUseTor flips useTor and saves the updated app. */
    @Test
    fun `toggleUseTor flips useTor and saves`() = runTest {
        assertFalse(viewModel.uiState.value.app?.useTor ?: true)

        viewModel.toggleUseTor()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.app?.useTor ?: false)
        coVerify(exactly = 1) { saveWebApp(match { it.useTor }) }
    }

    /** Requests of the app may still be under way, so only the end of the process leads back to a direct route. */
    @Test
    fun `turning Tor off leaves the route of the process alone`() = runTest {
        viewModel.toggleUseTor()
        viewModel.toggleUseTor()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.app?.useTor ?: true)
        verify(exactly = 0) { geckoEngineManager.routing }
    }

    /** S2: togglePreserveTorIdentity flips preserveTorIdentity and saves the updated app. */
    @Test
    fun `togglePreserveTorIdentity flips preserveTorIdentity and saves`() = runTest {
        assertFalse(viewModel.uiState.value.app?.preserveTorIdentity ?: true)

        viewModel.togglePreserveTorIdentity()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.app?.preserveTorIdentity ?: false)
        coVerify(exactly = 1) { saveWebApp(match { it.preserveTorIdentity }) }
    }

    /** S3: onNewTorIdentity emits AppSettingsCommand.NewTorIdentity. */
    @Test
    fun `onNewTorIdentity emits NewTorIdentity command`() = runTest(dispatcher) {
        val received = mutableListOf<AppSettingsCommand>()
        // Run on the same UnconfinedTestDispatcher so the collect coroutine starts eagerly.
        val job = launch(dispatcher) { viewModel.commands.take(1).toList(received) }
        // With UnconfinedTestDispatcher the launch body runs immediately, so the subscriber is
        // active before tryEmit() is called.
        viewModel.onNewTorIdentity()
        advanceUntilIdle()

        job.cancel()
        assertEquals(1, received.size)
        assertEquals(AppSettingsCommand.NewTorIdentity, received[0])
    }

    // ── Icon of a Tor app ─────────────────────────────────────────────────────

    @Test
    fun `the icon of a Tor app is not requested while Tor is not connected`() = runTest {
        viewModel.toggleUseTor()

        viewModel.fetchIcon()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isTorUnavailable)
        assertFalse(viewModel.uiState.value.isFetchingIcon)
        coVerify(exactly = 0) { analyzer.analyze(any(), any()) }
        coVerify(exactly = 0) { faviconFetcher.fetch(any(), any(), any(), any()) }
    }

    @Test
    fun `turning Tor on ends an icon request that is still going out directly`() = runTest {
        var isEnded = false
        coEvery { faviconFetcher.fetch(any(), any(), any(), SiteRoute.Direct) } coAnswers {
            try { awaitCancellation() } finally { isEnded = true }
        }
        viewModel.fetchIcon()
        assertTrue(viewModel.uiState.value.isFetchingIcon)

        viewModel.toggleUseTor()
        advanceUntilIdle()

        assertTrue(isEnded)
        assertFalse(viewModel.uiState.value.isFetchingIcon)
    }
}
