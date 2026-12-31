package io.shellify.app.domain.usecase

import io.mockk.every
import io.mockk.mockk
import io.shellify.app.domain.model.LockType
import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.repository.WebAppRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ObserveWebAppUseCaseTest {

    private val app = WebApp(id = 1, name = "Radio", url = "https://radio.test", isolationId = "radio")
    private val other = WebApp(id = 2, name = "Mail", url = "https://mail.test", isolationId = "mail")
    private val apps = MutableStateFlow(listOf(app, other))
    private val useCase = ObserveWebAppUseCase(mockk<WebAppRepository> { every { getAll() } returns apps })

    @Test
    fun `follows changed settings`() {
        val locked = app.copy(lockType = LockType.PASSWORD)
        assertEmits(app, locked) { apps.value = listOf(locked, other) }
    }

    @Test
    fun `emits null when the app is deleted`() = assertEmits(app, null) {
        apps.value = listOf(other)
    }

    @Test
    fun `stays silent when another app changes`() = assertEmits(app) {
        apps.value = listOf(app, other.copy(name = "Post"))
    }

    @Test
    fun `background audio and picture-in-picture are off unless switched on`() =
        assertFalse(app.backgroundAudioEnabled || app.pictureInPictureEnabled)

    private fun assertEmits(vararg expected: WebApp?, changes: () -> Unit) = runTest {
        val emitted = mutableListOf<WebApp?>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { useCase(app.id).toList(emitted) }
        changes()
        job.cancel()
        assertEquals(expected.toList(), emitted)
    }
}
