package io.shellify.app.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.mockk.mockk
import io.shellify.app.ShellifyApplication
import io.shellify.app.core.engine.AdBlockAddon
import io.shellify.app.core.engine.AdBlockAddonState
import io.shellify.app.core.engine.AdBlockFailure
import io.shellify.app.core.engine.GeckoViewEngine
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.WebApp
import io.shellify.app.util.LocalTestServer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The ad blocker add-ons in a real Gecko. They come from Mozilla, so this skips without the GeckoView
 * runtime (CI), without a network, and once a Tor app was used in this process.
 */
@RunWith(AndroidJUnit4::class)
class AdBlockAddonE2ETest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as ShellifyApplication
    private val addons get() = app.geckoEngineManager.adBlockAddons
    private val loadedPaths = CopyOnWriteArrayList<String>()
    private val server = LocalTestServer { request ->
        loadedPaths += request.path
        LocalTestServer.Response(if (request.path == "/") PAGE.toByteArray() else ByteArray(0))
    }
    private val engines = mutableListOf<GeckoViewEngine>()

    @Before
    fun setUp() {
        assumeTrue("GeckoView runtime not installed", app.geckoEngineManager.isInstalled())
        assumeFalse("a Tor app was used in this process", app.geckoEngineManager.torRouting.isTor.value)
        assumeTrue("an ad blocker is installed already", addons.state.value.installed.isEmpty())
        app.injectAndLoadGeckoView()
    }

    @After
    fun tearDown() {
        onMain { engines.forEach { it.destroy() } }
        if (app.geckoEngineManager.isInstalled()) {
            addons.state.value.installed.keys.forEach { addon ->
                onMain { addons.remove(addon) }
                awaitIdle()
            }
        }
        server.close()
    }

    @Test
    fun addonFollowsTheAppInFront() {
        choose(AdBlockAddon.UBLOCK_ORIGIN)
        val blockingApp = webApp()
        val plainApp = webApp().copy(adBlockEnabled = false)

        val blocking = open(blockingApp)
        assertAdLoads(blocking, false)
        val plain = open(plainApp)
        assertAdLoads(plain, true)

        // Quick switching: only the last one in front counts.
        onMain {
            blocking.applyAdBlock(blockingApp)
            plain.applyAdBlock(plainApp)
            blocking.applyAdBlock(blockingApp)
        }
        assertAdLoads(blocking, false)
    }

    @Test
    fun switchTurnsTheAddonOffAndOn_andTheBuiltInBlockerTakesOver() {
        choose(AdBlockAddon.UBLOCK_ORIGIN)
        val blockingApp = webApp()
        val engine = open(blockingApp)
        assertAdLoads(engine, false)

        // It also has to start again in the process in which it was installed.
        onMain { engine.applyAdBlock(blockingApp.copy(adBlockEnabled = false)) }
        assertAdLoads(engine, true)
        onMain { engine.applyAdBlock(blockingApp) }
        assertAdLoads(engine, false)

        choose(null)
        assertAdLoads(engine, true)
    }

    @Test
    fun incognitoAppNeverGetsTheAddon() {
        choose(AdBlockAddon.UBLOCK_ORIGIN)
        assertAdLoads(open(webApp().copy(alwaysIncognito = true)), true)
    }

    private fun choose(addon: AdBlockAddon?) {
        onMain { addons.choose(addon) }
        val state = awaitIdle()
        assumeFalse("no connection to Mozilla", state.failure?.reason == AdBlockFailure.NETWORK)
        assertNull(state.failure)
        assertEquals(addon, state.choice)
    }

    private fun awaitIdle(): AdBlockAddonState =
        runBlocking { withTimeout(INSTALL_TIMEOUT_MS) { addons.state.first { it.work == null } } }

    private fun open(webApp: WebApp): GeckoViewEngine {
        val engine = GeckoViewEngine(app, app.geckoEngineManager)
        engines += engine
        onMain {
            engine.createView(app, webApp, mockk(relaxed = true))
            engine.applyAdBlock(webApp)
        }
        return engine
    }

    // An add-on that has just been turned on needs a moment to read its lists, so the page is asked again.
    private fun assertAdLoads(engine: GeckoViewEngine, isExpected: Boolean) {
        val isAsExpected = (1..ATTEMPTS).any {
            loadedPaths.clear()
            onMain { engine.loadUrl("${server.baseUrl}/") }
            checkNotNull(server.awaitRequest("POST", "/done", TIMEOUT_S)) { "the page did not finish" }
            loadedPaths.any { it.startsWith(AD_PATH) } == isExpected
        }
        assertEquals("the ad was requested: $loadedPaths", true, isAsExpected)
    }

    private fun webApp() = WebApp(name = "add-on-test", url = "${server.baseUrl}/", engineType = EngineType.GECKOVIEW)

    private fun onMain(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private companion object {
        const val TIMEOUT_S = 30L
        const val INSTALL_TIMEOUT_MS = 180_000L
        const val ATTEMPTS = 10

        /** Blocked on any site by uBlock Origin's default lists, and not by Gecko's own. */
        const val AD_PATH = "/ads/banners/"

        const val PAGE = """<!doctype html><script>
            const ad = new Image();
            ad.onload = ad.onerror = () => setTimeout(() => fetch('/done', { method: 'POST', body: '' }), 500);
            ad.src = '${AD_PATH}ad.png?' + Math.random();
            </script>"""
    }
}
