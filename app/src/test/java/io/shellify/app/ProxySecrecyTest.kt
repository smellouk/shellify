package io.shellify.app

import android.app.Application
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.shellify.app.core.deeplink.DeepLinkHandler
import io.shellify.app.data.local.AppDatabase
import io.shellify.app.data.local.DatabaseDump
import io.shellify.app.data.mapper.toDomain
import io.shellify.app.data.mapper.toEntity
import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.model.WebApp
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The login of a proxy belongs into the database and the encrypted backup, and nowhere else. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ProxySecrecyTest {

    private val app = WebApp(
        id = 1L,
        name = "Mail",
        url = "https://mail.test/inbox",
        customProxy = CustomProxy(ProxyType.HTTP, "proxy.test", 3128, "proxyuser", "pa'ss;\nword"),
    )

    @Test
    fun `the links and the QR code of a shared app carry its name and address only`() {
        listOf(
            DeepLinkHandler.buildCustomScheme(app.url, app.name),
            DeepLinkHandler.buildHttps(app.url, app.name),
            DeepLinkHandler.buildOpen(app.url),
        ).forEach { link ->
            val uri = Uri.parse(link)
            assertTrue(link, setOf("url", "name").containsAll(uri.queryParameterNames))
            assertEquals(app.url, DeepLinkHandler.parse(uri)?.first ?: DeepLinkHandler.parseOpen(uri))
        }
    }

    @Test
    fun `the text form of an app and of its database row names no login`() {
        listOf(app, app.toEntity()).map { it.toString() }.forEach {
            assertFalse(it, "proxyuser" in it || "pa'ss" in it)
        }
    }

    @Test
    fun `a backup brings the proxy back with its login`() = runTest {
        val sql = withDatabase { db ->
            db.webAppDao().insert(app.toEntity())
            DatabaseDump.export(db.openHelper.readableDatabase)
        }
        val restored = withDatabase { db ->
            DatabaseDump.restore(db.openHelper.writableDatabase, sql)
            db.webAppDao().getById(1L)
        }
        assertEquals(app.customProxy, restored?.toDomain()?.customProxy)
    }

    private suspend fun <T> withDatabase(block: suspend (AppDatabase) -> T): T {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        return try { block(db) } finally { db.close() }
    }
}
