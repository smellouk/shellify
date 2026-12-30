package io.shellify.app.domain.usecase

import io.mockk.coEvery
import io.mockk.mockk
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
        coEvery { repository.update(5L, any()) } coAnswers { secondArg<(WebApp) -> WebApp>()(stored) }

        val result = useCase(5L) { it.copy(id = 6L, isFullscreen = true) }!!

        assertEquals(stored.copy(isFullscreen = true, updatedAt = result.updatedAt), result)
        assertTrue(result.updatedAt > stored.updatedAt)
    }

    @Test
    fun `invoke returns nothing when the app is not stored`() = runTest {
        coEvery { repository.update(5L, any()) } returns null

        assertNull(useCase(5L) { it.copy(isFullscreen = true) })
    }
}
