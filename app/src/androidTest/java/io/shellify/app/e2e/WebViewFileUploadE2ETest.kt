package io.shellify.app.e2e

import android.app.Activity
import android.app.Instrumentation
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.MediaStore
import android.view.MotionEvent
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.WebApp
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
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * `<input type="file">` end to end on both real engines: a real tap opens the picker (its answer is
 * stubbed), and the page uploads what it received to a local server, which checks name and bytes.
 *
 * GeckoView tests skip where the Gecko runtime is not installed, as in [WebViewPopupE2ETest].
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29) // MediaStore.Downloads supplies the content:// documents.
class WebViewFileUploadE2ETest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext
    private val picker = FakePicker()
    private val documents = mutableListOf<Uri>()
    private var inputAttributes = ""
    private val server = LocalTestServer { request ->
        when (request.path) {
            "/" -> LocalTestServer.Response(uploadPage(inputAttributes).toByteArray())
            "/opener" -> LocalTestServer.Response(OPENER_PAGE.toByteArray())
            else -> LocalTestServer.Response()
        }
    }

    @Before
    fun setUp() = instrumentation.addMonitor(picker)

    @After
    fun tearDown() {
        instrumentation.removeMonitor(picker)
        WebViewActivity.webAppOverride = null
        server.close()
        documents.forEach { context.contentResolver.delete(it, null, null) }
    }

    @Test
    fun systemWebView_singleFile_isUploaded() = singleFileIsUploaded(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_singleFile_isUploaded() = singleFileIsUploaded(EngineType.GECKOVIEW)

    @Test
    fun systemWebView_multipleFiles_areUploaded() = multipleFilesAreUploaded(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_multipleFiles_areUploaded() = multipleFilesAreUploaded(EngineType.GECKOVIEW)

    @Test
    fun systemWebView_cancel_letsThePageAskAgain() = cancelLetsThePageAskAgain(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_cancel_letsThePageAskAgain() = cancelLetsThePageAskAgain(EngineType.GECKOVIEW)

    @Test
    fun systemWebView_acceptTypes_reachThePicker() = acceptTypesReachThePicker(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_acceptTypes_reachThePicker() = acceptTypesReachThePicker(EngineType.GECKOVIEW)

    @Test
    fun systemWebView_popupWindow_canUpload() = popupWindowCanUpload(EngineType.SYSTEM_WEBVIEW)

    @Test
    fun geckoView_popupWindow_canUpload() = popupWindowCanUpload(EngineType.GECKOVIEW)

    /** The picker can be any app: it must not make Shellify upload its own private files. */
    @Test
    fun systemWebView_pickerReturningPrivateFile_isRefused() {
        val secret = File(context.filesDir, "upload_secret.txt").apply { writeText("secret") }
        try {
            open(EngineType.SYSTEM_WEBVIEW).use { scenario ->
                picker.answer = resultOf(Uri.fromFile(secret))
                tapUntilPickerOpens(scenario)
                assertNull("Private file must not be uploaded", server.awaitRequest("POST", "/upload", timeoutSeconds = 3))
            }
        } finally {
            secret.delete()
        }
    }

    // ── Scenarios ───────────────────────────────────────────────────────────────

    private fun singleFileIsUploaded(engine: EngineType) {
        val bytes = ByteArray(BINARY_SIZE) { it.toByte() }
        picker.answer = resultOf(document("report.bin", bytes))
        open(engine).use { scenario ->
            tapUntilPickerOpens(scenario)
            assertUploaded("report" to bytes)
        }
    }

    private fun multipleFilesAreUploaded(engine: EngineType) {
        inputAttributes = "multiple"
        val first = "first file".toByteArray()
        val second = "second file".toByteArray()
        picker.answer = resultOf(document("first.txt", first), document("second.txt", second))
        open(engine).use { scenario ->
            val intent = tapUntilPickerOpens(scenario)
            assertTrue(intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
            assertUploaded("first" to first, "second" to second)
        }
    }

    private fun cancelLetsThePageAskAgain(engine: EngineType) {
        val bytes = "after cancel".toByteArray()
        open(engine).use { scenario ->
            tapUntilPickerOpens(scenario)
            if (firesCancelEvent(engine)) {
                assertNotNull("Page must see the cancellation", server.awaitRequest("POST", "/cancelled"))
            }

            picker.answer = resultOf(document("retry.txt", bytes))
            tapUntilPickerOpens(scenario)
            assertUploaded("retry" to bytes)
        }
    }

    private fun acceptTypesReachThePicker(engine: EngineType) {
        inputAttributes = "accept='.pdf,image/*'"
        open(engine).use { scenario ->
            val intent = tapUntilPickerOpens(scenario)
            assertEquals("*/*", intent.type)
            assertEquals(
                setOf("application/pdf", "image/*"),
                intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toSet(),
            )
        }
    }

    private fun popupWindowCanUpload(engine: EngineType) {
        val bytes = "from popup".toByteArray()
        picker.answer = resultOf(document("popup.txt", bytes))
        open(engine, "/opener").use { scenario ->
            repeat(TAP_ATTEMPTS) {
                if (popupCount(scenario) == 0) {
                    tapCenter(scenario)
                    SystemClock.sleep(TAP_INTERVAL_MS)
                }
            }
            assertEquals("Popup must open", 1, popupCount(scenario))
            tapUntilPickerOpens(scenario)
            assertUploaded("popup" to bytes)
        }
    }

    // ── Helpers ─────────────────────────────────────────────────────────────────

    private fun open(engine: EngineType, path: String = "/"): ActivityScenario<WebViewActivity> {
        if (engine == EngineType.GECKOVIEW) {
            val provider = context.applicationContext as WebViewServiceProvider
            assumeTrue("GeckoView runtime not installed", provider.geckoEngineManager.isInstalled())
            provider.injectAndLoadGeckoView()
        }
        val url = server.baseUrl + path
        WebViewActivity.webAppOverride = WebApp(name = "Upload Test", url = url, engineType = engine)
        val intent = WebViewActivity.previewIntent(context, url, "Upload Test", allowHttp = false)
        val scenario = ActivityScenario.launch<WebViewActivity>(intent)
        assertNotNull("Page must load", server.awaitRequest("GET", path, timeoutSeconds = 30))
        return scenario
    }

    /** Older system WebViews drop the cancellation silently; the page must still be able to ask again. */
    private fun firesCancelEvent(engine: EngineType): Boolean {
        if (engine == EngineType.GECKOVIEW) return true
        val version = WebView.getCurrentWebViewPackage()?.versionName.orEmpty()
        return (version.substringBefore('.').toIntOrNull() ?: 0) >= CANCEL_EVENT_CHROMIUM_VERSION
    }

    private fun assertUploaded(vararg files: Pair<String, ByteArray>) {
        files.forEach { (name, bytes) ->
            val upload = server.awaitRequest("POST", "/upload")
            assertNotNull("Page must receive and upload $name", upload)
            val sentName = Uri.decode(upload!!.headers["x-file-name"].orEmpty())
            assertTrue("Unexpected name $sentName", sentName.startsWith(name))
            assertArrayEquals(bytes, upload.body)
        }
    }

    /** Real gesture, repeated because the page may not be laid out yet when the first tap lands. */
    private fun tapUntilPickerOpens(scenario: ActivityScenario<WebViewActivity>): Intent {
        repeat(TAP_ATTEMPTS) {
            tapCenter(scenario)
            picker.opened.poll(TAP_INTERVAL_MS, TimeUnit.MILLISECONDS)?.let { return it }
        }
        throw AssertionError("Tapping the file input never opened a file picker")
    }

    private fun popupCount(scenario: ActivityScenario<WebViewActivity>): Int {
        var count = 0
        scenario.onActivity { count = it.popupOverlayCount() }
        return count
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

    private fun document(name: String, content: ByteArray): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, name) }
        val uri = checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
        documents += uri
        checkNotNull(resolver.openOutputStream(uri)).use { it.write(content) }
        return uri
    }

    private fun resultOf(vararg uris: Uri): Instrumentation.ActivityResult {
        val data = Intent()
        if (uris.size == 1) {
            data.data = uris.first()
        } else {
            data.clipData = ClipData.newRawUri(null, uris.first()).apply {
                uris.drop(1).forEach { addItem(ClipData.Item(it)) }
            }
        }
        return Instrumentation.ActivityResult(Activity.RESULT_OK, data)
    }

    /** Answers the picker intent instead of opening the system UI. */
    private class FakePicker : Instrumentation.ActivityMonitor() {
        val opened = LinkedBlockingQueue<Intent>()

        @Volatile
        var answer = Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)

        override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
            if (intent.action != Intent.ACTION_GET_CONTENT) return null
            opened.add(intent)
            return answer
        }
    }

    private companion object {
        const val TAP_ATTEMPTS = 10
        const val TAP_INTERVAL_MS = 2_000L
        const val TAP_LENGTH_MS = 50L
        const val BINARY_SIZE = 200_000
        const val CANCEL_EVENT_CHROMIUM_VERSION = 113

        const val BUTTON_STYLE = "position:fixed;inset:0;width:100%;height:100%"

        const val OPENER_PAGE = "<!doctype html><meta name=viewport content='width=device-width'>" +
            "<button style='$BUTTON_STYLE' onclick=\"window.open('/','_blank','width=300,height=300')\">Open</button>"

        fun uploadPage(attributes: String) = """
            <!doctype html><meta name=viewport content='width=device-width'>
            <input type=file id=f hidden $attributes>
            <button style='$BUTTON_STYLE' onclick='f.click()'>Choose file</button>
            <script>
              f.addEventListener('cancel', () => fetch('/cancelled', { method: 'POST' }));
              f.addEventListener('change', async () => {
                for (const file of f.files) {
                  await fetch('/upload', {
                    method: 'POST',
                    headers: { 'X-File-Name': encodeURIComponent(file.name) },
                    body: await file.arrayBuffer(),
                  });
                }
              });
            </script>
        """.trimIndent()
    }
}
