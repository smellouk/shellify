package io.shellify.app.presentation.settings

import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.Context
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.shellify.app.core.engine.GeckoEngineManager
import io.shellify.app.core.iconpack.SimpleIconsManager
import io.shellify.app.core.iconpack.SimpleIconsState
import io.shellify.app.core.isolation.IsolatedDataCleaner
import io.shellify.app.core.pwa.FaviconFetcher
import io.shellify.app.core.pwa.PwaAnalyzer
import io.shellify.app.core.pwa.SiteRoute
import io.shellify.app.core.security.PasswordManager
import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.usecase.DeleteWebAppUseCase
import io.shellify.app.domain.usecase.ExportNetworkLogsUseCase
import io.shellify.app.domain.usecase.GetCategoriesUseCase
import io.shellify.app.domain.usecase.GetNetworkLogUseCase
import io.shellify.app.domain.usecase.GetWebAppByIdUseCase
import io.shellify.app.domain.usecase.SaveWebAppUseCase
import io.shellify.app.domain.usecase.UpdateWebAppUseCase
import io.shellify.core.ui.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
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

/** The proxy of an app: one route at a time, checked before it is stored, and its login shown nowhere else. */
@OptIn(ExperimentalCoroutinesApi::class)
class AppSettingsViewModelProxyTest {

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
    )

    private val proxy = CustomProxy(ProxyType.HTTP, "proxy.test", 3128, "user", "secret")
    private val messages = mutableListOf<AppSettingsCommand>()

    private lateinit var viewModel: AppSettingsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { simpleIconsManager.state } returns MutableStateFlow(SimpleIconsState.NotImported)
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
    }

    private fun load(app: WebApp) {
        coEvery { getWebAppById(1L) } returns app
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
        CoroutineScope(dispatcher).launch { viewModel.commands.collect { messages += it } }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private val state get() = viewModel.uiState.value

    @Test
    fun `a saved proxy takes the place of Tor and says so`() = runTest {
        load(testApp.copy(useTor = true))
        viewModel.openProxyForm()
        viewModel.setProxyForm(ProxyForm(ProxyType.SOCKS5, " Proxy.Test ", "1080"))
        viewModel.saveProxy()
        advanceUntilIdle()

        val saved = CustomProxy(ProxyType.SOCKS5, "proxy.test", 1080)
        coVerify(exactly = 1) { saveWebApp(match { !it.useTor && it.customProxy == saved }) }
        assertNull(state.proxyForm)
        assertEquals(listOf<AppSettingsCommand>(AppSettingsCommand.ShowMessage(R.string.settings_proxy_replaced_tor)), messages)
    }

    @Test
    fun `a screen from before the proxy was set changes only its own setting`() = runTest {
        load(testApp)
        val newer = testApp.copy(customProxy = proxy, adBlockEnabled = !testApp.adBlockEnabled)
        coEvery { getWebAppById(1L) } returns newer

        viewModel.setName("Renamed")
        coVerify(exactly = 1) { saveWebApp(newer.copy(name = "Renamed")) }

        // The switch goes where the user saw it go.
        viewModel.toggleAdBlock()
        coVerify(exactly = 1) { saveWebApp(newer.copy(adBlockEnabled = state.app!!.adBlockEnabled)) }
        assertEquals(!testApp.adBlockEnabled, state.app!!.adBlockEnabled)
    }

    @Test
    fun `the background audio switch keeps a proxy or Tor that the screen does not know yet`() = runTest {
        listOf(testApp.copy(customProxy = proxy), testApp.copy(useTor = true)).forEach { newer ->
            load(testApp)
            coEvery { getWebAppById(1L) } returns newer
            viewModel.toggleBackgroundAudio()
            coVerify(exactly = 1) { saveWebApp(newer.copy(backgroundAudioEnabled = true)) }
        }
    }

    @Test
    fun `turning Tor on removes a proxy that the screen does not know yet`() = runTest {
        load(testApp)
        coEvery { getWebAppById(1L) } returns testApp.copy(customProxy = proxy)
        viewModel.toggleUseTor()
        coVerify(exactly = 1) { saveWebApp(match { it.useTor && it.customProxy == null }) }
    }

    @Test
    fun `turning Tor on removes the proxy and says so`() = runTest {
        load(testApp.copy(customProxy = proxy))
        viewModel.toggleUseTor()
        advanceUntilIdle()

        coVerify(exactly = 1) { saveWebApp(match { it.useTor && it.customProxy == null }) }
        assertEquals(listOf<AppSettingsCommand>(AppSettingsCommand.ShowMessage(R.string.settings_tor_replaced_proxy)), messages)
    }

    @Test
    fun `nothing is said when no other route was replaced`() = runTest {
        load(testApp)
        viewModel.toggleUseTor()
        viewModel.toggleUseTor()
        viewModel.setProxyForm(ProxyForm(proxy))
        viewModel.saveProxy()
        advanceUntilIdle()

        assertEquals(proxy, state.app?.customProxy)
        assertTrue(messages.isEmpty())
    }

    @Test
    fun `an incomplete proxy is not stored and the dialog stays open with its errors`() = runTest {
        load(testApp.copy(useTor = true))
        viewModel.openProxyForm()
        assertFalse(checkNotNull(state.proxyForm).showErrors)
        viewModel.saveProxy()
        advanceUntilIdle()

        assertTrue(checkNotNull(state.proxyForm).showErrors)
        assertTrue(checkNotNull(state.app).useTor)
        coVerify(exactly = 0) { saveWebApp(any()) }
    }

    @Test
    fun `the dialog starts with the proxy of the app and leaves it alone when dismissed`() = runTest {
        load(testApp.copy(customProxy = proxy))
        viewModel.openProxyForm()
        assertEquals(ProxyForm(ProxyType.HTTP, "proxy.test", "3128", "user", "secret"), state.proxyForm)

        viewModel.setProxyForm(ProxyForm())
        viewModel.dismissProxyForm()

        assertNull(state.proxyForm)
        assertEquals(proxy, state.app?.customProxy)
        coVerify(exactly = 0) { saveWebApp(any()) }
    }

    @Test
    fun `the proxy is removed only once that is confirmed`() = runTest {
        load(testApp.copy(customProxy = proxy))
        viewModel.requestProxyOff()
        assertTrue(state.showProxyOffDialog)
        viewModel.dismissProxyOffDialog()
        assertEquals(proxy, state.app?.customProxy)

        viewModel.requestProxyOff()
        viewModel.removeProxy()
        advanceUntilIdle()

        assertFalse(state.showProxyOffDialog)
        coVerify(exactly = 1) { saveWebApp(match { it.customProxy == null }) }
    }

    @Test
    fun `setting a proxy ends an icon request that is still going out directly`() = runTest {
        load(testApp)
        var isEnded = false
        coEvery { faviconFetcher.fetch(any(), any(), any(), SiteRoute.Direct) } coAnswers {
            try { awaitCancellation() } finally { isEnded = true }
        }
        viewModel.fetchIcon()
        assertTrue(state.isFetchingIcon)

        viewModel.setProxyForm(ProxyForm(proxy))
        viewModel.saveProxy()
        advanceUntilIdle()

        assertTrue(isEnded)
        assertFalse(state.isFetchingIcon)
    }

    @Test
    fun `the state never names the login`() = runTest {
        load(testApp.copy(customProxy = proxy))
        viewModel.openProxyForm()

        val text = state.toString()
        assertFalse(text, "secret" in text || "username=user" in text)
    }
}
