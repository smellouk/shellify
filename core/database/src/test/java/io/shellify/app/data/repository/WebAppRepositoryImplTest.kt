package io.shellify.app.data.repository

import androidx.room.Room
import io.shellify.app.data.local.AppDatabase
import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.model.WebApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WebAppRepositoryImplTest {

    private val database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    private val repository = WebAppRepositoryImpl(database.webAppDao())
    private val app = WebApp(name = "", url = "https://site.test")

    @After
    fun tearDown() = database.close()

    @Test
    fun `updates at the same time lose neither the proxy nor each other`() = runBlocking<Unit> {
        val id = repository.save(app)
        val proxy = CustomProxy(ProxyType.SOCKS5, "proxy.test", 1080)

        withContext(Dispatchers.Default) {
            repeat(UPDATES) { launch { repository.update(id) { it.copy(name = it.name + "x") } } }
            launch { repository.update(id) { it.copy(customProxy = proxy) } }
        }

        val stored = repository.getById(id)!!
        assertEquals("x".repeat(UPDATES), stored.name)
        assertEquals(proxy, stored.customProxy)
    }

    @Test
    fun `update returns what is stored now`() = runBlocking<Unit> {
        val id = repository.save(app)
        val updated = repository.update(id) { it.copy(useTor = true) }
        assertEquals(repository.getById(id), updated)
        assertEquals(true, updated?.useTor)
    }

    @Test
    fun `an app that was deleted meanwhile does not come back`() = runBlocking<Unit> {
        val id = repository.save(app)
        repository.deleteById(id)
        assertNull(repository.update(id) { it.copy(name = "New") })
        assertEquals(emptyList<WebApp>(), repository.getAll().first())
    }

    private companion object {
        const val UPDATES = 50
    }
}
