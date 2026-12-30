package io.shellify.app.presentation.webview

import io.mockk.every
import io.mockk.mockk
import io.shellify.app.core.engine.GeckoViewEngine
import io.shellify.app.core.engine.TorManager
import io.shellify.app.core.engine.TorState
import io.shellify.app.core.security.PasswordManager
import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.model.SessionPartition
import io.shellify.app.domain.model.WebApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WebViewViewModelProxyTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val passwordManager = mockk<PasswordManager>(relaxed = true)
    private val torManager = mockk<TorManager>(relaxed = true)
    private val proxy = CustomProxy(ProxyType.HTTP, "proxy.example.com", 8080, "user", "secret")
    private val app = WebApp(
        id = 1L,
        name = "Test",
        url = "https://test.com",
        isolationId = "private",
        engineType = EngineType.GECKOVIEW,
        customProxy = proxy,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { passwordManager.passwordHash } returns MutableStateFlow(null)
        every { passwordManager.wipeOnFailedAttempts } returns MutableStateFlow(false)
        every { torManager.torState } returns MutableStateFlow(TorState.Stopped)
        every { torManager.isSharedByAllApps } returns MutableStateFlow(false)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun newVm(initialApp: WebApp = app) = WebViewViewModel(
        initialApp = initialApp,
        isolationManager = mockk(relaxed = true),
        updateWebApp = mockk(relaxed = true),
        passwordManager = passwordManager,
        torManager = torManager,
    )

    private fun WebViewViewModel.errorOf(code: Int): WebLoadError? {
        onPageStarted("https://test.com")
        onError(code, "any")
        return uiState.value.error
    }

    @Test
    fun `a session ends when any part of its proxy changes`() {
        val vm = newVm()
        assertFalse(vm.hasLeftPartition(SessionPartition("private", isIncognito = false, useTor = false, customProxy = proxy.copy())))
        listOf(null, proxy.copy(host = "other"), proxy.copy(port = 1), proxy.copy(password = "new"), proxy.copy(type = ProxyType.SOCKS5))
            .forEach { assertTrue("$it", vm.hasLeftPartition(SessionPartition("private", isIncognito = false, useTor = false, customProxy = it))) }
    }

    @Test
    fun `a session on the direct route ends when the app gets a proxy`() {
        val vm = newVm(app.copy(customProxy = null))
        assertTrue(vm.hasLeftPartition(SessionPartition("private", isIncognito = false, useTor = false, customProxy = proxy)))
    }

    @Test
    fun `an unusable proxy has its own error`() {
        assertEquals(WebLoadError.ProxyUnavailable, newVm().errorOf(GeckoViewEngine.ERROR_PROXY_ROUTING))
    }

    @Test
    fun `an app whose route is taken asks for a restart, with or without a proxy`() {
        assertEquals(WebLoadError.RouteTaken, newVm().errorOf(GeckoViewEngine.ERROR_ROUTE_TAKEN))
        assertEquals(WebLoadError.RouteTaken, newVm(app.copy(customProxy = null)).errorOf(GeckoViewEngine.ERROR_ROUTE_TAKEN))
    }

    @Test
    fun `a Tor app whose route is taken asks for a restart although Tor is not ready`() {
        val vm = newVm(app.copy(customProxy = null, useTor = true))
        assertEquals(WebLoadError.RouteTaken, vm.errorOf(GeckoViewEngine.ERROR_ROUTE_TAKEN))
    }

    @Test
    fun `a refused login is not replaced by the error that follows it`() {
        val vm = newVm()
        vm.errorOf(GeckoViewEngine.ERROR_PROXY_LOGIN)
        vm.onError(GeckoViewEngine.ERROR_PROXY_ROUTING, "any")
        vm.onPageFinished("https://test.com")
        assertEquals(WebLoadError.ProxyLogin, vm.uiState.value.error)
    }

    @Test
    fun `the login error goes away with the next page that loads`() {
        val vm = newVm()
        vm.errorOf(GeckoViewEngine.ERROR_PROXY_LOGIN)
        vm.onPageStarted("https://test.com")
        vm.onPageFinished("https://test.com")
        assertNull(vm.uiState.value.error)
    }
}
