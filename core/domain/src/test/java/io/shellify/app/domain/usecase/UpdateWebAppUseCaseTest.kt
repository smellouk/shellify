package io.shellify.app.domain.usecase

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import io.shellify.app.domain.model.LockType
import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.repository.WebAppRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateWebAppUseCaseTest {

    private val repository = mockk<WebAppRepository>()
    private val useCase = UpdateWebAppUseCase(repository)
    private val stored = WebApp(id = 5L, name = "Stored", url = "https://test.com", lockType = LockType.PASSWORD, updatedAt = 1L)

    @Test
    fun `invoke changes only what was asked for in the stored app`() = runTest {
        val saved = slot<WebApp>()
        coEvery { repository.getById(5L) } returns stored
        coEvery { repository.save(capture(saved)) } returns 5L

        val result = useCase(5L) { it.copy(isFullscreen = true) }

        assertEquals(stored.copy(isFullscreen = true, updatedAt = saved.captured.updatedAt), saved.captured)
        assertTrue(saved.captured.updatedAt > stored.updatedAt)
        assertEquals(saved.captured, result)
    }

    @Test
    fun `invoke saves nothing when the app is not stored`() = runTest {
        coEvery { repository.getById(5L) } returns null

        assertNull(useCase(5L) { it.copy(isFullscreen = true) })

        coVerify(exactly = 0) { repository.save(any()) }
    }
}
