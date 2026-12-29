package io.shellify.app.data.repository

import android.database.sqlite.SQLiteConstraintException
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.shellify.app.data.local.dao.ClientCertificateDao
import io.shellify.app.data.local.entity.ClientCertificateEntity
import io.shellify.app.domain.model.ClientCertificateChoice
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ClientCertificateRepositoryImplTest {

    private val dao = mockk<ClientCertificateDao>(relaxed = true)
    private val repository = ClientCertificateRepositoryImpl(dao)
    private val choice = ClientCertificateChoice(appId = 3, host = "home.example", port = 8443, alias = "laptop")

    @Test
    fun `find maps the stored choice`() = runTest {
        coEvery { dao.find(3, "home.example", 8443) } returns ClientCertificateEntity(3, "home.example", 8443, "laptop")

        assertEquals(choice, repository.find(3, "home.example", 8443))
    }

    @Test
    fun `saving for a deleted app is ignored`() = runTest {
        coEvery { dao.insert(any()) } throws SQLiteConstraintException()

        repository.save(choice)

        coVerify(exactly = 1) { dao.insert(any()) }
    }
}
