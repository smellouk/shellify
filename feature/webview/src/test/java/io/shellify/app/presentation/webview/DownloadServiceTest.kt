package io.shellify.app.presentation.webview

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import io.mockk.every
import io.mockk.mockk
import io.shellify.core.ui.R
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DownloadServiceTest.TestApp::class)
class DownloadServiceTest {

    private val app = RuntimeEnvironment.getApplication() as TestApp
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val service by lazy { Robolectric.buildService(DownloadService::class.java).create() }

    @Before
    fun setUp() = shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

    @Test
    fun `bar follows a download and goes away at the end`() {
        app.running.value = listOf(RunningDownload(1, "a.zip", written = 0, total = 200))
        service.startCommand(0, 1)
        assertEquals("a.zip", foreground().title())

        app.running.value = listOf(RunningDownload(1, "a.zip", written = 50, total = 200))
        idle()
        assertEquals(25, shown().extras.getInt(Notification.EXTRA_PROGRESS))
        assertFalse(shown().extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))

        app.running.value = emptyList()
        idle()
        assertTrue(shadowOf(service.get() as Service).isStoppedBySelf)
    }

    @Test
    fun `unknown size shows a moving bar`() {
        app.running.value = listOf(RunningDownload(1, "a.zip", written = 50, total = null))
        service.startCommand(0, 1)
        assertTrue(foreground().extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
    }

    @Test
    fun `several downloads share one bar`() {
        app.running.value = listOf(RunningDownload(1, "a.zip", 100, 100), RunningDownload(2, "b.zip", 0, 300))
        service.startCommand(0, 1)
        assertEquals(app.resources.getQuantityString(R.plurals.webview_download_count, 2, 2), foreground().title())
        assertEquals(25, foreground().extras.getInt(Notification.EXTRA_PROGRESS))
    }

    @Test
    fun `download that already ended does not start the service`() {
        service.startCommand(0, 1)
        assertNull(shadowOf(service.get() as Service).lastForegroundNotification)
        assertTrue(shadowOf(service.get() as Service).isStoppedBySelf)
    }

    @Test
    fun `end of a download can be tapped and swiped away`() {
        val notifications = DownloadNotifications(app)
        notifications.showSaved("a.zip", isPrivate = false)
        notifications.showSaved("b.zip", isPrivate = false)
        notifications.showFailed("c.zip", isPrivate = false)

        val shown = manager.activeNotifications.associate { it.tag to it.notification }
        assertEquals(setOf("a.zip", "b.zip", "c.zip"), shown.keys)
        assertTrue(shown.values.none { it.flags and Notification.FLAG_ONGOING_EVENT != 0 })
        assertEquals(app.getString(R.string.webview_download_notification_saved), shown.getValue("a.zip").text())
        assertEquals(app.getString(R.string.webview_download_notification_failed), shown.getValue("c.zip").text())
        assertNull(shown.getValue("c.zip").contentIntent)
    }

    @Test
    fun `one private download hides the names in the bar`() {
        app.running.value = listOf(RunningDownload(1, "a.zip", written = 50, total = 200, isPrivate = true))
        service.startCommand(0, 1)
        assertEquals(app.resources.getQuantityString(R.plurals.webview_download_count, 1, 1), foreground().title())
        assertEquals(25, foreground().extras.getInt(Notification.EXTRA_PROGRESS))
        assertEquals(Notification.VISIBILITY_SECRET, foreground().visibility)

        app.running.value += RunningDownload(2, "b.zip", written = 0, total = 200)
        idle()
        assertEquals(Notification.VISIBILITY_SECRET, shown().visibility)

        app.running.value = listOf(RunningDownload(2, "b.zip", written = 0, total = 200))
        idle()
        assertEquals("b.zip", shown().title())
        assertEquals(Notification.VISIBILITY_PRIVATE, shown().visibility)
    }

    @Test
    fun `ended private downloads are shown one by one without a name`() {
        val notifications = DownloadNotifications(app)
        notifications.showSaved("a.zip", isPrivate = true)
        notifications.showSaved("b.zip", isPrivate = true)
        notifications.showFailed("c.zip", isPrivate = true)

        val shown = manager.activeNotifications
        val saved = app.getString(R.string.webview_download_notification_saved)
        val failed = app.getString(R.string.webview_download_notification_failed)
        assertEquals(listOf(failed, saved, saved).sorted(), shown.map { it.notification.title() }.sorted())
        shown.forEach {
            assertFalse("${it.tag} ${it.notification.extras}".contains(".zip"))
            assertEquals(Notification.VISIBILITY_SECRET, it.notification.visibility)
        }
        assertEquals(2, shown.count { it.notification.contentIntent != null })
    }

    @Test
    fun `nothing is posted without the permission`() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        DownloadNotifications(app).showSaved("a.zip", isPrivate = false)
        assertEquals(0, manager.activeNotifications.size)
    }

    private fun idle() = ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
    private fun foreground(): Notification = shadowOf(service.get() as Service).lastForegroundNotification
    private fun shown(): Notification = shadowOf(manager).getNotification(DownloadNotifications.PROGRESS_ID)
    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()
    private fun Notification.text() = extras.getCharSequence(Notification.EXTRA_TEXT).toString()

    class TestApp : Application(), WebViewServiceProvider by mockk(relaxed = true) {
        val running = MutableStateFlow(emptyList<RunningDownload>())
        override val downloads = mockk<DownloadController> { every { this@mockk.running } returns this@TestApp.running }
    }
}
