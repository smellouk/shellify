package io.shellify.app.e2e

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import android.service.notification.StatusBarNotification
import android.util.Log
import android.view.MotionEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import io.shellify.app.core.download.DownloadContent
import io.shellify.app.core.download.DownloadRequest
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.WebApp
import io.shellify.app.presentation.webview.DownloadNotifications
import io.shellify.app.presentation.webview.WebViewActivity
import io.shellify.app.presentation.webview.WebViewServiceProvider
import io.shellify.app.util.LocalTestServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred

/**
 * Downloads end to end on both real engines: a real tap starts the download and the test reads the
 * file back from the public Downloads folder.
 *
 * GeckoView tests skip where the Gecko runtime is not installed, as in [WebViewPopupE2ETest].
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29) // Reads the result through MediaStore.Downloads.
class WebViewDownloadE2ETest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext
    private val fileBytes = ByteArray(BINARY_SIZE) { it.toByte() }
    private val brokenRequests = AtomicInteger()
    private val missingRequests = AtomicInteger()
    private var action = ""
    private val server = LocalTestServer(::respond)

    // Otherwise the question about notifications covers the page at the first download.
    @get:Rule
    val permission: GrantPermissionRule =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
        else GrantPermissionRule.grant()

    @Before
    fun setUp() = deleteTestFiles()

    @After
    fun tearDown() {
        WebViewActivity.webAppOverride = null
        server.close()
        deleteTestFiles()
    }

    @Test
    fun systemWebView_loginProtectedFile_isSaved() = loginProtectedFileIsSaved(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_loginProtectedFile_isSaved() = loginProtectedFileIsSaved(EngineType.GECKOVIEW)

    @Test
    fun systemWebView_incognitoLoginProtectedFile_isSaved() =
        loginProtectedFileIsSaved(EngineType.SYSTEM_WEBVIEW, isIncognito = true)

    @Test
    fun geckoView_incognitoLoginProtectedFile_isSaved() =
        loginProtectedFileIsSaved(EngineType.GECKOVIEW, isIncognito = true)

    @Test
    fun systemWebView_revokedBlob_isSaved() = revokedBlobIsSaved(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_revokedBlob_isSaved() = revokedBlobIsSaved(EngineType.GECKOVIEW)

    @Test
    fun systemWebView_dataUrl_isSaved() = dataUrlIsSaved(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_dataUrl_isSaved() = dataUrlIsSaved(EngineType.GECKOVIEW)

    @Test
    fun systemWebView_newWindowDownload_leavesNoPopup() = newWindowDownloadLeavesNoPopup(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_newWindowDownload_leavesNoPopup() = newWindowDownloadLeavesNoPopup(EngineType.GECKOVIEW)

    @Test
    fun systemWebView_failedDownload_leavesNoFile() = failedDownloadLeavesNoFile(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_failedDownload_leavesNoFile() = failedDownloadLeavesNoFile(EngineType.GECKOVIEW)

    @Test
    fun systemWebView_missingFile_leavesNoPopup() = missingFileLeavesNoPopup(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_missingFile_leavesNoPopup() = missingFileLeavesNoPopup(EngineType.GECKOVIEW)

    /** Not tied to an engine: both hand their downloads to the same controller. */
    @Test
    fun runningDownload_showsItsProgress_thenThatItWasSaved() {
        action = ""
        open(EngineType.SYSTEM_WEBVIEW).use { scenario ->
            val gate = CompletableDeferred<Unit>()
            val content = object : DownloadContent {
                override val expectedSize = BINARY_SIZE.toLong()
                override suspend fun writeTo(out: OutputStream) {
                    out.write(fileBytes, 0, BINARY_SIZE / 2)
                    gate.await()
                    out.write(fileBytes, BINARY_SIZE / 2, BINARY_SIZE / 2)
                }
            }
            val request = DownloadRequest("${PREFIX}progress.bin", null, content)
            scenario.onActivity { (context.applicationContext as WebViewServiceProvider).downloads.start(request) }

            waitUntil("The bar must stand at 50 percent") { progressOf(DownloadNotifications.PROGRESS_ID) == HALF }
            gate.complete(Unit)
            waitUntil("The end must be shown") { notifications().any { it.tag == request.fileName } }
            waitUntil("The bar must go away") { progressOf(DownloadNotifications.PROGRESS_ID) == null }
            assertArrayEquals(fileBytes, read(checkNotNull(savedFile("progress"))))
        }
    }

    // ── Scenarios ───────────────────────────────────────────────────────────────

    private fun loginProtectedFileIsSaved(engine: EngineType, isIncognito: Boolean = false) {
        action = "location.href = '/protected'"
        open(engine, isIncognito).use { scenario ->
            tapUntil(scenario) { savedFile("protected") != null }
            assertArrayEquals(fileBytes, read(checkNotNull(savedFile("protected"))))
        }
    }

    /** The usual pattern for files made by a page, including the revoke right after the click. */
    private fun revokedBlobIsSaved(engine: EngineType) {
        action = """
            var a = document.createElement('a');
            a.href = URL.createObjectURL(new Blob([new Uint8Array($BINARY_SIZE).map((_, i) => i)]));
            a.download = '${PREFIX}blob.bin';
            a.click();
            URL.revokeObjectURL(a.href);
        """.trimIndent()
        open(engine).use { scenario ->
            tapUntil(scenario) { savedFile("blob") != null }
            assertArrayEquals(fileBytes, read(checkNotNull(savedFile("blob"))))
        }
    }

    private fun dataUrlIsSaved(engine: EngineType) {
        action = """
            var a = document.createElement('a');
            a.href = 'data:text/csv;charset=utf-8,a%2Cb%0A1%2C2';
            a.download = '${PREFIX}data.csv';
            a.click();
        """.trimIndent()
        open(engine).use { scenario ->
            tapUntil(scenario) { savedFile("data") != null }
            assertEquals("a,b\n1,2", String(read(checkNotNull(savedFile("data")))))
        }
    }

    private fun newWindowDownloadLeavesNoPopup(engine: EngineType) {
        action = "window.open('/protected', '_blank')"
        open(engine).use { scenario ->
            tapUntil(scenario) { savedFile("protected") != null }
            SystemClock.sleep(SETTLE_MS)
            assertEquals("The blank popup must be removed", 0, popupCount(scenario))
        }
    }

    private fun failedDownloadLeavesNoFile(engine: EngineType) {
        action = "location.href = '/broken'"
        open(engine).use { scenario ->
            tapUntil(scenario) { brokenRequests.get() > 0 }
            SystemClock.sleep(SETTLE_MS)
            assertNull("A partial file must not stay in Downloads", savedFile("broken", isPendingIncluded = true))
        }
    }

    private fun missingFileLeavesNoPopup(engine: EngineType) {
        action = "var a = document.createElement('a'); a.href = '/${PREFIX}missing'; a.download = '${PREFIX}missing'; a.click()"
        open(engine).use { scenario ->
            tapUntil(scenario) { missingRequests.get() > 0 }
            Log.i(TAG, "$engine: no blank window ${waitUntilNoPopup(scenario)} ms after the refused request")
            // A window that appears late must not stay either.
            SystemClock.sleep(SETTLE_MS)
            assertEquals("A refused download must not leave a blank window", 0, popupCount(scenario))
            assertNull("An error page must not be saved", savedFile("missing", isPendingIncluded = true))
        }
    }

    // ── Helpers ─────────────────────────────────────────────────────────────────

    private fun respond(request: LocalTestServer.Request): LocalTestServer.Response = when (request.path) {
        "/" -> LocalTestServer.Response(
            page(action).toByteArray(),
            headers = mapOf("Set-Cookie" to "session=valid; HttpOnly; Path=/"),
        )
        "/protected" ->
            if ("session=valid" in request.headers["cookie"].orEmpty()) attachment("protected.bin", fileBytes)
            else LocalTestServer.Response("login".toByteArray(), status = "403 Forbidden")
        "/broken" -> {
            brokenRequests.incrementAndGet()
            // Announces more than it sends: the connection drops in the middle of the file.
            LocalTestServer.Response(
                "partial".toByteArray(),
                contentType = "application/octet-stream",
                headers = mapOf(
                    "Content-Disposition" to "attachment; filename=\"${PREFIX}broken.bin\"",
                    "Content-Length" to "5000",
                ),
            )
        }
        "/${PREFIX}missing" -> {
            missingRequests.incrementAndGet()
            LocalTestServer.Response("gone".toByteArray(), status = "404 Not Found")
        }
        else -> LocalTestServer.Response(status = "404 Not Found")
    }

    private fun attachment(name: String, bytes: ByteArray) = LocalTestServer.Response(
        bytes,
        contentType = "application/octet-stream",
        headers = mapOf("Content-Disposition" to "attachment; filename=\"$PREFIX$name\""),
    )

    private fun open(engine: EngineType, isIncognito: Boolean = false): ActivityScenario<WebViewActivity> {
        if (engine == EngineType.GECKOVIEW) {
            val provider = context.applicationContext as WebViewServiceProvider
            assumeTrue("GeckoView runtime not installed", provider.geckoEngineManager.isInstalled())
            provider.injectAndLoadGeckoView()
        }
        val url = server.baseUrl + "/"
        WebViewActivity.webAppOverride =
            WebApp(name = "Download Test", url = url, engineType = engine, alwaysIncognito = isIncognito)
        val intent = WebViewActivity.previewIntent(context, url, "Download Test", allowHttp = false)
        val scenario = ActivityScenario.launch<WebViewActivity>(intent)
        assertNotNull("Page must load", server.awaitRequest("GET", "/", timeoutSeconds = 30))
        return scenario
    }

    /** Gecko reports the refused load only after it has started the new window, which takes seconds on a slow device. */
    private fun waitUntilNoPopup(scenario: ActivityScenario<WebViewActivity>): Long {
        val start = SystemClock.elapsedRealtime()
        while (popupCount(scenario) != 0) {
            val waited = SystemClock.elapsedRealtime() - start
            assertTrue("A refused download left a blank window for $waited ms", waited < POPUP_CLOSE_LIMIT_MS)
            SystemClock.sleep(CHECK_INTERVAL_MS)
        }
        return SystemClock.elapsedRealtime() - start
    }

    private fun popupCount(scenario: ActivityScenario<WebViewActivity>): Int {
        var popups = -1
        scenario.onActivity { popups = it.popupOverlayCount() }
        return popups
    }

    /** Real gesture, repeated because the page may not be laid out yet when the first tap lands. */
    private fun tapUntil(scenario: ActivityScenario<WebViewActivity>, isDone: () -> Boolean) {
        repeat(TAP_ATTEMPTS) {
            tapCenter(scenario)
            repeat(CHECKS_PER_TAP) {
                if (isDone()) return
                SystemClock.sleep(CHECK_INTERVAL_MS)
            }
        }
        throw AssertionError("Tapping the download link had no effect")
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

    private fun notifications(): List<StatusBarNotification> =
        context.getSystemService(NotificationManager::class.java).activeNotifications.toList()

    private fun progressOf(id: Int): Int? =
        notifications().firstOrNull { it.id == id }?.notification?.extras?.getInt(Notification.EXTRA_PROGRESS)

    private fun waitUntil(message: String, isDone: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + POPUP_CLOSE_LIMIT_MS
        while (!isDone()) {
            assertTrue(message, SystemClock.elapsedRealtime() < end)
            SystemClock.sleep(CHECK_INTERVAL_MS)
        }
    }

    private fun savedFile(name: String, isPendingIncluded: Boolean = false): Uri? =
        testFiles(isPendingIncluded).firstOrNull { it.second.startsWith(PREFIX + name) }?.first

    private fun testFiles(isPendingIncluded: Boolean): List<Pair<Uri, String>> {
        val columns = arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME)
        val collection =
            if (isPendingIncluded) @Suppress("DEPRECATION") MediaStore.setIncludePending(MediaStore.Downloads.EXTERNAL_CONTENT_URI)
            else MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val selection = "${MediaStore.Downloads.DISPLAY_NAME} LIKE ?"
        return context.contentResolver.query(collection, columns, selection, arrayOf("$PREFIX%"), null)?.use { cursor ->
            generateSequence { if (cursor.moveToNext()) cursor else null }
                .map { ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, it.getLong(0)) to it.getString(1) }
                .toList()
        }.orEmpty()
    }

    private fun deleteTestFiles() =
        testFiles(isPendingIncluded = true).forEach { context.contentResolver.delete(it.first, null, null) }
            .also { notifications().filter { it.tag.orEmpty().startsWith(PREFIX) }.forEach(::dismiss) }

    private fun dismiss(shown: StatusBarNotification) =
        context.getSystemService(NotificationManager::class.java).cancel(shown.tag, shown.id)

    private fun read(uri: Uri): ByteArray = checkNotNull(context.contentResolver.openInputStream(uri)).use { it.readBytes() }

    private companion object {
        const val TAG = "WebViewDownloadE2ETest"
        const val PREFIX = "shellify_e2e_"
        const val TAP_ATTEMPTS = 5
        const val CHECKS_PER_TAP = 20
        const val CHECK_INTERVAL_MS = 200L
        const val TAP_LENGTH_MS = 50L
        const val SETTLE_MS = 3_000L
        const val POPUP_CLOSE_LIMIT_MS = 15_000L
        const val BINARY_SIZE = 200_000
        const val HALF = 50

        fun page(action: String) = """
            <!doctype html><meta name=viewport content='width=device-width'>
            <button id=b style='position:fixed;inset:0;width:100%;height:100%'>Download</button>
            <script>b.onclick = function() { $action };</script>
        """.trimIndent()
    }
}
