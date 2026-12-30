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
    private val notifications = mockk<DownloadNotifications>(relaxed = true)
    private var keepAliveCalls = 0
    private val controller =
        DownloadController(context, store, CoroutineScope(UnconfinedTestDispatcher()), notifications) { keepAliveCalls++ }

    @Test
    fun `user sees the start and the final file name`() {
        val saved = CompletableDeferred<String>()
        coEvery { store.save(request, any()) } coAnswers { saved.await() }

        controller.start(request)
        assertEquals(context.getString(R.string.webview_download_started, "report.pdf"), ShadowToast.getTextOfLatestToast())

        saved.complete("report (1).pdf")
        assertEquals(context.getString(R.string.webview_download_saved, "report (1).pdf"), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `failure is shown and does not stop later downloads`() {
        coEvery { store.save(request, any()) } throws IOException("offline") andThen "report.pdf"

        controller.start(request)
        assertEquals(context.getString(R.string.webview_download_failed, "report.pdf"), ShadowToast.getTextOfLatestToast())

        controller.start(request)
        assertEquals(context.getString(R.string.webview_download_saved, "report.pdf"), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `it is idle only after every download has ended`() = runTest(UnconfinedTestDispatcher()) {
        val saved = CompletableDeferred<String>()
        coEvery { store.save(request, any()) } coAnswers { saved.await() } andThenThrows IOException("offline")
        controller.awaitIdle()

        controller.start(request)
        controller.start(request)
        val idle = launch { controller.awaitIdle() }
        assertFalse(idle.isCompleted)

        saved.complete("report.pdf")
        assertTrue(idle.isCompleted)
    }

    @Test
    fun `progress of each download is reported until it ends`() {
        val progress = mutableListOf<(Long, Long?) -> Unit>()
        val saved = CompletableDeferred<String>()
        coEvery { store.save(request, capture(progress)) } coAnswers { saved.await() }

        controller.start(request)
        controller.start(request)
        progress[1](50, 200)

        val (first, second) = controller.running.value
        assertEquals(0L to null, first.written to first.total)
        assertEquals(50L to 200L, second.written to second.total)
        assertEquals(2, keepAliveCalls)

        saved.complete("report.pdf")
        assertEquals(emptyList<RunningDownload>(), controller.running.value)
    }

    @Test
    fun `end of a download stays visible as a notification`() {
        coEvery { store.save(request, any()) } returns "report (1).pdf" andThenThrows IOException("offline")
        controller.start(request)
        verify { notifications.showSaved("report (1).pdf", isPrivate = false) }
        controller.start(request)
        verify { notifications.showFailed("report.pdf", isPrivate = false) }
    }

    @Test
    fun `download is private until it is known that its app is not`() {
        val answer = CompletableDeferred<Boolean>()
        coEvery { store.save(request, any()) } coAnswers { CompletableDeferred<String>().await() }

        controller.start(request) { answer.await() }
        assertTrue(controller.running.value.single().isPrivate)

        answer.complete(false)
        assertFalse(controller.running.value.single().isPrivate)
    }

    @Test
    fun `end of a download follows a lock that was set meanwhile`() {
        val saved = CompletableDeferred<String>()
        coEvery { store.save(request, any()) } coAnswers { saved.await() } andThenThrows IOException("offline")
        var isLocked = false
        controller.start(request) { isLocked }
        assertFalse(controller.running.value.single().isPrivate)

        isLocked = true
        saved.complete("report.pdf")
        verify { notifications.showSaved("report.pdf", isPrivate = true) }
        controller.start(request) { isLocked }
        verify { notifications.showFailed("report.pdf", isPrivate = true) }
    }

    @Test
    fun `unreadable app counts as private and does not stop the download`() {
        coEvery { store.save(request, any()) } returns "report.pdf"
        controller.start(request) { error("database closed") }
        verify { notifications.showSaved("report.pdf", isPrivate = true) }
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
