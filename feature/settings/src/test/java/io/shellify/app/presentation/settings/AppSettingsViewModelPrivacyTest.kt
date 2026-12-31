package io.shellify.app.presentation.settings

import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.Context
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.shellify.app.core.clientcert.ClientCertificateManager
import io.shellify.app.core.engine.GeckoEngineManager
import io.shellify.app.core.iconpack.SimpleIconsManager
import io.shellify.app.core.iconpack.SimpleIconsState
import io.shellify.app.core.isolation.IsolatedDataCleaner
import io.shellify.app.core.pwa.FaviconFetcher
import io.shellify.app.core.pwa.PwaAnalyzer
import io.shellify.app.core.security.PasswordManager
import io.shellify.app.domain.model.ClientCertificateChoice
import io.shellify.app.domain.model.PageTheme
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
class AppSettingsViewModelPrivacyTest {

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

    private val choice = ClientCertificateChoice(1L, "cloud.home", 443, "me")
    private val rememberedCertificates = MutableStateFlow(listOf(choice))
    private val clientCertificates = mockk<ClientCertificateManager>(relaxed = true).also {
        every { it.remembered(1L) } returns rememberedCertificates
    }

    private val testApp = WebApp(
        id = 1L,
        name = "TestApp",
        url = "https://test.com",
        isolationId = "iso-abc",
        alwaysIncognito = false,
        trackerBlockingEnabled = false,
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
            clientCertificates = clientCertificates,
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // Behavior 1: toggleAlwaysIncognito flips alwaysIncognito and persists
    @Test
    fun `toggleAlwaysIncognito flips alwaysIncognito and saves`() = runTest {
        assertFalse(viewModel.uiState.value.app?.alwaysIncognito ?: true)
        viewModel.toggleAlwaysIncognito()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.app?.alwaysIncognito ?: false)
        coVerify(exactly = 1) { saveWebApp(match { it.alwaysIncognito }) }
    }

    // Behavior 2: toggleTrackerBlocking flips trackerBlockingEnabled and persists
    @Test
    fun `toggleTrackerBlocking flips trackerBlockingEnabled and saves`() = runTest {
        assertFalse(viewModel.uiState.value.app?.trackerBlockingEnabled ?: true)
        viewModel.toggleTrackerBlocking()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.app?.trackerBlockingEnabled ?: false)
        coVerify(exactly = 1) { saveWebApp(match { it.trackerBlockingEnabled }) }
    }

    @Test
    fun `toggleAllowHttp flips allowHttp and saves`() = runTest {
        assertFalse(viewModel.uiState.value.app?.allowHttp ?: true)
        viewModel.toggleAllowHttp()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.app?.allowHttp ?: false)
        coVerify(exactly = 1) { saveWebApp(match { it.allowHttp }) }
    }

    @Test
    fun `toggleBackgroundAudio flips backgroundAudioEnabled and saves`() = runTest {
        assertFalse(viewModel.uiState.value.app?.backgroundAudioEnabled ?: true)
        viewModel.toggleBackgroundAudio()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.app?.backgroundAudioEnabled ?: false)
        coVerify(exactly = 1) { saveWebApp(match { it.backgroundAudioEnabled }) }
    }

    @Test
    fun `togglePictureInPicture flips pictureInPictureEnabled and saves`() = runTest {
        assertFalse(viewModel.uiState.value.app?.pictureInPictureEnabled ?: true)
        viewModel.togglePictureInPicture()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.app?.pictureInPictureEnabled ?: false)
        coVerify(exactly = 1) { saveWebApp(match { it.pictureInPictureEnabled }) }
    }

    @Test
    fun `text size and page theme are shown and saved`() = runTest {
        viewModel.setTextSize(150)
        viewModel.setPageTheme(PageTheme.DARK)
        advanceUntilIdle()
        assertEquals(150 to PageTheme.DARK, viewModel.uiState.value.app?.let { it.textSizePercent to it.pageTheme })
        coVerify(exactly = 1) { saveWebApp(match { it.textSizePercent == 150 }) }
        coVerify(exactly = 1) { saveWebApp(match { it.pageTheme == PageTheme.DARK }) }
    }

    @Test
    fun `remembered client certificates are shown until they are gone`() = runTest {
        assertEquals(listOf(choice), viewModel.uiState.value.clientCertificates)
        rememberedCertificates.value = emptyList()
        assertTrue(viewModel.uiState.value.clientCertificates.isEmpty())
    }

    @Test
    fun `resetClientCertificate forgets that choice only`() = runTest {
        viewModel.resetClientCertificate(choice)
        advanceUntilIdle()
        coVerify(exactly = 1) { clientCertificates.reset(choice) }
        coVerify(exactly = 0) { clientCertificates.clear(any<Long>()) }
    }
}
