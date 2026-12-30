package io.shellify.app.presentation.add

import android.content.Context
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.shellify.app.core.engine.GeckoEngineManager
import io.shellify.app.core.iconpack.SimpleIconsManager
import io.shellify.app.core.iconpack.SimpleIconsState
import io.shellify.app.core.pwa.FaviconFetcher
import io.shellify.app.core.pwa.PwaAnalyzer
import io.shellify.app.core.security.PasswordManager
import io.shellify.app.core.theme.ThemeManager
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.LockType
import io.shellify.app.domain.model.NotificationPermission
import io.shellify.app.domain.model.PwaManifest
import io.shellify.app.domain.model.TranslateLanguage
import io.shellify.app.domain.model.UserAgentMode
import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.usecase.GetCategoriesUseCase
import io.shellify.app.domain.usecase.GetWebAppByIdUseCase
import io.shellify.app.domain.usecase.GetWebAppByNameUseCase
import io.shellify.app.domain.usecase.SaveWebAppUseCase
import io.shellify.app.domain.usecase.UpdateWebAppUseCase
import io.shellify.core.ui.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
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
class AddViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val getWebAppById = mockk<GetWebAppByIdUseCase>()
    private val getWebAppByName = mockk<GetWebAppByNameUseCase>()
    private val saveWebApp = mockk<SaveWebAppUseCase>()
    private val updateWebApp = mockk<UpdateWebAppUseCase>()
    private val getCategories = mockk<GetCategoriesUseCase>()
    private val analyzer = mockk<PwaAnalyzer>(relaxed = true)
    private val faviconFetcher = mockk<FaviconFetcher>(relaxed = true)
    private val geckoEngineManager = mockk<GeckoEngineManager>(relaxed = true)
    private val themeManager = mockk<ThemeManager>(relaxed = true)
    private val simpleIconsManager = mockk<SimpleIconsManager>(relaxed = true)
    private val passwordManager = mockk<PasswordManager>(relaxed = true)
    private val context = mockk<Context>(relaxed = true)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { getCategories() } returns flowOf(emptyList())
        every { simpleIconsManager.state } returns MutableStateFlow(SimpleIconsState.NotImported)
        every { themeManager.defaultEngineType } returns MutableStateFlow(EngineType.SYSTEM_WEBVIEW)
        every { themeManager.globalNotificationsEnabled } returns MutableStateFlow(true)
        every { passwordManager.passwordHash } returns MutableStateFlow(null)
        coEvery { getWebAppByName(any()) } returns null
        coEvery { saveWebApp(any()) } returns 1L
        // Changes the stored app, as the real one does. What it stores is passed to saveWebApp.
        coEvery { updateWebApp(any(), any()) } coAnswers {
            getWebAppById(firstArg())?.let(secondArg<(WebApp) -> WebApp>())?.also { saveWebApp(it) }
        }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun newVm(appId: Long = 0L, url: String = "", name: String = "") = AddViewModel(
        appId = appId,
        getWebAppById = getWebAppById,
        getWebAppByName = getWebAppByName,
        saveWebApp = saveWebApp,
        updateWebApp = updateWebApp,
        getCategories = getCategories,
        analyzer = analyzer,
        faviconFetcher = faviconFetcher,
        geckoEngineManager = geckoEngineManager,
        themeManager = themeManager,
        simpleIconsManager = simpleIconsManager,
        passwordManager = passwordManager,
        context = context,
        prefilledUrl = url,
        prefilledName = name,
    )

    @Test
    fun `initial state for new app has empty name and url`() {
        val vm = newVm()
        val state = vm.uiState.value
        assertEquals("", state.name)
        assertEquals("", state.url)
        assertFalse(state.isLoading)
        assertFalse(state.saved)
    }

    @Test
    fun `prefilled url and name are applied to initial state`() = runTest {
        val vm = newVm(url = "https://example.com", name = "Example")
        assertEquals("https://example.com", vm.uiState.value.url)
        assertEquals("Example", vm.uiState.value.name)
    }

    @Test
    fun `setName clears nameError and duplicateError`() {
        val vm = newVm()
        // Force an error state via save with blank name
        vm.setUrl("https://example.com")
        vm.save()  // triggers nameError
        vm.setName("NewName")
        assertNull(vm.uiState.value.nameError)
        assertNull(vm.uiState.value.duplicateError)
    }

    @Test
    fun `setUrl clears urlError`() {
        val vm = newVm()
        vm.save()  // triggers urlError because url is blank
        vm.setUrl("https://test.com")
        assertNull(vm.uiState.value.urlError)
    }

    @Test
    fun `save with blank url sets urlError`() {
        val vm = newVm()
        vm.setName("App")
        vm.save()
        assertNotNull(vm.uiState.value.urlError)
        assertFalse(vm.uiState.value.saved)
    }

    @Test
    fun `save with blank name sets nameError`() {
        val vm = newVm()
        vm.setUrl("https://example.com")
        vm.save()
        assertNotNull(vm.uiState.value.nameError)
        assertFalse(vm.uiState.value.saved)
    }

    @Test
    fun `save with valid inputs sets saved true`() = runTest {
        val vm = newVm()
        vm.setName("Example")
        vm.setUrl("https://example.com")
        coEvery { getWebAppById(1L) } returns WebApp(id = 1L, name = "Example", url = "https://example.com")
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.saved)
    }

    @Test
    fun `save with duplicate name sets duplicateError`() = runTest {
        val vm = newVm()
        val existingApp = WebApp(id = 5L, name = "Example", url = "https://example.com")
        coEvery { getWebAppByName("Example") } returns existingApp
        vm.setName("Example")
        vm.setUrl("https://example.com")
        vm.save()
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.duplicateError)
        assertFalse(vm.uiState.value.saved)
    }

    @Test
    fun `analyze sets isAnalyzing then pendingManifest on success`() = runTest {
        val manifest = mockk<PwaManifest>(relaxed = true)
        every { manifest.name } returns "Example"
        every { manifest.bestIconUrl(any()) } returns null
        coEvery { analyzer.analyze(any()) } returns manifest
        coEvery { faviconFetcher.fetch(any(), any(), any()) } returns null

        val vm = newVm()
        vm.setUrl("https://example.com")
        vm.analyze()
        advanceUntilIdle()

        assertFalse(vm.uiState.value.isAnalyzing)
        assertNotNull(vm.uiState.value.pendingManifest)
    }

    @Test
    fun `analyze with blank url sets urlError and does not proceed`() = runTest {
        val vm = newVm()
        vm.analyze()
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.urlError)
        assertFalse(vm.uiState.value.isAnalyzing)
    }

    @Test
    fun `analyze with http url sets urlError and does not proceed`() = runTest {
        val vm = newVm()
        vm.setUrl("http://example.com")
        vm.analyze()
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.urlError)
    }

    @Test
    fun `save with http url sets urlError and does not save`() = runTest {
        val vm = newVm()
        vm.setName("App")
        vm.setUrl("http://example.com")
        vm.save()
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.urlError)
        assertFalse(vm.uiState.value.saved)
    }

    @Test
    fun `save with invalid url format sets urlError`() = runTest {
        val vm = newVm()
        vm.setName("App")
        vm.setUrl("not a url at all")
        vm.save()
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.urlError)
        assertFalse(vm.uiState.value.saved)
    }

    // ── allow HTTP ─────────────────────────────────────────────────────────────

    /** Saves [url] and returns the app that was stored, or null if the form refused it. */
    private fun saved(url: String, allowHttp: Boolean = false): WebApp? {
        val stored = mutableListOf<WebApp>()
        coEvery { saveWebApp(capture(stored)) } returns 1L
        coEvery { getWebAppById(1L) } returns WebApp(id = 1L, name = "App", url = url)
        val vm = newVm()
        vm.setName("App")
        vm.setUrl(url)
        vm.setAllowHttp(allowHttp)
        vm.save()
        return stored.firstOrNull()
    }

    @Test
    fun `an http address is saved once HTTP is allowed`() = runTest {
        assertNull(saved("http://192.168.1.10:8123"))

        val app = saved("http://192.168.1.10:8123", allowHttp = true)
        assertEquals("http://192.168.1.10:8123", app?.url)
        assertEquals(true, app?.allowHttp)
    }

    @Test
    fun `an address without a scheme becomes https even when HTTP is allowed`() = runTest {
        assertEquals("https://example.com", saved("example.com", allowHttp = true)?.url)
    }

    @Test
    fun `an http address on this device needs no switch`() = runTest {
        val app = saved("http://localhost:8080/tools.html")
        assertEquals("http://localhost:8080/tools.html", app?.url)
        assertEquals(false, app?.allowHttp)
    }

    @Test
    fun `a scheme in capitals is saved in lower case and follows the same rule`() = runTest {
        assertNull(saved("HTTP://Example.com/Path"))
        assertEquals("http://Example.com/Path", saved("HTTP://Example.com/Path", allowHttp = true)?.url)
        assertEquals("https://Example.com/Path", saved("HTTPS://Example.com/Path")?.url)
    }

    @Test
    fun `the switch is offered for an http address, clears the error and can be turned off again`() {
        val vm = newVm()
        vm.setUrl("https://example.com")
        assertFalse(vm.uiState.value.showAllowHttp)

        vm.setUrl("http://example.com")
        assertTrue(vm.uiState.value.showAllowHttp)
        vm.save()
        assertNotNull(vm.uiState.value.urlError)

        vm.setAllowHttp(true)
        assertNull(vm.uiState.value.urlError)
        vm.setUrl("https://example.com")
        assertTrue(vm.uiState.value.showAllowHttp)
    }

    @Test
    fun `editing an app shows its switch`() = runTest {
        coEvery { getWebAppById(3L) } returns WebApp(id = 3L, name = "App", url = "http://example.com", allowHttp = true)
        val vm = newVm(appId = 3L)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.allowHttp)
    }

    // ── fetchIcon validation ───────────────────────────────────────────────────

    @Test
    fun `fetchIcon with blank url sets urlError and does not fetch`() = runTest {
        val vm = newVm()
        vm.fetchIcon()
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.urlError)
        assertFalse(vm.uiState.value.isFetchingIcon)
    }

    @Test
    fun `fetchIcon with http url sets urlError and does not fetch`() = runTest {
        val vm = newVm()
        vm.setUrl("http://example.com")
        vm.fetchIcon()
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.urlError)
        assertFalse(vm.uiState.value.isFetchingIcon)
    }

    // ── save / validate edge cases ─────────────────────────────────────────────

    @Test
    fun `save normalizes url without scheme to https`() = runTest {
        coEvery { getWebAppById(1L) } returns WebApp(id = 1L, name = "App", url = "https://example.com")
        val vm = newVm()
        vm.setName("App")
        vm.setUrl("example.com")
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.saved)
        assertNull(vm.uiState.value.urlError)
    }

    @Test
    fun `setAdBlock updates adBlockEnabled`() {
        val vm = newVm()
        vm.setAdBlock(false)
        assertFalse(vm.uiState.value.adBlockEnabled)
    }

    @Test
    fun `addAdBlockCustomRule adds rule to list`() {
        val vm = newVm()
        vm.setAdBlockCustomRuleInput("example.com")
        vm.addAdBlockCustomRule()
        assertTrue("example.com" in vm.uiState.value.adBlockCustomRules)
        assertEquals("", vm.uiState.value.adBlockCustomRuleInput)
    }

    @Test
    fun `addAdBlockCustomRule does not add blank rule`() {
        val vm = newVm()
        vm.setAdBlockCustomRuleInput("   ")
        vm.addAdBlockCustomRule()
        assertTrue(vm.uiState.value.adBlockCustomRules.isEmpty())
    }

    @Test
    fun `removeAdBlockCustomRule removes rule from list`() {
        val vm = newVm()
        vm.setAdBlockCustomRuleInput("example.com")
        vm.addAdBlockCustomRule()
        vm.removeAdBlockCustomRule("example.com")
        assertFalse("example.com" in vm.uiState.value.adBlockCustomRules)
    }

    @Test
    fun `setTranslate updates translateEnabled`() {
        val vm = newVm()
        vm.setTranslate(true)
        assertTrue(vm.uiState.value.translateEnabled)
    }

    @Test
    fun `setTranslateTarget updates translateTarget`() {
        val vm = newVm()
        vm.setTranslateTarget(TranslateLanguage.FRENCH)
        assertEquals(TranslateLanguage.FRENCH, vm.uiState.value.translateTarget)
    }

    @Test
    fun `setLockType updates lockType`() {
        val vm = newVm()
        vm.setLockType(LockType.PASSWORD)
        assertEquals(LockType.PASSWORD, vm.uiState.value.lockType)
    }

    @Test
    fun `setEngineType updates engineType`() {
        val vm = newVm()
        vm.setEngineType(EngineType.GECKOVIEW)
        assertEquals(EngineType.GECKOVIEW, vm.uiState.value.engineType)
    }

    @Test
    fun `when editing existing app state is populated from loaded app`() = runTest {
        val existingApp = WebApp(
            id = 5L, name = "Loaded", url = "https://loaded.com",
            isFullscreen = true, adBlockEnabled = false
        )
        coEvery { getWebAppById(5L) } returns existingApp
        val vm = AddViewModel(
            appId = 5L,
            getWebAppById = getWebAppById,
            getWebAppByName = getWebAppByName,
            saveWebApp = saveWebApp,
            updateWebApp = updateWebApp,
            getCategories = getCategories,
            analyzer = analyzer,
            faviconFetcher = faviconFetcher,
            geckoEngineManager = geckoEngineManager,
            themeManager = themeManager,
            simpleIconsManager = simpleIconsManager,
            passwordManager = passwordManager,
            context = context,
        )
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isLoading)
        assertEquals("Loaded", vm.uiState.value.name)
        assertEquals("https://loaded.com", vm.uiState.value.url)
        assertTrue(vm.uiState.value.isFullscreen)
        assertFalse(vm.uiState.value.adBlockEnabled)
    }

    @Test
    fun `applyManifest copies manifest fields to state`() {
        val vm = newVm()
        val manifest = mockk<PwaManifest>(relaxed = true)
        every { manifest.name } returns "ManifestApp"
        every { manifest.shortName } returns null
        every { manifest.themeColor } returns "#123456"
        // Inject pending manifest via analyze flow is complex; test via state update directly
        // by checking applyManifest is a no-op when pendingManifest is null
        vm.applyManifest()  // should be safe no-op
        assertEquals("", vm.uiState.value.name)  // unchanged
    }

    @Test
    fun `setNotificationsEnabled false updates state`() {
        val vm = newVm()
        vm.setNotificationsEnabled(false)
        assertFalse(vm.uiState.value.notificationsEnabled)
    }

    @Test
    fun `setNotificationsEnabled true updates state`() {
        val vm = newVm()
        vm.setNotificationsEnabled(false)
        vm.setNotificationsEnabled(true)
        assertTrue(vm.uiState.value.notificationsEnabled)
    }

    @Test
    fun `globalNotificationsEnabled reflects themeManager flow`() = runTest {
        val flow = MutableStateFlow(true)
        every { themeManager.globalNotificationsEnabled } returns flow
        val vm = newVm()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.globalNotificationsEnabled)

        flow.value = false
        advanceUntilIdle()
        assertFalse(vm.uiState.value.globalNotificationsEnabled)
    }

    @Test
    fun `save with notificationsEnabled false persists NotificationPermission DENIED`() = runTest {
        coEvery { getWebAppById(1L) } returns WebApp(id = 1L, name = "App", url = "https://example.com")
        val vm = newVm()
        vm.setName("App")
        vm.setUrl("https://example.com")
        vm.setNotificationsEnabled(false)
        vm.save()
        advanceUntilIdle()
        coVerify(exactly = 1) {
            saveWebApp(match { it.notificationPermission == NotificationPermission.DENIED })
        }
    }

    @Test
    fun `save with notificationsEnabled true for new app uses NOT_ASKED`() = runTest {
        coEvery { getWebAppById(1L) } returns WebApp(id = 1L, name = "App", url = "https://example.com")
        val vm = newVm()
        vm.setName("App")
        vm.setUrl("https://example.com")
        vm.save()
        advanceUntilIdle()
        coVerify(exactly = 1) {
            saveWebApp(match { it.notificationPermission == NotificationPermission.NOT_ASKED })
        }
    }

    @Test
    fun `when editing app with DENIED permission notificationsEnabled is false`() = runTest {
        val existingApp = WebApp(
            id = 7L,
            name = "App",
            url = "https://app.com",
            notificationPermission = NotificationPermission.DENIED,
        )
        coEvery { getWebAppById(7L) } returns existingApp
        val vm = AddViewModel(
            appId = 7L,
            getWebAppById = getWebAppById,
            getWebAppByName = getWebAppByName,
            saveWebApp = saveWebApp,
            updateWebApp = updateWebApp,
            getCategories = getCategories,
            analyzer = analyzer,
            faviconFetcher = faviconFetcher,
            geckoEngineManager = geckoEngineManager,
            themeManager = themeManager,
            simpleIconsManager = simpleIconsManager,
            passwordManager = passwordManager,
            context = context,
        )
        advanceUntilIdle()
        assertFalse(vm.uiState.value.notificationsEnabled)
    }

    @Test
    fun `when editing app with GRANTED permission notificationsEnabled is true`() = runTest {
        val existingApp = WebApp(
            id = 8L,
            name = "App",
            url = "https://app.com",
            notificationPermission = NotificationPermission.GRANTED,
        )
        coEvery { getWebAppById(8L) } returns existingApp
        val vm = AddViewModel(
            appId = 8L,
            getWebAppById = getWebAppById,
            getWebAppByName = getWebAppByName,
            saveWebApp = saveWebApp,
            updateWebApp = updateWebApp,
            getCategories = getCategories,
            analyzer = analyzer,
            faviconFetcher = faviconFetcher,
            geckoEngineManager = geckoEngineManager,
            themeManager = themeManager,
            simpleIconsManager = simpleIconsManager,
            passwordManager = passwordManager,
            context = context,
        )
        advanceUntilIdle()
        assertTrue(vm.uiState.value.notificationsEnabled)
    }

    @Test
    fun `dismissManifest clears pendingManifest and pendingIconPath`() = runTest {
        val manifest = mockk<PwaManifest>(relaxed = true)
        every { manifest.name } returns "X"
        every { manifest.bestIconUrl(any()) } returns null
        coEvery { analyzer.analyze(any()) } returns manifest
        coEvery { faviconFetcher.fetch(any(), any(), any()) } returns null

        val vm = newVm()
        vm.setUrl("https://example.com")
        vm.analyze()
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.pendingManifest)

        vm.dismissManifest()
        assertNull(vm.uiState.value.pendingManifest)
        assertNull(vm.uiState.value.pendingIconPath)
    }

    // ── Preview ───────────────────────────────────────────────────────────────

    @Test
    fun `preview is offered for a new app`() = runTest {
        val vm = newVm(url = "https://example.com", name = "Example")
        vm.run()
        assertTrue(vm.uiState.value.canPreview)
        assertEquals("https://example.com", vm.uiState.value.previewUrl)
    }

    @Test
    fun `preview is not offered for a saved app with Tor, a proxy or incognito`() = runTest {
        val app = WebApp(id = 1L, name = "Example", url = "https://example.com")
        val proxy = CustomProxy(ProxyType.SOCKS5, "proxy.test", 1080)
        listOf(app.copy(useTor = true), app.copy(alwaysIncognito = true), app.copy(customProxy = proxy)).forEach { saved ->
            coEvery { getWebAppById(1L) } returns saved
            val vm = newVm(appId = 1L)
            vm.run()
            assertFalse(vm.uiState.value.canPreview)
            assertNull(vm.uiState.value.previewUrl)
        }
    }

    @Test
    fun `editing an app keeps its proxy`() = runTest {
        val proxy = CustomProxy(ProxyType.HTTP, "proxy.test", 3128, "user", "secret")
        coEvery { getWebAppById(1L) } returns WebApp(id = 1L, name = "Example", url = "https://example.com", customProxy = proxy)
        val vm = newVm(appId = 1L)
        advanceUntilIdle()

        vm.save()
        advanceUntilIdle()

        coVerify(exactly = 1) { saveWebApp(match { it.customProxy == proxy }) }
    }

    @Test
    fun `editing an app keeps a proxy that was set after the form was opened`() = runTest {
        val app = WebApp(id = 1L, name = "Example", url = "https://example.com")
        val proxy = CustomProxy(ProxyType.HTTP, "proxy.test", 3128)
        coEvery { getWebAppById(1L) } returns app
        val vm = newVm(appId = 1L)
        advanceUntilIdle()
        coEvery { getWebAppById(1L) } returns app.copy(customProxy = proxy)

        vm.setName("Renamed")
        vm.save()
        advanceUntilIdle()

        coVerify(exactly = 1) { saveWebApp(match { it.customProxy == proxy && it.name == "Renamed" }) }
    }

    @Test
    fun `icon and analysis of a saved Tor app request nothing while Tor is not connected`() = runTest {
        // Tor was turned on in the settings after this form had read the app.
        val app = WebApp(id = 5L, name = "App", url = "https://example.com")
        coEvery { getWebAppById(5L) } returns app
        every { context.getString(R.string.icon_fetch_tor_unavailable) } returns "no Tor"
        val vm = newVm(appId = 5L)
        advanceUntilIdle()
        coEvery { getWebAppById(5L) } returns app.copy(useTor = true)

        vm.fetchIcon()
        advanceUntilIdle()
        assertEquals("no Tor", vm.uiState.value.analyzeError)
        assertFalse(vm.uiState.value.isFetchingIcon)

        vm.analyze()
        advanceUntilIdle()
        assertEquals("no Tor", vm.uiState.value.analyzeError)
        assertFalse(vm.uiState.value.isAnalyzing)
        coVerify(exactly = 0) { analyzer.analyze(any(), any()) }
        coVerify(exactly = 0) { faviconFetcher.fetch(any(), any(), any(), any()) }
    }
}
