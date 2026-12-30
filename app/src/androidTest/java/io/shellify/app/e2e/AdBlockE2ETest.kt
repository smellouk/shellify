package io.shellify.app.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.mockk.mockk
import io.shellify.app.core.adblock.AdBlocker
import io.shellify.app.core.engine.BrowserEngine
import io.shellify.app.core.engine.SystemWebViewEngine
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.WebApp
import io.shellify.app.util.LocalTestServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The ad-block switch and the rules of an app decide what its pages may load in the System WebView.
 *
 * The page tries to load a few things and reports the result to a local server, so no network is needed.
 */
@RunWith(AndroidJUnit4::class)
class AdBlockE2ETest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val loadedPaths = CopyOnWriteArrayList<String>()
    private val server = LocalTestServer { request ->
        loadedPaths += request.path
        LocalTestServer.Response(if (request.path == "/") PAGE.toByteArray() else ByteArray(0))
    }
    private val adBlocker = AdBlocker()
    private val engines = mutableListOf<BrowserEngine>()

    @After
    fun tearDown() {
        onMain { engines.forEach { it.destroy() } }
        server.close()
    }

    @Test
    fun systemWebView_blocksSubdomainsAndPathsOfTheAppsOwnRules() {
        val webApp = webApp().copy(adBlockCustomRules = listOf("||$FAKE_AD_DOMAIN^", OWN_PATH))
        val engine = open(webApp)
        assertEquals("a blocked host answers with an empty file", "blocked", load(engine))
        assertAdLoaded(false)

        onMain { engine.applyAdBlock(webApp.copy(adBlockEnabled = false)) }
        assertEquals("a host that does not exist", "failed", load(engine))
        assertAdLoaded(true)

        onMain { engine.applyAdBlock(webApp) }
        assertEquals("blocked", load(engine))
        assertAdLoaded(false)
    }

    @Test
    fun systemWebView_rulesOfOneAppDoNotReachAnother() {
        open(webApp().copy(adBlockCustomRules = listOf(OWN_PATH))).also(::load)
        assertAdLoaded(false)
        open(webApp()).also(::load)
        assertAdLoaded(true)
    }

    private fun open(webApp: WebApp): BrowserEngine {
        val engine = SystemWebViewEngine(adBlocker)
        engines += engine
        onMain {
            engine.createView(context, webApp, mockk(relaxed = true))
            engine.applyAdBlock(webApp)
        }
        return engine
    }

    /** Returns what became of the request to the fake ad domain, once the page has tried everything. */
    private fun load(engine: BrowserEngine): String? {
        loadedPaths.clear()
        onMain { engine.loadUrl("${server.baseUrl}/") }
        return checkNotNull(server.awaitRequest("POST", "/done", TIMEOUT_S)) { "the page did not finish" }.bodyText
    }

    private fun assertAdLoaded(isExpected: Boolean) =
        assertEquals("the ad was requested: $loadedPaths", isExpected, loadedPaths.any { it.startsWith(OWN_PATH) })

    private fun webApp() = WebApp(name = "ad-block-test", url = "${server.baseUrl}/", engineType = EngineType.SYSTEM_WEBVIEW)

    private fun onMain(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private companion object {
        const val TIMEOUT_S = 30L

        /** Never resolves, so only a blocker can make a request to it succeed. Asked over HTTPS: plain HTTP is stopped before the blocker. */
        const val FAKE_AD_DOMAIN = "blocked.invalid"

        /** Blocked only by a rule of the app itself. */
        const val OWN_PATH = "/test-promo/"

        const val PAGE = """<!doctype html><script>
            const image = new Promise(done => {
              const ad = new Image();
              ad.onload = ad.onerror = done;
              ad.src = '${OWN_PATH}ad.png?' + Math.random();
            });
            const host = fetch('https://sub.$FAKE_AD_DOMAIN/ad.js', { mode: 'no-cors' }).then(() => 'blocked', () => 'failed');
            Promise.all([host, image]).then(([result]) => fetch('/done', { method: 'POST', body: result }));
            </script>"""
    }
}
