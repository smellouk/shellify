package io.shellify.app.e2e

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import io.shellify.app.ShellifyApplication
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.NotificationPermission
import io.shellify.app.domain.model.WebApp
import io.shellify.app.presentation.webview.WebViewActivity
import io.shellify.app.presentation.webview.WebViewServiceProvider
import io.shellify.app.util.LocalTestServer
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import io.shellify.core.ui.R as CoreUiR

/**
 * A site replaces and closes its own notifications on both real engines. The page takes one step per tap,
 * and the test reads what Android shows.
 *
 * GeckoView tests skip where the Gecko runtime is not installed, as in [WebViewPopupE2ETest].
 */
@RunWith(AndroidJUnit4::class)
class WebViewNotificationE2ETest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext
    private val app get() = context.applicationContext as ShellifyApplication
    private val notifications get() = context.getSystemService(NotificationManager::class.java)
    private val server = LocalTestServer { LocalTestServer.Response(PAGE.toByteArray()) }
    private var appId = 0L

    @get:Rule
    val permission: GrantPermissionRule =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
        else GrantPermissionRule.grant()

    @After
    fun tearDown() {
        server.close()
        // By group, which includes the summary.
        val groups = ownNotifications().map { it.notification.group }.toSet()
        notifications.activeNotifications.filter { it.notification.group in groups }.forEach { notifications.cancel(it.tag, it.id) }
        if (appId != 0L) runBlocking { app.getWebAppById(appId)?.let { app.deleteWebApp(it) } }
    }

    @Test
    fun systemWebView_siteReplacesAndClosesNotifications() = siteReplacesAndClosesNotifications(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_siteReplacesAndClosesNotifications() = siteReplacesAndClosesNotifications(EngineType.GECKOVIEW)

    private fun siteReplacesAndClosesNotifications(engine: EngineType) = open(engine).use { scenario ->
        tapUntilShown(scenario, "tagged 1", "untagged 1", "untagged 2")
        tapUntilShown(scenario, "tagged 2", "untagged 1", "untagged 2")
        tapUntilShown(scenario, "tagged 2", "untagged 2")
        tapUntilShown(scenario, "untagged 2")
    }

    private fun open(engine: EngineType): ActivityScenario<WebViewActivity> {
        if (engine == EngineType.GECKOVIEW) {
            val provider = context.applicationContext as WebViewServiceProvider
            assumeTrue("GeckoView runtime not installed", provider.geckoEngineManager.isInstalled())
            provider.injectAndLoadGeckoView()
        }
        // Saved for real: the history refuses notifications of an app that does not exist.
        appId = runBlocking {
            app.saveWebApp(
                WebApp(
                    name = context.getString(CoreUiR.string.test_app_name),
                    url = "${server.baseUrl}/",
                    isolationId = UUID.randomUUID().toString(),
                    engineType = engine,
                    notificationPermission = NotificationPermission.GRANTED,
                ),
            )
        }
        val intent = Intent(context, WebViewActivity::class.java).putExtra(WebViewActivity.EXTRA_APP_ID, appId)
        val scenario = ActivityScenario.launch<WebViewActivity>(intent)
        assertNotNull("Page must load", server.awaitRequest("GET", "/", timeoutSeconds = 30))
        return scenario
    }

    private fun ownNotifications() = notifications.activeNotifications.filter { it.tag.orEmpty().startsWith("web:$appId:") }

    private fun shownTitles(): List<String> =
        ownNotifications().map { it.notification.extras.getString(Notification.EXTRA_TITLE).orEmpty() }.sorted()

    /** Repeated because a tap before the page is laid out is lost. The page ignores taps until its last step has settled. */
    private fun tapUntilShown(scenario: ActivityScenario<WebViewActivity>, vararg titles: String) {
        val expected = titles.sorted()
        repeat(TAP_ATTEMPTS) {
            tapCenter(scenario)
            repeat(CHECKS_PER_TAP) {
                if (shownTitles() == expected) {
                    SystemClock.sleep(STEP_PAUSE_MS)
                    return
                }
                SystemClock.sleep(CHECK_INTERVAL_MS)
            }
        }
        assertTrue("Expected $expected but Android shows ${shownTitles()}", shownTitles() == expected)
    }

    private fun tapCenter(scenario: ActivityScenario<WebViewActivity>) {
        var x = 0f
        var y = 0f
        scenario.onActivity {
            x = it.window.decorView.width / 2f
            y = it.window.decorView.height / 2f
        }
        val down = SystemClock.uptimeMillis()
        instrumentation.sendPointerSync(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, y, 0))
        instrumentation.sendPointerSync(MotionEvent.obtain(down, down + TAP_LENGTH_MS, MotionEvent.ACTION_UP, x, y, 0))
    }

    private companion object {
        const val TAP_ATTEMPTS = 5
        const val CHECKS_PER_TAP = 25
        const val CHECK_INTERVAL_MS = 200L
        const val TAP_LENGTH_MS = 50L
        const val STEP_PAUSE_MS = 500L

        // System WebView gets window.Notification only once the page has finished loading.
        val PAGE = """
            <!doctype html><meta name=viewport content='width=device-width'>
            <button id=b style='position:fixed;inset:0;width:100%;height:100%'>Next</button>
            <script>
            var tagged, untagged;
            var steps = [
              function() {
                tagged = new Notification('tagged 1', { tag: 'chat' });
                untagged = new Notification('untagged 1');
                new Notification('untagged 2');
              },
              function() { tagged = new Notification('tagged 2', { tag: 'chat' }); },
              function() { untagged.close(); },
              function() { tagged.close(); }
            ];
            b.onclick = function() {
              if (!window.Notification) return;
              Notification.requestPermission().then(function(p) { if (p === 'granted' && steps.length) steps.shift()(); });
            };
            </script>
        """.trimIndent()
    }
}
