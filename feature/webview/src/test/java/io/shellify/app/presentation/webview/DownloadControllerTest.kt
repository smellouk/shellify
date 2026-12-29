package io.shellify.app.presentation.webview

import android.content.Context
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.verify
import io.shellify.app.core.download.DownloadContent
import io.shellify.app.core.download.DownloadRequest
import io.shellify.app.core.download.PublicDownloadStore
import io.shellify.core.ui.R
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadControllerTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val store = mockk<PublicDownloadStore>()
    private val content = mockk<DownloadContent>(relaxed = true)
    private val request = DownloadRequest("report.pdf", "application/pdf", content)
    private val controller = DownloadController(context, store, CoroutineScope(UnconfinedTestDispatcher()))

    @Test
    fun `user sees the start and the final file name`() {
        val saved = CompletableDeferred<String>()
        coEvery { store.save(request) } coAnswers { saved.await() }

        controller.start(request)
        assertEquals(context.getString(R.string.webview_download_started, "report.pdf"), ShadowToast.getTextOfLatestToast())

        saved.complete("report (1).pdf")
        assertEquals(context.getString(R.string.webview_download_saved, "report (1).pdf"), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `failure is shown and does not stop later downloads`() {
        coEvery { store.save(request) } throws IOException("offline") andThen "report.pdf"

        controller.start(request)
        assertEquals(context.getString(R.string.webview_download_failed, "report.pdf"), ShadowToast.getTextOfLatestToast())

        controller.start(request)
        assertEquals(context.getString(R.string.webview_download_saved, "report.pdf"), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `it is idle only after every download has ended`() = runTest(UnconfinedTestDispatcher()) {
        val saved = CompletableDeferred<String>()
        coEvery { store.save(request) } coAnswers { saved.await() } andThenThrows IOException("offline")
        controller.awaitIdle()

        controller.start(request)
        controller.start(request)
        val idle = launch { controller.awaitIdle() }
        assertFalse(idle.isCompleted)

        saved.complete("report.pdf")
        assertTrue(idle.isCompleted)
    }

    @Test
    fun `denied permission frees the download and tells the user`() {
        controller.onPermissionDenied(request)
        verify { content.discard() }
        assertEquals(
            context.getString(R.string.webview_download_permission_denied, "report.pdf"),
            ShadowToast.getTextOfLatestToast(),
        )
    }
}
