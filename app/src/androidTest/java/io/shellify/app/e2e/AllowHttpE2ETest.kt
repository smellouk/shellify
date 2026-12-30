package io.shellify.app.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.mockk.every
import io.mockk.mockk
import io.shellify.app.core.adblock.AdBlocker
import io.shellify.app.core.engine.BrowserEngine
import io.shellify.app.core.engine.BrowserEngineCallback
import io.shellify.app.core.engine.SystemWebViewEngine
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.WebApp
import io.shellify.app.util.LocalTestServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * Android allows plain HTTP for all of Shellify, so only the engine keeps an app without the switch from using it.
 *
 * 0.0.0.0 reaches the same local server as 127.0.0.1, but does not count as this device, so no network is needed.
 */
@RunWith(AndroidJUnit4::class)
class AllowHttpE2ETest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val loadedPaths = CopyOnWriteArrayList<String>()
    private val server: LocalTestServer = LocalTestServer { request ->
        loadedPaths += request.path
        when (request.path) {
            LINKING_PAGE -> LocalTestServer.Response("<script>location.href = '${blockedAddress(PLAIN_PAGE)}'</script>".toByteArray())
            REDIRECT -> LocalTestServer.Response(status = "302 Found", headers = mapOf("Location" to blockedAddress(PLAIN_PAGE)))
            else -> LocalTestServer.Response("<p>page</p>".toByteArray())
        }
    }
    private val blocked = Semaphore(0)
    private val left = Semaphore(0)
    private val callback = mockk<BrowserEngineCallback>(relaxed = true) {
        every { onError(BrowserEngine.ERROR_HTTP_BLOCKED, any()) } answers { blocked.release() }
        every { onBlockedPageLeft() } answers { left.release() }
    }
    private val engine = SystemWebViewEngine(AdBlocker())

    @After
    fun tearDown() {
        onMain { engine.destroy() }
        server.close()
    }

    private fun blockedAddress(path: String) = server.baseUrl.replace("127.0.0.1", "0.0.0.0") + path

    @Test
    fun httpPage_isRequestedOnlyOnceTheAppAllowsIt() {
        open(blockedAddress(PLAIN_PAGE))
        assertBlocked()

        onMain {
            engine.applyAllowHttp(webApp(allowHttp = true))
            engine.reload()
        }
        assertNotNull(server.awaitRequest("GET", PLAIN_PAGE, TIMEOUT_S))
    }

    @Test
    fun httpLink_isStopped_andBackReturnsToThePage() {
        open(server.baseUrl + LINKING_PAGE)
        assertBlocked()

        onMain {
            assertTrue(engine.canGoBack())
            engine.goBack()
            assertEquals(server.baseUrl + LINKING_PAGE, engine.getCurrentUrl())
        }
        assertTrue(left.tryAcquire(TIMEOUT_S, TimeUnit.SECONDS))
    }

    @Test
    fun redirectToHttp_isStopped() {
        open(server.baseUrl + REDIRECT)
        assertBlocked()
    }

    private fun open(url: String) = onMain {
        engine.createView(instrumentation.targetContext, webApp(allowHttp = false), callback)
        engine.loadUrl(url)
    }

    private fun assertBlocked() {
        assertTrue("the page was not stopped", blocked.tryAcquire(TIMEOUT_S, TimeUnit.SECONDS))
        assertFalse("the page was requested: $loadedPaths", PLAIN_PAGE in loadedPaths)
    }

    private fun webApp(allowHttp: Boolean) =
        WebApp(name = "http-test", url = server.baseUrl, engineType = EngineType.SYSTEM_WEBVIEW, allowHttp = allowHttp)

    private fun onMain(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private companion object {
        const val TIMEOUT_S = 15L
        const val PLAIN_PAGE = "/plain"
        const val LINKING_PAGE = "/linking"
        const val REDIRECT = "/redirect"
    }
}
