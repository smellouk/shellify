package io.shellify.app.presentation.webview

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.shellify.app.core.engine.FindInPageResult
import io.shellify.app.core.security.PasswordManager
import io.shellify.app.domain.model.LockType
import io.shellify.app.domain.model.WebApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WebViewViewModelFindTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val passwordManager = mockk<PasswordManager>(relaxed = true)
    private val app = WebApp(id = 1L, name = "Test", url = "https://test.com", lockType = LockType.NONE)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { passwordManager.passwordHash } returns MutableStateFlow("hash")
        every { passwordManager.wipeOnFailedAttempts } returns MutableStateFlow(false)
        coEvery { passwordManager.getFailedAttempts(any()) } returns 0
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun newVm(initialApp: WebApp = app) = WebViewViewModel(
        initialApp = initialApp,
        isolationManager = mockk(relaxed = true),
        updateWebApp = mockk(relaxed = true),
        passwordManager = passwordManager,
    )

    private fun TestScope.eventsOf(vm: WebViewViewModel): List<WebViewFindEvent> {
        val events = mutableListOf<WebViewFindEvent>()
        backgroundScope.launch(dispatcher) { vm.findInPage.events.collect { events += it } }
        return events
    }

    /** A ViewModel whose bar is open and has found [query]. */
    private fun vmWithMatches(query: String = "shell", total: Int = 3) = newVm().apply {
        findInPage.open()
        findInPage.onQueryChanged(query)
        findInPage.onResult(query, FindInPageResult(1, total))
    }

    private val WebViewViewModel.bar: FindInPage? get() = uiState.value.findInPage

    @Test
    fun `opening shows an empty bar and searches nothing`() = runTest(dispatcher) {
        val vm = newVm()
        val events = eventsOf(vm)
        vm.findInPage.open()
        assertEquals(FindInPage(), vm.bar)
        assertTrue(events.isEmpty())
    }

    @Test
    fun `opening again keeps the search`() = runTest(dispatcher) {
        val vm = vmWithMatches()
        vm.findInPage.open()
        assertEquals("shell", vm.bar?.query)
    }

    @Test
    fun `a locked app cannot be searched`() = runTest(dispatcher) {
        val vm = newVm(app.copy(lockType = LockType.PASSWORD))
        vm.findInPage.open()
        assertNull(vm.bar)
    }

    @Test
    fun `an app that has left its partition cannot be searched`() = runTest(dispatcher) {
        val vm = newVm()
        vm.onPartitionLeft()
        vm.findInPage.open()
        assertNull(vm.bar)
    }

    @Test
    fun `each new text is searched once`() = runTest(dispatcher) {
        val vm = newVm()
        val events = eventsOf(vm)
        vm.findInPage.open()
        listOf("s", "sh", "sh").forEach(vm.findInPage::onQueryChanged)
        assertEquals(listOf(WebViewFindEvent.Search("s"), WebViewFindEvent.Search("sh")), events)
    }

    @Test
    fun `an answer to an older text is dropped`() = runTest(dispatcher) {
        val vm = vmWithMatches("s", total = 9)
        vm.findInPage.onQueryChanged("sh")
        vm.findInPage.onResult("s", FindInPageResult(2, 8))
        assertEquals("The old count stays until the new one is there", FindInPageResult(1, 9), vm.bar?.result)
        vm.findInPage.onResult("sh", FindInPageResult(1, 4))
        assertEquals(FindInPageResult(1, 4), vm.bar?.result)
    }

    @Test
    fun `an empty text removes the count and the highlight`() = runTest(dispatcher) {
        val vm = vmWithMatches()
        val events = eventsOf(vm)
        vm.findInPage.onQueryChanged("")
        assertEquals(FindInPage(), vm.bar)
        assertEquals(listOf(WebViewFindEvent.Clear), events)
    }

    @Test
    fun `next and previous need a match`() = runTest(dispatcher) {
        val vm = vmWithMatches(total = 0)
        val events = eventsOf(vm)
        vm.findInPage.onNext(isForward = true)
        assertTrue(events.isEmpty())

        vm.findInPage.onResult("shell", FindInPageResult(1, 2))
        vm.findInPage.onNext(isForward = true)
        vm.findInPage.onNext(isForward = false)
        assertEquals(listOf(WebViewFindEvent.Next(true), WebViewFindEvent.Next(false)), events)
    }

    @Test
    fun `closing clears once, and a late answer does not bring the bar back`() = runTest(dispatcher) {
        val vm = vmWithMatches()
        val events = eventsOf(vm)
        vm.findInPage.close()
        vm.findInPage.close()
        vm.findInPage.onResult("shell", FindInPageResult(2, 3))
        assertNull(vm.bar)
        assertEquals(listOf(WebViewFindEvent.Clear), events)
    }

    @Test
    fun `the bar closes with the page it searched`() = runTest(dispatcher) {
        val endings = mapOf<String, (WebViewViewModel) -> Unit>(
            "another page" to { it.onPageStarted("https://test.com/next") },
            "reading mode" to { it.toggleReadingMode() },
            "partition left" to { it.onPartitionLeft() },
            "new engine" to { it.onEngineCreated(null) },
        )
        endings.forEach { (reason, end) ->
            val vm = vmWithMatches()
            end(vm)
            assertNull(reason, vm.bar)
        }
    }

    @Test
    fun `an inner about page leaves the bar open`() = runTest(dispatcher) {
        val vm = vmWithMatches()
        vm.onPageStarted("about:blank")
        assertEquals("shell", vm.bar?.query)
    }
}
