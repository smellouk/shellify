package io.shellify.app.presentation.webview

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.IconSource
import io.shellify.app.domain.model.LockType
import io.shellify.app.domain.model.NotificationPermission
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.model.PwaNotification
import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.model.isPrivate
import io.shellify.app.domain.usecase.CountNotificationsTodayUseCase
import io.shellify.app.domain.usecase.IsDndActiveUseCase
import io.shellify.app.domain.usecase.SaveNotificationUseCase
import io.shellify.app.presentation.webview.PwaNotificationDispatcher.DispatchResult
import io.shellify.core.ui.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PwaNotificationDispatcherTest {

    private lateinit var context: Context
    private val isDndActive = mockk<IsDndActiveUseCase>(relaxed = true)
    private val saveNotification = mockk<SaveNotificationUseCase>()
    private val countToday = mockk<CountNotificationsTodayUseCase>()
    private val mockManager = mockk<NotificationManagerCompat>(relaxed = true)

    private fun buildDispatcher(
        checkPostPermission: (Context) -> Boolean = { true },
        isGlobalNotificationsEnabled: () -> Boolean = { true },
    ) = PwaNotificationDispatcher(
        context = context,
        isGlobalNotificationsEnabled = isGlobalNotificationsEnabled,
        isDndActive = isDndActive,
        saveNotification = saveNotification,
        countToday = countToday,
        notificationManagerProvider = { mockManager },
        checkPostPermission = checkPostPermission,
        channelNameProvider = { name -> "$name notifications" },
        channelDescProvider = { name -> "Notifications from $name" },
    )

    private fun appWith(
        permission: NotificationPermission,
        isolationId: String = "test-iso",
        dndStart: Int = -1,
        dndEnd: Int = -1,
    ) = WebApp(
        id = 1L,
        name = "Test App",
        url = "https://example.com",
        isolationId = isolationId,
        notificationPermission = permission,
        dndStartHour = dndStart,
        dndEndHour = dndEnd,
    )

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
    }

    @Test
    fun `dispatch with denied permission returns Dropped and does not post`() = runTest {
        val app = appWith(NotificationPermission.DENIED)
        val dispatcher = buildDispatcher()

        val result = dispatcher.dispatch(app, "Title", "Body", null, null)

        assertTrue(result is DispatchResult.Dropped.PermissionDenied)
        coVerify(exactly = 0) { mockManager.notify(any<String>(), any(), any()) }
        coVerify(exactly = 0) { saveNotification(any()) }
    }

    @Test
    fun `dispatch with not asked permission drops as NotAsked`() = runTest {
        val app = appWith(NotificationPermission.NOT_ASKED)
        val dispatcher = buildDispatcher()

        val result = dispatcher.dispatch(app, "Title", "Body", null, null)

        assertTrue(result is DispatchResult.Dropped.NotAsked)
        coVerify(exactly = 0) { mockManager.notify(any<String>(), any(), any()) }
        coVerify(exactly = 0) { saveNotification(any()) }
    }

    @Test
    fun `dispatch with DND active drops as DndActive`() = runTest {
        val app = appWith(NotificationPermission.GRANTED, dndStart = 22, dndEnd = 8)
        every { isDndActive(22, 8, any()) } returns true
        val dispatcher = buildDispatcher()

        val result = dispatcher.dispatch(app, "Title", "Body", null, null)

        assertTrue(result is DispatchResult.Dropped.DndActive)
        coVerify(exactly = 0) { mockManager.notify(any<String>(), any(), any()) }
        coVerify(exactly = 0) { saveNotification(any()) }
    }

    @Test
    fun `dispatch over rate limit drops as RateLimited`() = runTest {
        val app = appWith(NotificationPermission.GRANTED)
        every { isDndActive(any(), any(), any()) } returns false
        coEvery { countToday(app.id, any()) } returns 100
        val dispatcher = buildDispatcher()

        val result = dispatcher.dispatch(app, "Title", "Body", null, null)

        assertTrue(result is DispatchResult.Dropped.RateLimited)
        coVerify(exactly = 0) { mockManager.notify(any<String>(), any(), any()) }
        coVerify(exactly = 0) { saveNotification(any()) }
    }

    @Test
    fun `dispatch at 101 is also rate limited`() = runTest {
        val app = appWith(NotificationPermission.GRANTED)
        every { isDndActive(any(), any(), any()) } returns false
        coEvery { countToday(app.id, any()) } returns 101
        val dispatcher = buildDispatcher()

        val result = dispatcher.dispatch(app, "Title", "Body", null, null)

        assertTrue(result is DispatchResult.Dropped.RateLimited)
    }

    @Test
    fun `dispatch at 99 proceeds to post`() = runTest {
        val app = appWith(NotificationPermission.GRANTED)
        every { isDndActive(any(), any(), any()) } returns false
        coEvery { countToday(app.id, any()) } returns 99
        coEvery { saveNotification(any()) } returns 1L
        val dispatcher = buildDispatcher()

        val result = dispatcher.dispatch(app, "Title", "Body", null, null)

        assertTrue(result is DispatchResult.Posted)
        coVerify(exactly = 1) { mockManager.notify(any<String>(), PwaNotificationDispatcher.NOTIFICATION_ID, any()) }
    }

    @Test
    fun `dispatch with granted and under limit posts and saves`() = runTest {
        val app = appWith(NotificationPermission.GRANTED, isolationId = "abc123")
        every { isDndActive(any(), any(), any()) } returns false
        coEvery { countToday(app.id, any()) } returns 0
        val notificationSlot = slot<PwaNotification>()
        coEvery { saveNotification(capture(notificationSlot)) } returns 1L
        val dispatcher = buildDispatcher()

        val result = dispatcher.dispatch(app, "Hello", "World", null, null)

        assertTrue(result is DispatchResult.Posted)
        coVerify(exactly = 1) { mockManager.notify(any<String>(), PwaNotificationDispatcher.NOTIFICATION_ID, any()) }
        coVerify(exactly = 1) { saveNotification(any()) }
        assertNotNull(notificationSlot.captured)
        assertEquals("Hello", notificationSlot.captured.title)
        assertEquals("World", notificationSlot.captured.body)
    }

    @Test
    fun `dispatch title truncated to 256`() = runTest {
        val app = appWith(NotificationPermission.GRANTED)
        every { isDndActive(any(), any(), any()) } returns false
        coEvery { countToday(app.id, any()) } returns 0
        val notificationSlot = slot<PwaNotification>()
        coEvery { saveNotification(capture(notificationSlot)) } returns 1L
        val longTitle = "A".repeat(300)
        val dispatcher = buildDispatcher()

        dispatcher.dispatch(app, longTitle, "Body", null, null)

        assertEquals(256, notificationSlot.captured.title.length)
    }

    @Test
    fun `dispatch body truncated to 1024`() = runTest {
        val app = appWith(NotificationPermission.GRANTED)
        every { isDndActive(any(), any(), any()) } returns false
        coEvery { countToday(app.id, any()) } returns 0
        val notificationSlot = slot<PwaNotification>()
        coEvery { saveNotification(capture(notificationSlot)) } returns 1L
        val longBody = "B".repeat(1200)
        val dispatcher = buildDispatcher()

        dispatcher.dispatch(app, "Title", longBody, null, null)

        assertEquals(1024, notificationSlot.captured.body?.length)
    }

    @Test
    fun `dispatch channel id uses isolation id`() = runTest {
        val app = appWith(NotificationPermission.GRANTED, isolationId = "abc123")
        every { isDndActive(any(), any(), any()) } returns false
        coEvery { countToday(app.id, any()) } returns 0
        coEvery { saveNotification(any()) } returns 1L
        val dispatcher = buildDispatcher()

        val result = dispatcher.dispatch(app, "Title", null, null, null)

        assertTrue(result is DispatchResult.Posted)
        coVerify(exactly = 1) { mockManager.notify(any<String>(), PwaNotificationDispatcher.NOTIFICATION_ID, any()) }
    }

    @Test
    fun `dispatch when globally disabled drops as GloballyDisabled before any other gate`() = runTest {
        val app = appWith(NotificationPermission.GRANTED)
        every { isDndActive(any(), any(), any()) } returns false
        coEvery { countToday(app.id, any()) } returns 0
        val dispatcher = buildDispatcher(isGlobalNotificationsEnabled = { false })

        val result = dispatcher.dispatch(app, "Title", "Body", null, null)

        assertTrue(result is DispatchResult.Dropped.GloballyDisabled)
        coVerify(exactly = 0) { mockManager.notify(any<String>(), any(), any()) }
        coVerify(exactly = 0) { saveNotification(any()) }
    }

    @Test
    fun `dispatch with OS permission missing drops without posting`() = runTest {
        val app = appWith(NotificationPermission.GRANTED)
        every { isDndActive(any(), any(), any()) } returns false
        coEvery { countToday(app.id, any()) } returns 0
        val dispatcher = buildDispatcher(checkPostPermission = { false })

        val result = dispatcher.dispatch(app, "Title", "Body", null, null)

        assertTrue(result is DispatchResult.Dropped.OsPermissionMissing)
        coVerify(exactly = 0) { mockManager.notify(any<String>(), any(), any()) }
        coVerify(exactly = 0) { saveNotification(any()) }
    }

    // Replacing and closing: against Android's own notification manager, which decides what is on screen.

    private val systemManager get() = context.getSystemService(NotificationManager::class.java)
    private val shown get() = systemManager.activeNotifications.filterNot { it.isSummary }
    private val summaries get() = systemManager.activeNotifications.filter { it.isSummary }
    private val StatusBarNotification.isSummary get() = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0
    private val shownTitles get() = shown.map { it.notification.extras.getString(Notification.EXTRA_TITLE) }.sortedBy { it }

    private fun realDispatcher(
        isPrivateNow: suspend (WebApp) -> Boolean = { it.isPrivate },
        isGlobalNotificationsEnabled: () -> Boolean = { true },
    ): PwaNotificationDispatcher {
        every { isDndActive(any(), any(), any()) } returns false
        coEvery { countToday(any(), any()) } returns 0
        coEvery { saveNotification(any()) } returns 1L
        return PwaNotificationDispatcher(
            context = context,
            isGlobalNotificationsEnabled = isGlobalNotificationsEnabled,
            isDndActive = isDndActive,
            saveNotification = saveNotification,
            countToday = countToday,
            isPrivateNow = isPrivateNow,
            checkPostPermission = { true },
            channelNameProvider = { it },
            channelDescProvider = { it },
            tapIntentProvider = { id -> PendingIntent.getActivity(context, id.toInt(), Intent(), PendingIntent.FLAG_IMMUTABLE) },
        )
    }

    private val granted = appWith(NotificationPermission.GRANTED)

    @Test
    fun `same tag replaces the notification and keeps it tappable`() = runTest {
        val dispatcher = realDispatcher()

        dispatcher.dispatch(granted, "One", null, null, "chat")
        dispatcher.dispatch(granted, "Two", null, null, "chat")

        assertEquals(listOf("Two"), shownTitles)
        assertNotNull(shown.single().notification.contentIntent)
    }

    @Test
    fun `notifications without a tag stay separate`() = runTest {
        val dispatcher = realDispatcher()

        listOf(null, null, "", "").forEachIndexed { i, tag -> dispatcher.dispatch(granted, "$i", null, null, tag) }

        assertEquals(listOf("0", "1", "2", "3"), shownTitles)
    }

    @Test
    fun `the same tag in another app is another notification`() = runTest {
        val dispatcher = realDispatcher()
        dispatcher.dispatch(granted, "First", null, null, "chat")
        dispatcher.dispatch(granted.copy(id = 2L), "Second", null, null, "chat")

        dispatcher.close(2L, "chat")

        assertEquals(listOf("First"), shownTitles)
    }

    @Test
    fun `close removes only the notification with that tag`() = runTest {
        val dispatcher = realDispatcher()
        dispatcher.dispatch(granted, "A", null, null, "a")
        dispatcher.dispatch(granted, "B", null, null, "b")

        dispatcher.close(granted.id, "a")
        dispatcher.close(granted.id, "unknown")

        assertEquals(listOf("B"), shownTitles)
    }

    @Test
    fun `close works for a notification from before the process was restarted`() = runTest {
        realDispatcher().dispatch(granted, "A", null, null, "a")

        realDispatcher().close(granted.id, "a")

        assertEquals(emptyList<String>(), shownTitles)
    }

    @Test
    fun `close works in quiet hours and with notifications turned off`() = runTest {
        realDispatcher().dispatch(granted, "A", null, null, "a")
        val dispatcher = realDispatcher(isGlobalNotificationsEnabled = { false })
        every { isDndActive(any(), any(), any()) } returns true

        dispatcher.close(granted.id, "a")

        assertEquals(emptyList<String>(), shownTitles)
    }

    @Test
    fun `replacement in quiet hours is dropped`() = runTest {
        val dispatcher = realDispatcher()
        dispatcher.dispatch(granted, "One", null, null, "chat")
        every { isDndActive(any(), any(), any()) } returns true

        dispatcher.dispatch(granted, "Two", null, null, "chat")

        assertEquals(listOf("One"), shownTitles)
    }

    @Test
    fun `close that arrives while the notification is being posted still removes it`() = runTest {
        val dispatcher = realDispatcher()
        val gate = CompletableDeferred<Int>()
        coEvery { countToday(any(), any()) } coAnswers { gate.await() }

        launch { dispatcher.dispatch(granted, "A", null, null, "a") }
        runCurrent()
        launch { dispatcher.close(granted.id, "a") }
        runCurrent()
        gate.complete(0)
        advanceUntilIdle()

        coVerify(exactly = 1) { saveNotification(any()) }
        assertEquals(emptyList<String>(), shownTitles)
    }

    @Test
    fun `only a silent update asks Android to alert once`() = runTest {
        val dispatcher = realDispatcher()
        dispatcher.dispatch(granted, "Loud", null, null, "loud")
        dispatcher.dispatch(granted, "Silent", null, null, "silent", isSilentUpdate = true)

        val once = shown.filter { it.notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0 }

        assertEquals(listOf("Silent"), once.map { it.notification.extras.getString(Notification.EXTRA_TITLE) })
    }

    @Test
    fun `a private app shows a neutral text that is not on the lock screen`() = runTest {
        val icon = File.createTempFile("icon", ".png").apply {
            outputStream().use { Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val app = granted.copy(iconSource = IconSource.Path(icon.path))
        val privateApps = listOf(app.copy(lockType = LockType.PASSWORD), app.copy(alwaysIncognito = true), app.copy(useTor = true))
        val dispatcher = realDispatcher()

        privateApps.forEach { privateApp ->
            dispatcher.dispatch(privateApp, "Secret title", "Secret body", null, "chat")

            val notification = shown.single().notification
            assertEquals(context.getString(R.string.notification_private_title), notification.extras.getString(Notification.EXTRA_TITLE))
            assertNull(notification.extras.getCharSequence(Notification.EXTRA_TEXT))
            assertNull(notification.getLargeIcon())
            assertNull(notification.tickerText)
            assertEquals(Notification.VISIBILITY_SECRET, notification.visibility)
            assertNotNull(notification.contentIntent)
        }
        coVerify(exactly = privateApps.size) { saveNotification(match { it.title == "Secret title" && it.body == "Secret body" }) }
    }

    @Test
    fun `an app with only a proxy still shows the text of its site`() = runTest {
        realDispatcher().dispatch(granted.copy(customProxy = CustomProxy(ProxyType.HTTP, "10.0.0.1", 8080)), "Title", "Body", null, null)

        assertEquals(listOf("Title"), shownTitles)
        assertNotEquals(Notification.VISIBILITY_SECRET, shown.single().notification.visibility)
        assertEquals("Body", shown.single().notification.extras.getString(Notification.EXTRA_TEXT))
    }

    @Test
    fun `a lock that was set after the page was opened counts`() = runTest {
        realDispatcher(isPrivateNow = { true }).dispatch(granted, "Secret title", null, null, null)

        assertEquals(listOf(context.getString(R.string.notification_private_title)), shownTitles)
    }

    // Groups: Android's own one opens Shellify and clears the notifications of all apps.

    @Test
    fun `every app has a group of its own from the first notification on`() = runTest {
        val dispatcher = realDispatcher()
        dispatcher.dispatch(granted, "A", null, null, null)
        dispatcher.dispatch(granted.copy(id = 2L, name = "Other"), "B", null, null, null)
        dispatcher.dispatch(granted.copy(id = 2L, name = "Other"), "C", null, null, null)

        val groupOf = shown.associate { it.notification.extras.getString(Notification.EXTRA_TITLE) to it.notification.group }

        assertNotEquals(groupOf["A"], groupOf["B"])
        assertEquals(groupOf["B"], groupOf["C"])
        assertEquals(
            mapOf(groupOf["A"] to "Test App", groupOf["B"] to "Other"),
            summaries.associate { it.notification.group to it.notification.extras.getString(Notification.EXTRA_TITLE) },
        )
    }

    @Test
    fun `a tap on the summary opens the app and leaves the notifications alone`() = runTest {
        realDispatcher().dispatch(granted, "A", null, null, null)

        val summary = summaries.single().notification

        assertEquals(shown.single().notification.contentIntent, summary.contentIntent)
        assertEquals(0, summary.flags and Notification.FLAG_AUTO_CANCEL)
        assertNotEquals(0, shown.single().notification.flags and Notification.FLAG_AUTO_CANCEL)
        assertEquals(Notification.GROUP_ALERT_CHILDREN, summary.groupAlertBehavior)
    }

    @Test
    fun `the summary of a private app is neutral, also after a lock was set later`() = runTest {
        var isLocked = false
        val dispatcher = realDispatcher(isPrivateNow = { isLocked })
        dispatcher.dispatch(granted, "A", null, null, null)
        isLocked = true
        dispatcher.dispatch(granted, "B", null, null, null)

        val summary = summaries.single().notification

        assertEquals(context.getString(R.string.notification_private_title), summary.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(Notification.VISIBILITY_SECRET, summary.visibility)
    }

    @Test
    fun `the summary goes with the last notification that the site closes`() = runTest {
        val dispatcher = realDispatcher()
        dispatcher.dispatch(granted, "A", null, null, "a")
        dispatcher.dispatch(granted, "B", null, null, "b")
        dispatcher.dispatch(granted.copy(id = 2L), "Other", null, null, null)

        dispatcher.close(granted.id, "a")
        assertEquals(2, summaries.size)
        dispatcher.close(granted.id, "b")

        assertEquals(listOf(shown.single().notification.group), summaries.map { it.notification.group })
    }

    @Test
    fun `the summary goes although Android still lists the notifications that were just closed`() = runTest {
        realDispatcher().dispatch(granted, "A", null, null, "a")
        realDispatcher().dispatch(granted, "B", null, null, "b")
        every { mockManager.activeNotifications } returns systemManager.activeNotifications.toList()
        val dispatcher = buildDispatcher()

        dispatcher.close(granted.id, "a")
        verify(exactly = 0) { mockManager.cancel(PwaNotificationDispatcher.shadeGroup(granted.id), any()) }
        dispatcher.close(granted.id, "b")

        verify(exactly = 1) { mockManager.cancel(PwaNotificationDispatcher.shadeGroup(granted.id), any()) }
    }

    @Test
    fun `opening the app removes a summary that its last notification left behind`() = runTest {
        val dispatcher = realDispatcher()
        dispatcher.dispatch(granted, "A", null, null, "a")
        dispatcher.onAppOpened(granted.id)
        assertEquals(1, summaries.size)

        systemManager.cancel(shown.single().tag, PwaNotificationDispatcher.NOTIFICATION_ID)
        dispatcher.onAppOpened(granted.id)

        assertEquals(0, summaries.size)
    }
}
