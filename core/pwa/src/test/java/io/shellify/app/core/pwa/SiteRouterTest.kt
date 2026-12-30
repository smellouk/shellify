package io.shellify.app.core.pwa

import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.model.WebApp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.net.InetSocketAddress

class SiteRouterTest {

    private class FakeTor(private val port: Int?) : TorAccess {
        val events = mutableListOf<String>()
        private var lease: Any? = null

        override suspend fun awaitPort(lease: Any, keepIdentity: Boolean): Int? {
            this.lease = lease
            events += "open keepIdentity=$keepIdentity"
            return port
        }

        override fun release(lease: Any) {
            events += if (lease === this.lease) "release" else "release of another lease"
        }
    }

    private val torApp = WebApp(name = "Tor", url = "https://site.test", useTor = true)

    private suspend fun SiteRouter.port(app: WebApp?): Int? =
        route(app) { ((it as? SiteRoute.Tor)?.proxy?.address() as? InetSocketAddress)?.port }

    @Test
    fun `an app without Tor and a new app go directly and leave Tor alone`() = runBlocking {
        val tor = FakeTor(port = 9050)

        assertEquals(null, SiteRouter(tor).port(torApp.copy(useTor = false)))
        assertEquals(null, SiteRouter(tor).port(app = null))
        assertEquals(emptyList<String>(), tor.events)
    }

    @Test
    fun `a Tor app uses the reported port and its own identity setting, and lets go of Tor afterwards`() = runBlocking {
        val tor = FakeTor(port = 4711)

        assertEquals(4711, SiteRouter(tor).port(torApp))
        assertEquals(4711, SiteRouter(tor).port(torApp.copy(preserveTorIdentity = true)))
        assertEquals(listOf("open keepIdentity=false", "release", "open keepIdentity=true", "release"), tor.events)
    }

    @Test
    fun `an app with a proxy gets it, and Tor wins over it`() = runBlocking {
        val proxy = CustomProxy(ProxyType.HTTP, "proxy.test", 8080, "me", "secret")
        val tor = FakeTor(port = 9050)

        assertEquals(SiteRoute.Custom(proxy), SiteRouter(tor).route(torApp.copy(useTor = false, customProxy = proxy)) { it })
        assertEquals(emptyList<String>(), tor.events)
        assertEquals(9050, SiteRouter(tor).port(torApp.copy(customProxy = proxy)))
    }

    @Test
    fun `nothing is requested for a Tor app without Tor`() {
        val tor = FakeTor(port = null)
        var hasRequested = false

        listOf(SiteRouter(tor), SiteRouter()).forEach { router ->
            assertThrows(TorUnavailableException::class.java) { runBlocking { router.route(torApp) { hasRequested = true } } }
        }

        assertFalse(hasRequested)
        assertEquals(listOf("open keepIdentity=false", "release"), tor.events)
    }

    @Test
    fun `cancelling lets go of Tor`() = runBlocking {
        val tor = FakeTor(port = 9050)
        val started = CompletableDeferred<Unit>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            SiteRouter(tor).route(torApp) {
                started.complete(Unit)
                awaitCancellation()
            }
        }
        started.await()

        job.cancelAndJoin()

        assertEquals("release", tor.events.last())
    }
}
