package io.shellify.app.presentation.home

import android.app.NotificationManager
import android.content.Context
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.shellify.app.domain.usecase.ResolveIsolationIdUseCase
import io.shellify.app.core.isolation.IsolatedDataCleaner
import io.shellify.app.core.isolation.IsolationManager
import io.shellify.app.core.pwa.FaviconFetcher
import io.shellify.app.core.pwa.PwaAnalyzer
import io.shellify.app.core.theme.ThemeManager
import io.shellify.app.domain.model.Category
import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.model.PwaManifest
import io.shellify.app.domain.model.UserAgentMode
import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.usecase.DeleteAllAppsUseCase
import io.shellify.app.domain.usecase.DeleteWebAppUseCase
import io.shellify.app.domain.usecase.GetCategoriesUseCase
import io.shellify.app.domain.usecase.GetWebAppsUseCase
import io.shellify.app.domain.usecase.SaveWebAppUseCase
import io.shellify.app.domain.usecase.UpdateWebAppUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.Dns
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.first

private const val SAVE_TIMEOUT_MS = 10_000L

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val getWebApps = mockk<GetWebAppsUseCase>()
    private val deleteAllAppsUseCase = mockk<DeleteAllAppsUseCase>(relaxed = true)
    private val deleteWebApp = mockk<DeleteWebAppUseCase>()
    private val getCategories = mockk<GetCategoriesUseCase>()
    private val saveWebApp = mockk<SaveWebAppUseCase>()
    private val updateWebApp = mockk<UpdateWebAppUseCase>()
    private val isolationManager = mockk<IsolationManager>(relaxed = true)
    private val dataCleaner =
        IsolatedDataCleaner(isolationManager, getWebApps, getCategories, ResolveIsolationIdUseCase())
    private val context = mockk<Context>(relaxed = true)
    private val pwaAnalyzer = mockk<PwaAnalyzer>(relaxed = true)
    private val faviconFetcher = mockk<FaviconFetcher>(relaxed = true)

    private val app1 = WebApp(id = 1L, name = "Gmail", url = "https://gmail.com", isolationId = "iso-1")
    private val app2 = WebApp(id = 2L, name = "Twitter", url = "https://twitter.com", isolationId = "iso-2", categoryId = 10L)
    private val cat1 = Category(id = 10L, name = "Social")

    private lateinit var viewModel: HomeViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { getWebApps() } returns flowOf(listOf(app1, app2))
        every { getCategories() } returns flowOf(listOf(cat1))
        coEvery { saveWebApp(any()) } returns 0L
        // Changes the stored app, as the real one does. What it stores is passed to saveWebApp.
        coEvery { updateWebApp(any(), any()) } coAnswers {
            getWebApps().first().find { it.id == firstArg() }?.let(secondArg<(WebApp) -> WebApp>())?.also { saveWebApp(it) }
        }
        coEvery { deleteWebApp(any()) } returns Unit
        every { context.getSystemService(Context.NOTIFICATION_SERVICE) } returns mockk<NotificationManager>(relaxed = true)
        viewModel = HomeViewModel(
            getWebApps, deleteAllAppsUseCase, deleteWebApp, getCategories, saveWebApp, updateWebApp,
            dataCleaner, context, pwaAnalyzer, faviconFetcher
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `initial state loads apps and categories`() = runTest {
        // Subscribe to activate WhileSubscribed sharing
        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()
        val state = viewModel.uiState.value
        assertEquals(2, state.apps.size)
        assertEquals(1, state.categories.size)
        assertTrue(state.hasAnyApps)
        assertFalse(state.isLoading)
    }

    @Test
    fun `selectCategory filters apps by categoryId`() = runTest {
        backgroundScope.launch { viewModel.uiState.collect {} }
        viewModel.selectCategory(10L)
        advanceUntilIdle()
        val state = viewModel.uiState.value
        assertEquals(1, state.apps.size)
        assertEquals("Twitter", state.apps[0].name)
        assertEquals(10L, state.selectedCategoryId)
    }

    @Test
    fun `selectCategory null shows all apps`() = runTest {
        backgroundScope.launch { viewModel.uiState.collect {} }
        viewModel.selectCategory(10L)
        viewModel.selectCategory(null)
        advanceUntilIdle()
        val state = viewModel.uiState.value
        assertEquals(2, state.apps.size)
        assertNull(state.selectedCategoryId)
    }

    @Test
    fun `setSearch filters apps by name`() = runTest {
        backgroundScope.launch { viewModel.uiState.collect {} }
        viewModel.setSearch("gmail")
        advanceUntilIdle()
        val state = viewModel.uiState.value
        assertEquals(1, state.apps.size)
        assertEquals("Gmail", state.apps[0].name)
        assertEquals("gmail", state.searchQuery)
    }

    @Test
    fun `setSearch filters apps by url`() = runTest {
        backgroundScope.launch { viewModel.uiState.collect {} }
        viewModel.setSearch("twitter.com")
        advanceUntilIdle()
        val state = viewModel.uiState.value
        assertEquals(1, state.apps.size)
        assertEquals("Twitter", state.apps[0].name)
    }

    @Test
    fun `assigning a category keeps a proxy that was set after the list was shown`() = runTest {
        val proxy = CustomProxy(ProxyType.SOCKS5, "proxy.test", 1080)
        every { getWebApps() } returns flowOf(listOf(app1.copy(customProxy = proxy)))
        viewModel.assignCategory(app1, 10L)
        advanceUntilIdle()
        coVerify(exactly = 1) { saveWebApp(match { it.categoryId == 10L && it.customProxy == proxy }) }
    }

    @Test
    fun `assignCategory saves app with new categoryId`() = runTest {
        viewModel.assignCategory(app1, 10L)
        advanceUntilIdle()
        coVerify(exactly = 1) { saveWebApp(match { it.id == 1L && it.categoryId == 10L }) }
    }

    @Test
    fun `clearData calls isolationManager with correct isolationId`() = runTest {
        viewModel.clearData(app1)
        advanceUntilIdle()
        coVerify(exactly = 1) { isolationManager.clearData("iso-1") }
    }

    @Test
    fun `delete calls deleteWebApp with correct app`() = runTest {
        viewModel.delete(app1)
        advanceUntilIdle()
        coVerify(exactly = 1) { deleteWebApp(app1) }
    }

    @Test
    fun `delete clears the data of the removed app`() = runTest {
        viewModel.delete(app1)
        advanceUntilIdle()
        coVerifyOrder {
            deleteWebApp(app1)
            isolationManager.clearData("iso-1")
        }
    }

    @Test
    fun `deleteAllApps clears private and shared partitions`() = runTest {
        viewModel.deleteAllApps()
        advanceUntilIdle()
        coVerify(exactly = 1) { isolationManager.clearData("iso-1") }
        coVerify(exactly = 1) { isolationManager.clearData("iso-2") }
        coVerify(exactly = 1) { isolationManager.clearData("cat_10") }
    }

    @Test
    fun `quickAdd saves a new web app`() = runTest {
        val manifest = mockk<PwaManifest>(relaxed = true)
        every { manifest.name } returns "Gmail"
        every { manifest.bestIconUrl(any()) } returns null
        coEvery { pwaAnalyzer.analyze(any()) } returns manifest
        coEvery { faviconFetcher.fetch(any(), any(), any()) } returns null
        coEvery { saveWebApp(any()) } returns 99L

        backgroundScope.launch { viewModel.uiState.collect {} }
        viewModel.quickAdd("Gmail", "gmail.com")
        advanceUntilIdle()

        coVerify(atLeast = 1) { saveWebApp(any()) }
    }

    @Test
    fun `quickAdd saves an onion app without asking anyone about its address`() = runTest {
        val lookups = CopyOnWriteArrayList<String>()
        val client = recordingClient(lookups)
        val themeManager = mockk<ThemeManager> { every { defaultUaMode } returns flowOf(UserAgentMode.CHROME_MOBILE) }
        val viewModel = HomeViewModel(
            getWebApps, deleteAllAppsUseCase, deleteWebApp, getCategories, saveWebApp, updateWebApp,
            dataCleaner, context, PwaAnalyzer(client), FaviconFetcher(context, themeManager, client)
        )

        viewModel.quickAdd("Hidden", "hidden.onion")
        coVerify(timeout = SAVE_TIMEOUT_MS) { saveWebApp(match { it.url == "https://hidden.onion" }) }
        assertEquals(emptyList<String>(), lookups)

        viewModel.quickAdd("Site", "site.test")
        coVerify(timeout = SAVE_TIMEOUT_MS) { saveWebApp(match { it.url == "https://site.test" }) }
        assertTrue(lookups.containsAll(listOf("site.test", "www.google.com")))
    }

    /** The real classes on a client that records every host name it is asked for, and finds none. */
    private fun recordingClient(lookups: MutableList<String>) = OkHttpClient.Builder().dns(object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            lookups += hostname
            throw UnknownHostException(hostname)
        }
    }).build()
}
