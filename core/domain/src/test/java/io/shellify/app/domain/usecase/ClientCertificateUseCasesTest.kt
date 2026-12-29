package io.shellify.app.domain.usecase

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.shellify.app.domain.model.ClientCertificateChoice
import io.shellify.app.domain.repository.ClientCertificateRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClientCertificateUseCasesTest {

    private val repo = mockk<ClientCertificateRepository>(relaxed = true)
    private val choice = ClientCertificateChoice(appId = 7, host = "home.example", port = 8443, alias = "laptop")

    @Test
    fun `get returns the choices of the app`() = runTest {
        every { repo.getByApp(7) } returns flowOf(listOf(choice))

        assertEquals(listOf(choice), GetClientCertificatesUseCase(repo)(7).first())
    }

    @Test
    fun `find looks for host and port of the app`() = runTest {
        coEvery { repo.find(any(), any(), any()) } returns null
        coEvery { repo.find(7, "home.example", 8443) } returns choice
        val find = FindClientCertificateUseCase(repo)

        assertEquals(choice, find(7, "home.example", 8443))
        assertNull(find(7, "home.example", 443))
        assertNull(find(8, "home.example", 8443))
    }

    @Test
    fun `save stores the choice`() = runTest {
        SaveClientCertificateUseCase(repo)(choice)

        coVerify(exactly = 1) { repo.save(choice) }
    }

    @Test
    fun `delete removes only the choice for that site`() = runTest {
        DeleteClientCertificateUseCase(repo)(choice)

        coVerify(exactly = 1) { repo.delete(7, "home.example", 8443) }
        coVerify(exactly = 0) { repo.deleteByApp(any()) }
    }

    @Test
    fun `clear removes every choice of the app`() = runTest {
        ClearClientCertificatesUseCase(repo)(7)

        coVerify(exactly = 1) { repo.deleteByApp(7) }
    }
}
