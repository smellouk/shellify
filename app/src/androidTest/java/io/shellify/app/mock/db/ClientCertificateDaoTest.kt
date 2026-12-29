package io.shellify.app.mock.db

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.shellify.app.data.local.AppDatabase
import io.shellify.app.data.repository.ClientCertificateRepositoryImpl
import io.shellify.app.domain.model.ClientCertificateChoice
import io.shellify.app.util.FakeData
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ClientCertificateDaoTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: ClientCertificateRepositoryImpl

    @Before
    fun setUp() = runTest {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        repository = ClientCertificateRepositoryImpl(database.clientCertificateDao())
        listOf(1L, 2L).forEach { database.webAppDao().insert(FakeData.webAppEntity(id = it)) }
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun aNewChoiceReplacesTheOldOneOfTheSameSiteOnly() = runTest {
        repository.save(choice(alias = "old"))
        repository.save(choice(port = 8443, alias = "other port"))
        repository.save(choice(alias = "new"))

        assertEquals(listOf("new", "other port"), repository.getByApp(1).first().map { it.alias })
        assertNull(repository.find(2, HOST, 443))
    }

    @Test
    fun deletingAnAppDeletesItsChoices() = runTest {
        repository.save(choice(alias = "mine"))
        repository.save(choice(appId = 2, alias = "theirs"))

        database.webAppDao().run { delete(getById(1)!!) }

        assertTrue(repository.getByApp(1).first().isEmpty())
        assertEquals("theirs", repository.find(2, HOST, 443)?.alias)
    }

    @Test
    fun aChoiceForAnAppThatIsGoneIsDropped() = runTest {
        repository.save(choice(appId = 99, alias = "late"))
        assertNull(repository.find(99, HOST, 443))
    }

    private fun choice(appId: Long = 1, port: Int = 443, alias: String) = ClientCertificateChoice(appId, HOST, port, alias)

    private companion object {
        const val HOST = "cloud.home"
    }
}
