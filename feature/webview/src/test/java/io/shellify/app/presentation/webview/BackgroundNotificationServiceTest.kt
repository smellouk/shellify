package io.shellify.app.presentation.webview

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Looper
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.shellify.app.domain.model.LockType
import io.shellify.app.domain.model.WebApp
import io.shellify.core.ui.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = BackgroundNotificationServiceTest.ProviderApplication::class)
class BackgroundNotificationServiceTest {

    @Test
    fun `onStartCommand calls startForeground first`() {
        val controller = Robolectric.buildService(BackgroundNotificationService::class.java).create()
        val service = controller.get()

        val intent = Intent(service, BackgroundNotificationService::class.java).apply {
            putExtra(BackgroundNotificationService.EXTRA_APP_ID, 42L)
        }
        service.onStartCommand(intent, 0, 1)

        val shadow = Shadows.shadowOf(service)
        assertNotNull("startForeground must be called", shadow.lastForegroundNotification)
        assertTrue(
            "Notification ID must equal SERVICE_NOTIFICATION_ID",
            shadow.lastForegroundNotificationId != 0,
        )
    }

    @Test
    fun `onStartCommand with missing EXTRA_APP_ID calls stopSelf`() {
        val controller = Robolectric.buildService(BackgroundNotificationService::class.java).create()
        val service = controller.get()

        // Intent without EXTRA_APP_ID (defaults to -1)
        val intent = Intent(service, BackgroundNotificationService::class.java)
        service.onStartCommand(intent, 0, 1)

        val shadow = Shadows.shadowOf(service)
        assertTrue("Service must have called stopSelf on missing appId", shadow.isStoppedBySelf)
    }

    @Test
    fun `onStartCommand with ACTION_STOP calls stopSelf`() {
        val controller = Robolectric.buildService(BackgroundNotificationService::class.java).create()
        val service = controller.get()

        val intent = Intent(service, BackgroundNotificationService::class.java).apply {
            action = BackgroundNotificationService.ACTION_STOP
        }
        service.onStartCommand(intent, 0, 1)

        val shadow = Shadows.shadowOf(service)
        assertTrue("Service must have called stopSelf on ACTION_STOP", shadow.isStoppedBySelf)
    }

    @Test
    fun `the service comes back for the same app after the process has ended`() {
        val service = Robolectric.buildService(BackgroundNotificationService::class.java).create().get()

        val result = service.onStartCommand(intentFor(appId = 42L), 0, 1)

        assertEquals(Service.START_REDELIVER_INTENT, result)
    }

    @Test
    fun `the notification offers the way out of Tor only while the process is on it`() {
        val service = Robolectric.buildService(BackgroundNotificationService::class.java).create().get()

        service.onStartCommand(intentFor(appId = 42L), 0, 1)
        assertEquals(0, shownActions(service).size)

        ProviderApplication.isOnTor.value = true
        service.onStartCommand(intentFor(appId = 42L), 0, 2)
        assertEquals(listOf(service.getString(R.string.bg_notification_tor_exit)), shownActions(service))
    }

    @Test
    fun `the notification stops naming the app once it is locked`() {
        val service = Robolectric.buildService(BackgroundNotificationService::class.java).create().get()
        val app = WebApp(id = 42L, name = "Diary", url = "https://example.com")
        ProviderApplication.app.value = app

        service.onStartCommand(intentFor(appId = 42L), 0, 1)
        awaitText(service.getString(R.string.bg_notification_service_text, "Diary"))

        ProviderApplication.app.value = app.copy(lockType = LockType.PASSWORD)
        awaitText(service.getString(R.string.bg_notification_service_text_generic))
    }

    @Test
    fun `the way out of Tor ends the process and does not bring the service back`() {
        val service = Robolectric.buildService(BackgroundNotificationService::class.java).create().get()
        val exit = Intent(service, BackgroundNotificationService::class.java).setAction(BackgroundNotificationService.ACTION_EXIT)

        val result = service.onStartCommand(exit, 0, 1)

        assertEquals(Service.START_NOT_STICKY, result)
        verify(exactly = 1) { (service.application as ProviderApplication).torExit.exitNow(any()) }
    }

    @Test
    fun `a command that arrives during a restart does not follow into the new process`() {
        ProviderApplication.isRestarting = true
        val service = Robolectric.buildService(BackgroundNotificationService::class.java).create().get()

        val result = service.onStartCommand(intentFor(appId = 42L), 0, 1)

        assertEquals(Service.START_NOT_STICKY, result)
        assertTrue(Shadows.shadowOf(service).isStoppedBySelf)
    }

    @Before
    fun setUp() {
        ProviderApplication.isOnTor.value = false
        ProviderApplication.isRestarting = false
        ProviderApplication.app.value = null
    }

    // The service reads the app on another thread.
    private fun awaitText(expected: String) {
        val manager = RuntimeEnvironment.getApplication().getSystemService(NotificationManager::class.java)
        val shown = {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            manager.activeNotifications.singleOrNull()?.notification?.extras?.getString(Notification.EXTRA_TEXT)
        }
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_S)
        while (shown() != expected && System.nanoTime() < end) Thread.sleep(POLL_MS)
        assertEquals(expected, shown())
    }

    private fun intentFor(appId: Long) =
        Intent(RuntimeEnvironment.getApplication(), BackgroundNotificationService::class.java)
            .putExtra(BackgroundNotificationService.EXTRA_APP_ID, appId)

    private fun shownActions(service: Service): List<String> =
        Shadows.shadowOf(service).lastForegroundNotification.actions.orEmpty().map { it.title.toString() }

    /** Knows no web app, so the service stops after its first step. */
    class ProviderApplication : Application(), WebViewServiceProvider by provider() {
        companion object {
            val isOnTor = MutableStateFlow(false)
            var isRestarting = false
            val app = MutableStateFlow<WebApp?>(null)
        }
    }

    private companion object {
        const val TIMEOUT_S = 5L
        const val POLL_MS = 10L

        fun provider() = mockk<WebViewServiceProvider>(relaxed = true) {
            every { torManager.isSharedByAllApps } returns ProviderApplication.isOnTor
            every { processRestart.isRestarting } answers { ProviderApplication.isRestarting }
            coEvery { getWebAppById(any()) } returns null
            every { observeWebApp(any()) } returns ProviderApplication.app
            every { observeSessionPartition(any()) } returns flowOf(null)
        }
    }
}
