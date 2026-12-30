package io.shellify.app.e2e

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import io.shellify.app.ShellifyApplication
import io.shellify.app.core.engine.BrowserEngine
import io.shellify.app.core.engine.BrowserEngineCallback
import io.shellify.app.core.engine.TorState
import io.shellify.app.core.engine.installedChromeVersion
import io.shellify.app.domain.model.Category
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.LockType
import io.shellify.app.domain.model.UserAgentMode
import io.shellify.app.domain.model.WebApp
import io.shellify.app.presentation.linkdispatcher.LinkDispatcherActivity
import io.shellify.app.presentation.webview.WebViewActivity
import io.shellify.app.presentation.webview.WebViewViewModel
import io.shellify.app.util.FakeData
import io.shellify.app.util.LocalTestServer
import io.shellify.core.ui.R as CoreUiR
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * A link shared to Shellify that matches a saved app opens that app, with all its settings.
 *
 * Most tests record what the engine is asked to do, so they need neither a network nor the GeckoView
 * runtime. The `realEngine` tests check what a page really sends.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class OpenLinkInSavedAppE2ETest {

    @get:Rule
    val composeTestRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext
    private val shellify get() = context.applicationContext as ShellifyApplication

    private class Load(val url: String, val torState: TorState, val isolationId: String?)

    private val openedApps = LinkedBlockingQueue<WebApp>()
    private val loads = LinkedBlockingQueue<Load>()
    private val savedIds = mutableListOf<Long>()
    private val savedCategories = mutableListOf<Category>()
    private val liveActivities = CopyOnWriteArrayList<Activity>()
    private val webViewActivities = LinkedBlockingQueue<WebViewActivity>()
    private val lifecycleCallback = ActivityLifecycleCallback { activity, stage ->
        if (activity !is WebViewActivity) return@ActivityLifecycleCallback
        when (stage) {
            Stage.CREATED -> {
                liveActivities += activity
                webViewActivities += activity
            }
            Stage.DESTROYED -> liveActivities -= activity
            else -> Unit
        }
    }

    @Before
    fun setUp() {
        instrumentation.runOnMainSync {
            ActivityLifecycleMonitorRegistry.getInstance().addLifecycleCallback(lifecycleCallback)
        }
        WebViewActivity.engineFactory = { RecordingEngine() }
    }

    @After
    fun tearDown() {
        closeActivities()
        instrumentation.runOnMainSync {
            ActivityLifecycleMonitorRegistry.getInstance().removeLifecycleCallback(lifecycleCallback)
        }
        WebViewActivity.engineFactory = null
        runBlocking {
            savedIds.forEach { id -> shellify.getWebAppById(id)?.let { shellify.deleteWebApp(it) } }
            savedCategories.forEach { shellify.deleteCategory(it) }
            shellify.passwordManager.clearPassword()
        }
    }

    // ── Settings of the saved app ───────────────────────────────────────────────

    @Test
    fun link_opensTheSavedApp_withItsIsolationEngineAndAdBlock() {
        val app = save(app().copy(engineType = EngineType.GECKOVIEW, adBlockEnabled = false))
        shareLink(LINK)

        val opened = awaitOpenedApp()
        assertEquals(app.id, opened.id)
        assertEquals(app.isolationId, opened.isolationId)
        assertEquals(EngineType.GECKOVIEW, opened.engineType)
        assertEquals(false, opened.adBlockEnabled)
        assertEquals(LINK, awaitLoad().url)
        assertNull("Only the link may load", loads.poll(QUIET_SECONDS, TimeUnit.SECONDS))
        assertEquals("The link must not become the app's address", HOME, runBlocking { shellify.getWebAppById(app.id) }?.url)
    }

    @Test
    fun link_opensAnIncognitoApp_inAThrowawayProfile() {
        val app = save(app().copy(alwaysIncognito = true))
        shareLink(LINK)

        val opened = awaitOpenedApp()
        assertEquals(app.id, opened.id)
        assertTrue(opened.alwaysIncognito)
        assertNotEquals("Incognito must not use the stored profile", app.isolationId, opened.isolationId)
        assertEquals(LINK, awaitLoad().url)
    }

    /** Holds on any device: without a network or a working Tor daemon nothing is loaded at all. */
    @Test
    fun link_forATorApp_loadsNothingBeforeTorIsReady() {
        save(app().copy(engineType = EngineType.GECKOVIEW, useTor = true))
        try {
            shareLink(LINK)
            assertTrue("The app must open as a Tor app", awaitOpenedApp().useTor)

            val load = loads.poll(TOR_WATCH_SECONDS, TimeUnit.SECONDS) ?: return
            assertEquals(LINK, load.url)
            assertEquals("Requested before Tor was ready", TorState.Ready, load.torState)
        } finally {
            shellify.torManager.forceStop()
        }
    }

    @Test
    fun link_forALockedApp_loadsOnlyAfterUnlocking() {
        runBlocking { shellify.passwordManager.setPassword(PASSWORD) }
        save(app().copy(lockType = LockType.PASSWORD))
        shareLink(LINK)
        awaitOpenedApp()
        assertNull("Nothing may load while locked", loads.poll(QUIET_SECONDS, TimeUnit.SECONDS))

        unlock()
        assertEquals(LINK, awaitLoad().url)
    }

    // ── App already open ────────────────────────────────────────────────────────

    @Test
    fun link_forAnOpenApp_loadsInTheSameSession() {
        val app = save(app())
        openApp(app)
        assertEquals(HOME, awaitLoad().url)
        val activity = awaitActivity()

        shareLink(LINK)
        assertEquals(LINK, awaitLoad().url)
        assertEquals("No second session of the same app", listOf<Activity>(activity), liveActivities.toList())
        assertEquals("The engine must be reused", 1, openedApps.size)
    }

    @Test
    fun link_forAnOpenLockedApp_waitsForTheUnlock() {
        runBlocking { shellify.passwordManager.setPassword(PASSWORD) }
        val app = save(app().copy(lockType = LockType.PASSWORD))
        openApp(app)
        awaitOpenedApp()
        composeTestRule.waitUntilExactlyOneExists(hasSetTextAction(), WAIT_MS)

        shareLink(LINK)
        assertNull("Nothing may load while locked", loads.poll(QUIET_SECONDS, TimeUnit.SECONDS))
        unlock()
        assertEquals(LINK, awaitLoad().url)
        assertNull("Only the link may load", loads.poll(QUIET_SECONDS, TimeUnit.SECONDS))
    }

    // ── Recreation and deleted apps ─────────────────────────────────────────────

    @Test
    fun recreatedActivity_doesNotLoadTheLinkAgain() {
        save(app())
        shareLink(LINK)
        assertEquals(LINK, awaitLoad().url)
        val activity = awaitActivity()

        instrumentation.runOnMainSync { activity.recreate() }
        assertEquals("A new engine starts at the app's own address", HOME, awaitLoad().url)
        assertNull(loads.poll(QUIET_SECONDS, TimeUnit.SECONDS))
    }

    @Test
    fun deletedApp_closesWithoutOpeningAnything() {
        val app = save(app())
        runBlocking { shellify.deleteWebApp(app) }
        openApp(app)

        awaitActivity()
        waitUntil("the activity to close") { liveActivities.isEmpty() }
        assertTrue(openedApps.isEmpty())
        assertTrue(loads.isEmpty())
    }

    // ── The app moves to another partition ──────────────────────────────────────

    @Test
    fun openedLink_movesToTheNewPartition_once() {
        val category = saveSharedCategory()
        val app = save(app().copy(categoryId = category.id))
        shareLink(LINK)
        val shared = awaitLoad()
        assertEquals(LINK, shared.url)
        assertEquals("The link must open in the shared partition", category.sharedIsolationId, shared.isolationId)

        stopSharing(category)
        val private = awaitLoad()
        assertEquals("The link must open again", LINK, private.url)
        assertEquals("The link must open in the app's own partition", app.isolationId, private.isolationId)
        assertNull("Only the link may load, once", loads.poll(QUIET_SECONDS, TimeUnit.SECONDS))
    }

    /** The link waits for the unlock, across the restart into the new partition. */
    @Test
    fun waitingLink_opensInTheNewPartition_afterUnlocking() {
        runBlocking { shellify.passwordManager.setPassword(PASSWORD) }
        val category = saveSharedCategory()
        val app = save(app().copy(categoryId = category.id, lockType = LockType.PASSWORD))
        shareLink(LINK)
        awaitOpenedApp()

        stopSharing(category)
        waitUntil("the app to run in its own partition") { openedApps.last().isolationId == app.isolationId }
        assertNull("Nothing may load while locked", loads.poll(QUIET_SECONDS, TimeUnit.SECONDS))

        unlock()
        val load = awaitLoad()
        assertEquals(LINK, load.url)
        assertEquals(app.isolationId, load.isolationId)
        assertNull("Only the link may load, once", loads.poll(QUIET_SECONDS, TimeUnit.SECONDS))
    }

    /** The page of the old partition is hidden by then; a new link must not bring it back. */
    @Test
    fun link_afterTheAppLeftItsPartition_loadsOnlyInTheNewOne() {
        val category = saveSharedCategory()
        val app = save(app().copy(categoryId = category.id))
        openApp(app)
        assertEquals(HOME, awaitLoad().url)
        val old = awaitActivity()
        goHome(old)

        stopSharing(category)
        waitUntil("the old page to be hidden") { isContentHidden(old) }
        assertNull("Nothing may load in the background", loads.poll(QUIET_SECONDS, TimeUnit.SECONDS))

        shareLink(LINK)
        val load = awaitLoad()
        assertEquals(LINK, load.url)
        assertEquals("The old partition must not see the link", app.isolationId, load.isolationId)
        assertTrue("The old page must stay hidden", isContentHidden(old))
        assertNull("Only the link may load, once", loads.poll(QUIET_SECONDS, TimeUnit.SECONDS))
    }

    // ── Real engines ────────────────────────────────────────────────────────────

    @Test
    fun systemWebView_realEngine_linkKeepsTheSessionOfTheOpenApp() = realEngineKeepsSession(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_realEngine_linkKeepsTheSessionOfTheOpenApp() {
        assumeTrue("GeckoView runtime not installed", shellify.geckoEngineManager.isInstalled())
        shellify.injectAndLoadGeckoView()
        realEngineKeepsSession(EngineType.GECKOVIEW)
    }

    private fun realEngineKeepsSession(engine: EngineType) {
        WebViewActivity.engineFactory = null
        LocalTestServer { request ->
            val headers = if (request.path == "/") mapOf("Set-Cookie" to "session=saved-app; Path=/") else emptyMap()
            LocalTestServer.Response(PAGE.toByteArray(), headers = headers)
        }.use { server ->
            val app = save(realEngineApp(engine).copy(url = server.baseUrl + "/"))
            openApp(app)
            assertNotNull("The app must load", server.awaitRequest("GET", "/", timeoutSeconds = REAL_ENGINE_SECONDS))

            shareLink(server.baseUrl + "/linked")
            val linked = server.awaitRequest("GET", "/linked", timeoutSeconds = REAL_ENGINE_SECONDS)
            assertNotNull("The link must load", linked)
            assertTrue("The link must see the app's cookies", "session=saved-app" in linked!!.headers["cookie"].orEmpty())
            assertLoadedBy(engine, linked)
        }
    }

    @Test
    fun systemWebView_realEngine_linkUsesTheSharedLogin_untilSharingEnds() = linkUsesTheSharedLogin(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_realEngine_linkUsesTheSharedLogin_untilSharingEnds() {
        assumeTrue("GeckoView runtime not installed", shellify.geckoEngineManager.isInstalled())
        shellify.injectAndLoadGeckoView()
        linkUsesTheSharedLogin(EngineType.GECKOVIEW)
    }

    /** One app of the category logs in; a link for another app of the category is logged in too. */
    private fun linkUsesTheSharedLogin(engine: EngineType) {
        WebViewActivity.engineFactory = null
        LocalTestServer { request ->
            val login = if (request.path == "/login") mapOf("Set-Cookie" to "$SHARED_LOGIN; Max-Age=3600; Path=/") else emptyMap()
            LocalTestServer.Response(PAGE.toByteArray(), headers = login + ("Cache-Control" to "no-store"))
        }.use { server ->
            val category = saveSharedCategory()
            logInWithAnotherApp(server, engine, category)
            save(realEngineApp(engine).copy(url = server.baseUrl + "/", categoryId = category.id))

            shareLink(server.baseUrl + "/linked")
            val shared = server.awaitRequest("GET", "/linked", timeoutSeconds = REAL_ENGINE_SECONDS)
            assertNotNull("The link must load", shared)
            assertTrue("The link must be logged in", SHARED_LOGIN in shared!!.headers["cookie"].orEmpty())
            assertLoadedBy(engine, shared)

            stopSharing(category)
            val private = server.awaitRequest("GET", "/linked", timeoutSeconds = REAL_ENGINE_SECONDS)
            assertNotNull("The link must open again", private)
            assertFalse("The shared login must not follow the app", SHARED_LOGIN in private!!.headers["cookie"].orEmpty())
            assertLoadedBy(engine, private)
            assertNull("Only once", server.awaitRequest("GET", "/linked", timeoutSeconds = QUIET_SECONDS))
        }
    }

    @Test
    fun systemWebView_realEngine_linkAfterUserAgentChange_loadsOnceWithTheNewOne() =
        linkAfterUserAgentChange(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_realEngine_linkAfterUserAgentChange_loadsOnceWithTheNewOne() {
        assumeTrue("GeckoView runtime not installed", shellify.geckoEngineManager.isInstalled())
        shellify.injectAndLoadGeckoView()
        linkAfterUserAgentChange(EngineType.GECKOVIEW)
    }

    /** Returning to the app reloads it for the new user agent, which must not cancel or repeat the link. */
    private fun linkAfterUserAgentChange(engine: EngineType) {
        WebViewActivity.engineFactory = null
        val pages = CopyOnWriteArrayList<String>()
        LocalTestServer { request ->
            if (request.path == "/" || request.path == "/linked") pages += request.path
            LocalTestServer.Response(PAGE.toByteArray(), headers = mapOf("Cache-Control" to "no-store"))
        }.use { server ->
            val app = save(app().copy(engineType = engine, url = server.baseUrl + "/", uaMode = UserAgentMode.CHROME_MOBILE))
            openApp(app)
            assertNotNull("The app must load", server.awaitRequest("GET", "/", timeoutSeconds = REAL_ENGINE_SECONDS))
            goHome(awaitActivity())
            runBlocking { shellify.saveWebApp(app.copy(uaMode = UserAgentMode.CHROME_DESKTOP)) }

            shareLink(server.baseUrl + "/linked")
            val linked = server.awaitRequest("GET", "/linked", timeoutSeconds = REAL_ENGINE_SECONDS)
            assertNotNull("The link must load", linked)
            assertEquals(UserAgentMode.CHROME_DESKTOP.uaString(installedChromeVersion()), linked!!.headers["user-agent"])
            assertNull("Only once", server.awaitRequest("GET", "/linked", timeoutSeconds = QUIET_SECONDS))
            assertEquals("No reload of the old page", listOf("/", "/linked"), pages.toList())
        }
    }

    /** Not the global default, which may name Chrome on both engines; only the engine's own one tells them apart. */
    private fun realEngineApp(engine: EngineType) = app().copy(engineType = engine, uaMode = UserAgentMode.DEFAULT)

    private fun assertLoadedBy(engine: EngineType, request: LocalTestServer.Request) {
        val isGecko = "Firefox/" in request.headers["user-agent"].orEmpty()
        assertEquals("Wrong engine", engine == EngineType.GECKOVIEW, isGecko)
    }

    private fun logInWithAnotherApp(server: LocalTestServer, engine: EngineType, category: Category) {
        val other = save(realEngineApp(engine).copy(url = server.baseUrl + "/login", categoryId = category.id))
        openApp(other)
        assertNotNull("Login must load", server.awaitRequest("GET", "/login", timeoutSeconds = REAL_ENGINE_SECONDS))
        // Older devices save the cookies of finished pages only.
        val activity = awaitActivity()
        waitUntil("the login page to finish") {
            onMain { ViewModelProvider(activity)[WebViewViewModel::class.java].uiState.value.isPageLoaded }
        }
        closeActivities()
        // Two saved apps for the same site would make the link ask which one to open.
        runBlocking { shellify.saveWebApp(other.copy(url = "https://other-app.test/")) }
    }

    // ── Helpers ─────────────────────────────────────────────────────────────────

    private fun app() = FakeData.webApp(name = "Saved App", url = HOME)

    private fun save(app: WebApp): WebApp = runBlocking {
        val id = shellify.saveWebApp(app)
        savedIds += id
        app.copy(id = id)
    }

    private fun saveSharedCategory(): Category = runBlocking {
        val category = Category(name = "Shared", sharedSpace = true)
        category.copy(id = shellify.saveCategory(category)).also { savedCategories += it }
    }

    private fun stopSharing(category: Category) {
        runBlocking { shellify.saveCategory(category.copy(sharedSpace = false)) }
    }

    private fun unlock() {
        composeTestRule.waitUntilExactlyOneExists(hasSetTextAction(), WAIT_MS)
        composeTestRule.onNode(hasSetTextAction()).performTextInput(PASSWORD)
        composeTestRule.onNode(hasText(context.getString(CoreUiR.string.webview_unlock_button))).performClick()
    }

    private fun closeActivities() {
        instrumentation.runOnMainSync { liveActivities.forEach { it.finishAndRemoveTask() } }
        waitUntil("activities to close") { liveActivities.isEmpty() }
    }

    private fun goHome(from: Activity) {
        context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        waitUntil("the app to stop") {
            onMain { ActivityLifecycleMonitorRegistry.getInstance().getLifecycleStageOf(from) } == Stage.STOPPED
        }
    }

    private fun isContentHidden(activity: Activity): Boolean =
        onMain { activity.findViewById<View>(android.R.id.content).visibility != View.VISIBLE }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return checkNotNull(result).getOrThrow()
    }

    private fun openApp(app: WebApp) =
        context.startActivity(WebViewActivity.launchIntent(context, app.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    /** What the share sheet of another app sends. */
    private fun shareLink(url: String) = context.startActivity(
        Intent(Intent.ACTION_SEND)
            .setClass(context, LinkDispatcherActivity::class.java)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, url)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )

    private fun awaitOpenedApp(): WebApp {
        waitUntil("an app to open") { openedApps.isNotEmpty() }
        return openedApps.peek()!!
    }

    private fun awaitLoad(): Load =
        checkNotNull(loads.poll(WAIT_MS, TimeUnit.MILLISECONDS)) { "The engine was not asked to load anything" }

    private fun awaitActivity(): WebViewActivity =
        checkNotNull(webViewActivities.poll(WAIT_MS, TimeUnit.MILLISECONDS)) { "WebViewActivity did not start" }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "Timed out waiting for $what" }
            Thread.sleep(POLL_MS)
        }
    }

    private inner class RecordingEngine : BrowserEngine {
        private var isolationId: String? = null
        override val engineType = EngineType.SYSTEM_WEBVIEW
        override fun createView(context: Context, app: WebApp, callback: BrowserEngineCallback): View {
            openedApps += app
            isolationId = app.isolationId
            return View(context)
        }
        override fun loadUrl(url: String) {
            loads += Load(url, shellify.torManager.torState.value, isolationId)
        }
        override fun evaluateJavascript(script: String, resultCallback: ((String?) -> Unit)?) = Unit
        override fun canGoBack() = false
        override fun goBack() = Unit
        override fun reload() = Unit
        override fun stopLoading() = Unit
        override fun getCurrentUrl(): String? = null
        override fun getView(): View? = null
        override fun destroy() = Unit
        override fun clearCache(includeDiskFiles: Boolean) = Unit
    }

    private companion object {
        const val HOME = "https://saved-app.test/"
        const val LINK = "https://saved-app.test/article?id=7"
        const val SHARED_LOGIN = "session=shared-login"
        const val PASSWORD = "open-link-test"
        const val WAIT_MS = 15_000L
        const val POLL_MS = 50L
        const val QUIET_SECONDS = 3L
        const val TOR_WATCH_SECONDS = 20L
        const val REAL_ENGINE_SECONDS = 30L
        const val PAGE = "<!doctype html><meta name=viewport content='width=device-width'><p>Page</p>"
    }
}
