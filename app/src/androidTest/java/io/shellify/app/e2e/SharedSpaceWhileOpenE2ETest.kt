package io.shellify.app.e2e

import android.content.Intent
import android.view.View
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.shellify.app.ShellifyApplication
import io.shellify.app.domain.model.Category
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.LockType
import io.shellify.app.domain.model.WebApp
import io.shellify.app.presentation.webview.AuthState
import io.shellify.app.presentation.webview.BackgroundNotificationService
import io.shellify.app.presentation.webview.WebViewActivity
import io.shellify.app.presentation.webview.WebViewViewModel
import io.shellify.app.util.FakeData
import io.shellify.app.util.LocalTestServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/**
 * An app that is still open in the background must change session when its partition changes, on
 * both engines. The server hands a login cookie to every client that arrives without one, so the
 * cookie of a page load tells which session it ran in.
 */
@RunWith(AndroidJUnit4::class)
class SharedSpaceWhileOpenE2ETest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app: ShellifyApplication
        get() = instrumentation.targetContext.applicationContext as ShellifyApplication
    private val logins = AtomicInteger()

    private val server = LocalTestServer { request ->
        val headers = buildMap {
            put("Cache-Control", "no-store")
            if (request.path == "/" && loginOf(request) == null) {
                put("Set-Cookie", "$LOGIN=${logins.incrementAndGet()}; Max-Age=3600; Path=/")
            }
        }
        LocalTestServer.Response(
            body = "<title>Login</title><script>fetch('$FINISHED'); setInterval(() => fetch('$TICK'), 500)</script>".toByteArray(),
            headers = headers,
        )
    }

    @Before
    fun setUp() = wipeDatabase()

    @After
    fun tearDown() {
        wipeDatabase()
        server.close()
    }

    @Test
    fun systemWebView_sharingToggled_changesSession() = sharingToggledChangesSession(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_sharingToggled_changesSession() = sharingToggledChangesSession(EngineType.GECKOVIEW)

    @Test
    fun systemWebView_categoryChanged_changesSession() = categoryChangedChangesSession(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_categoryChanged_changesSession() = categoryChangedChangesSession(EngineType.GECKOVIEW)

    @Test
    fun systemWebView_categoryDeleted_changesSession() = categoryDeletedChangesSession(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_categoryDeleted_changesSession() = categoryDeletedChangesSession(EngineType.GECKOVIEW)

    @Test
    fun systemWebView_recreatedAfterToggle_changesSession() = recreatedAfterToggleChangesSession(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_recreatedAfterToggle_changesSession() = recreatedAfterToggleChangesSession(EngineType.GECKOVIEW)

    @Test
    fun systemWebView_sharingToggledInBackground_stopsAtOnce() = sharingToggledInBackgroundStopsAtOnce(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_sharingToggledInBackground_stopsAtOnce() = sharingToggledInBackgroundStopsAtOnce(EngineType.GECKOVIEW)

    @Test
    fun systemWebView_unrelatedChange_keepsThePageOpen() = unrelatedChangeKeepsThePageOpen(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_unrelatedChange_keepsThePageOpen() = unrelatedChangeKeepsThePageOpen(EngineType.GECKOVIEW)

    @Test
    fun systemWebView_lockedApp_asksToUnlockAgain() = lockedAppAsksToUnlockAgain(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_lockedApp_asksToUnlockAgain() = lockedAppAsksToUnlockAgain(EngineType.GECKOVIEW)

    /** Keeps an app logged in for notifications after it was closed; it must not keep the old login. */
    @Test
    fun geckoView_backgroundNotifications_changeSession() {
        val category = saveCategory("Shared", sharedSpace = true)
        val saved = saveApp(EngineType.GECKOVIEW, category.id)
        val service = Intent(app, BackgroundNotificationService::class.java)
            .putExtra(BackgroundNotificationService.EXTRA_APP_ID, saved.id)

        ContextCompat.startForegroundService(app, service)
        try {
            assertNull("First login must be a new one", loginOf(awaitFinishedPage()))

            runBlocking { app.saveCategory(category.copy(sharedSpace = false)) }
            assertNull("The shared login must not follow the app", loginOf(awaitFinishedPage()))

            runBlocking { app.saveCategory(category) }
            assertEquals("The shared login must be back", "1", loginOf(awaitFinishedPage()))
        } finally {
            app.stopService(service)
        }
    }

    private fun sharingToggledChangesSession(engine: EngineType) {
        val category = saveCategory("Shared", sharedSpace = true)
        val saved = saveApp(engine, category.id)

        launch(saved).use { scenario ->
            assertNull("First login must be a new one", scenario.awaitLogin(category.sharedIsolationId))

            scenario.whileInBackground { app.saveCategory(category.copy(sharedSpace = false)) }
            assertNull("The shared login must not follow the app", scenario.awaitLogin(saved.isolationId))

            scenario.whileInBackground { app.saveCategory(category) }
            assertEquals("The shared login must be back", "1", scenario.awaitLogin(category.sharedIsolationId))
        }
    }

    private fun categoryChangedChangesSession(engine: EngineType) {
        val first = saveCategory("First", sharedSpace = true)
        val second = saveCategory("Second", sharedSpace = true)
        val saved = saveApp(engine, first.id)

        launch(saved).use { scenario ->
            assertNull(scenario.awaitLogin(first.sharedIsolationId))

            scenario.whileInBackground { app.saveWebApp(saved.copy(categoryId = second.id)) }
            assertNull("Another category has its own login", scenario.awaitLogin(second.sharedIsolationId))

            scenario.whileInBackground { app.saveWebApp(saved.copy(categoryId = null)) }
            assertNull("Outside a category the app is private", scenario.awaitLogin(saved.isolationId))
        }
    }

    private fun categoryDeletedChangesSession(engine: EngineType) {
        val category = saveCategory("Shared", sharedSpace = true)
        val saved = saveApp(engine, category.id)

        launch(saved).use { scenario ->
            assertNull(scenario.awaitLogin(category.sharedIsolationId))

            scenario.whileInBackground { app.deleteCategory(category) }
            assertNull("The shared login must not follow the app", scenario.awaitLogin(saved.isolationId))
        }
    }

    /** A recreation (rotation, dark mode) keeps the ViewModel, and with it the old partition. */
    private fun recreatedAfterToggleChangesSession(engine: EngineType) {
        val category = saveCategory("Shared", sharedSpace = true)
        val saved = saveApp(engine, category.id)

        launch(saved).use { scenario ->
            assertNull(scenario.awaitLogin(category.sharedIsolationId))

            val before = scenario.instanceId()

            scenario.moveToState(Lifecycle.State.CREATED)
            runBlocking { app.saveCategory(category.copy(sharedSpace = false)) }
            // Not scenario.recreate(): it brings the app to the front first, where it restarts by itself.
            scenario.onActivity { it.recreate() }
            waitUntil("must be recreated in the background") { scenario.instanceId() != before }
            scenario.moveToState(Lifecycle.State.RESUMED)
            assertNull("The shared login must not follow the app", scenario.awaitLogin(saved.isolationId))
        }
    }

    /** Until the user returns, the old session would go on with the old login, or without the new proxy. */
    private fun sharingToggledInBackgroundStopsAtOnce(engine: EngineType) {
        val category = saveCategory("Shared", sharedSpace = true)
        val saved = saveApp(engine, category.id)

        launch(saved).use { scenario ->
            scenario.awaitLogin(category.sharedIsolationId)
            scenario.moveToState(Lifecycle.State.CREATED)
            assertNotNull("The page must be running", server.awaitRequest("GET", TICK, timeoutSeconds = LOAD_SECONDS))

            runBlocking { app.saveCategory(category.copy(sharedSpace = false)) }
            waitUntil("the page must be hidden") { scenario.isContentHidden() }

            // Requests that were already on their way may still arrive.
            Thread.sleep(SETTLE_MS)
            server.clearRequests()
            assertNull("The old page must be gone", server.awaitRequest("GET", TICK, timeoutSeconds = QUIET_SECONDS))
        }
    }

    private fun lockedAppAsksToUnlockAgain(engine: EngineType) {
        runBlocking { app.passwordManager.setPassword("test-password") }
        val category = saveCategory("Shared", sharedSpace = true)
        val saved = saveApp(engine, category.id, LockType.PASSWORD)

        launch(saved).use { scenario ->
            scenario.awaitLockScreen()
            scenario.unlock()
            assertNull(scenario.awaitLogin(category.sharedIsolationId))

            scenario.moveToState(Lifecycle.State.CREATED)
            runBlocking { app.saveCategory(category.copy(sharedSpace = false)) }
            waitUntil("the old page must be hidden before the app is reopened") { scenario.isContentHidden() }

            scenario.moveToState(Lifecycle.State.RESUMED)
            waitUntil("must run in the private partition") { scenario.read { it?.sessionIsolationId } == saved.isolationId }
            scenario.awaitLockScreen()
            assertNull("Nothing may load while locked", server.awaitRequest("GET", "/", timeoutSeconds = QUIET_SECONDS))

            scenario.unlock()
            assertNull("The shared login must not follow the app", scenario.awaitLogin(saved.isolationId))
        }
    }

    private fun unrelatedChangeKeepsThePageOpen(engine: EngineType) {
        val category = saveCategory("Shared", sharedSpace = true)
        val saved = saveApp(engine, category.id)

        launch(saved).use { scenario ->
            scenario.awaitLogin(category.sharedIsolationId)
            val before = scenario.instanceId()

            scenario.whileInBackground {
                app.saveWebApp(saved.copy(name = "Renamed"))
                app.saveCategory(category.copy(name = "Renamed"))
            }

            assertNull("The page must not reload", server.awaitRequest("GET", "/", timeoutSeconds = QUIET_SECONDS))
            assertEquals(before, scenario.instanceId())
        }
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun launch(webApp: WebApp): ActivityScenario<WebViewActivity> {
        val intent = Intent(app, WebViewActivity::class.java).putExtra(WebViewActivity.EXTRA_APP_ID, webApp.id)
        return ActivityScenario.launch(intent)
    }

    /** Same as leaving the app, changing a setting on the home screen and opening the app again. */
    private fun ActivityScenario<WebViewActivity>.whileInBackground(change: suspend () -> Unit) {
        moveToState(Lifecycle.State.CREATED)
        runBlocking { change() }
        moveToState(Lifecycle.State.RESUMED)
    }

    /** Waits for a page load in the partition [isolationId] and returns the login it was sent with. */
    private fun ActivityScenario<WebViewActivity>.awaitLogin(isolationId: String): String? {
        waitUntil("must run in $isolationId") { read { it?.sessionIsolationId } == isolationId }
        val request = awaitPage()
        // Older devices save the cookies of finished pages only.
        waitUntil("page must finish") { read { it?.uiState?.value?.isPageLoaded } == true }
        return loginOf(request)
    }

    private fun awaitPage(): LocalTestServer.Request {
        val request = server.awaitRequest("GET", "/", timeoutSeconds = LOAD_SECONDS)
        assertNotNull("Page must load", request)
        return checkNotNull(request)
    }

    /**
     * The server sees a request before the engine has stored the login of its answer, so a session that is
     * closed at once loses it. Only a script of the page can tell here that the answer has arrived.
     */
    private fun awaitFinishedPage(): LocalTestServer.Request {
        val request = awaitPage()
        assertNotNull("Page must finish", server.awaitRequest("GET", FINISHED, timeoutSeconds = LOAD_SECONDS))
        return request
    }

    /** The ViewModel is created only after the app was read from the database, so it may be missing. */
    private fun <T> ActivityScenario<WebViewActivity>.read(block: (WebViewViewModel?) -> T): T? {
        var result: T? = null
        onActivity { activity ->
            result = block(runCatching { ViewModelProvider(activity)[WebViewViewModel::class.java] }.getOrNull())
        }
        return result
    }

    private fun ActivityScenario<WebViewActivity>.awaitLockScreen() =
        waitUntil("must be locked") { read { it?.uiState?.value?.authState } is AuthState.PasswordRequired }

    private fun ActivityScenario<WebViewActivity>.unlock() {
        read { it?.onPasswordVerified() }
    }

    private fun ActivityScenario<WebViewActivity>.isContentHidden(): Boolean {
        var isHidden = false
        onActivity { isHidden = it.findViewById<View>(android.R.id.content).visibility != View.VISIBLE }
        return isHidden
    }

    private fun ActivityScenario<WebViewActivity>.instanceId(): Int {
        var id = 0
        onActivity { id = System.identityHashCode(it) }
        return id
    }

    private fun loginOf(request: LocalTestServer.Request): String? =
        request.headers["cookie"]?.split(";")?.map { it.trim() }
            ?.firstOrNull { it.startsWith("$LOGIN=") }?.substringAfter('=')

    private fun wipeDatabase() = runBlocking {
        app.deleteAllApps()
        app.deleteAllCategories()
        app.passwordManager.clearPassword()
    }

    private fun saveCategory(name: String, sharedSpace: Boolean): Category = runBlocking {
        val category = Category(name = name, sharedSpace = sharedSpace)
        category.copy(id = app.saveCategory(category))
    }

    private fun saveApp(engine: EngineType, categoryId: Long, lockType: LockType = LockType.NONE): WebApp = runBlocking {
        if (engine == EngineType.GECKOVIEW) {
            assumeTrue("GeckoView runtime not installed", app.geckoEngineManager.isInstalled())
            app.injectAndLoadGeckoView()
        }
        val webApp = FakeData.webApp(name = "Login", url = "${server.baseUrl}/", categoryId = categoryId)
            .copy(isolationId = UUID.randomUUID().toString(), engineType = engine, lockType = lockType)
        webApp.copy(id = app.saveWebApp(webApp))
    }

    private fun waitUntil(message: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(POLL_MS)
        }
        assertTrue(message, condition())
    }

    private companion object {
        const val LOGIN = "login"
        const val FINISHED = "/finished"
        const val TICK = "/tick"
        const val SETTLE_MS = 2_000L
        const val LOAD_SECONDS = 30L
        const val QUIET_SECONDS = 5L
        const val TIMEOUT_MS = 30_000L
        const val POLL_MS = 100L
    }
}
