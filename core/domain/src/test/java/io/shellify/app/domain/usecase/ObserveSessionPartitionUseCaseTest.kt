package io.shellify.app.domain.usecase

import io.mockk.every
import io.mockk.mockk
import io.shellify.app.domain.model.Category
import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.model.SessionPartition
import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.repository.CategoryRepository
import io.shellify.app.domain.repository.WebAppRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ObserveSessionPartitionUseCaseTest {

    private val shared = Category(id = 7, name = "Google", sharedSpace = true)
    private val app = WebApp(id = 1, name = "Gmail", url = "https://mail.test", isolationId = "private", categoryId = 7)
    private val apps = MutableStateFlow(listOf(app))
    private val categories = MutableStateFlow(listOf(shared))
    private val useCase = ObserveSessionPartitionUseCase(
        webApps = mockk<WebAppRepository> { every { getAll() } returns apps },
        categories = mockk<CategoryRepository> { every { getAll() } returns categories },
        resolveIsolationId = ResolveIsolationIdUseCase(),
    )

    private val sharedPartition = SessionPartition("cat_7", isIncognito = false, useTor = false)
    private val privatePartition = SessionPartition("private", isIncognito = false, useTor = false)

    @Test
    fun `follows sharing being switched off and on again`() = assertEmits(sharedPartition, privatePartition, sharedPartition) {
        categories.value = listOf(shared.copy(sharedSpace = false))
        categories.value = listOf(shared)
    }

    @Test
    fun `follows the app moving to another category`() {
        val other = Category(id = 8, name = "Work", sharedSpace = true)
        assertEmits(sharedPartition, SessionPartition("cat_8", isIncognito = false, useTor = false), privatePartition) {
            categories.value = listOf(shared, other)
            apps.value = listOf(app.copy(categoryId = 8))
            apps.value = listOf(app.copy(categoryId = null))
        }
    }

    @Test
    fun `follows the category being deleted`() = assertEmits(sharedPartition, privatePartition) {
        categories.value = emptyList()
    }

    @Test
    fun `follows incognito being switched on`() =
        assertEmits(sharedPartition, SessionPartition("private", isIncognito = true, useTor = false)) {
            apps.value = listOf(app.copy(alwaysIncognito = true))
        }

    @Test
    fun `follows Tor being switched on and off again`() =
        assertEmits(sharedPartition, privatePartition.copy(useTor = true), sharedPartition) {
            apps.value = listOf(app.copy(useTor = true))
            apps.value = listOf(app)
        }

    @Test
    fun `follows Tor in an app that shares no space, although its storage stays the same`() {
        apps.value = listOf(app.copy(categoryId = null))
        assertEmits(privatePartition, privatePartition.copy(useTor = true), privatePartition) {
            apps.value = listOf(app.copy(categoryId = null, useTor = true))
            apps.value = listOf(app.copy(categoryId = null))
        }
    }

    @Test
    fun `follows Tor in an incognito app`() {
        val incognito = app.copy(alwaysIncognito = true)
        val partition = SessionPartition("private", isIncognito = true, useTor = false)
        apps.value = listOf(incognito)
        assertEmits(partition, partition.copy(useTor = true), partition) {
            apps.value = listOf(incognito.copy(useTor = true))
            apps.value = listOf(incognito)
        }
    }

    @Test
    fun `follows every change of the proxy`() {
        val proxy = CustomProxy(ProxyType.HTTP, "proxy.example", 8080, "alice", "old")
        val renewed = proxy.copy(password = "new")
        assertEmits(
            sharedPartition,
            privatePartition.copy(customProxy = proxy),
            privatePartition.copy(customProxy = renewed),
            sharedPartition,
        ) {
            apps.value = listOf(app.copy(customProxy = proxy))
            apps.value = listOf(app.copy(customProxy = renewed))
            apps.value = listOf(app)
        }
    }

    @Test
    fun `emits null when the app is deleted`() = assertEmits(sharedPartition, null) {
        apps.value = emptyList()
    }

    @Test
    fun `stays silent when an unrelated option changes`() = assertEmits(sharedPartition) {
        apps.value = listOf(app.copy(name = "Mail"))
        categories.value = listOf(shared.copy(name = "Renamed"))
    }

    private fun assertEmits(vararg expected: SessionPartition?, changes: () -> Unit) = runTest {
        val emitted = mutableListOf<SessionPartition?>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { useCase(app.id).toList(emitted) }
        changes()
        job.cancel()
        assertEquals(expected.toList(), emitted)
    }
}
