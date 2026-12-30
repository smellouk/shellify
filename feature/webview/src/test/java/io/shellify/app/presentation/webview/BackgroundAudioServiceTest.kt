package io.shellify.app.presentation.webview

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Parcelable
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.shellify.app.core.audio.AudioCommand
import io.shellify.app.core.audio.AudioStatus
import io.shellify.app.core.audio.PageAudio
import io.shellify.core.ui.R
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = BackgroundAudioServiceTest.TestApp::class)
class BackgroundAudioServiceTest {

    private val app = RuntimeEnvironment.getApplication() as TestApp
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val service by lazy { Robolectric.buildService(BackgroundAudioService::class.java).create() }

    private val song = PageAudio(AudioStatus.PLAYING, "Song", "Band", canSkipToNext = true)
    private val radio = AudioSession(APP_ID, isPrivate = false, "Radio", iconPath = null, song)
    private val private = AudioSession(APP_ID, isPrivate = true, null, null, PageAudio(AudioStatus.PLAYING))

    @Test
    fun `shows the title and the buttons that the page supports`() {
        play(radio)
        assertEquals("Song", foreground().title())
        assertEquals("Band", foreground().text())
        assertEquals(labels(R.string.webview_audio_pause, R.string.webview_audio_next, R.string.webview_audio_stop), foreground().buttons())
        assertNotNull(foreground().extras.getParcelable(Notification.EXTRA_MEDIA_SESSION, Parcelable::class.java))
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK, service.get().foregroundServiceType)

        app.session.value = radio.copy(audio = PageAudio(AudioStatus.PAUSED))
        idle()
        assertEquals("Radio", shown().title())
        assertNull(shown().text())
        assertEquals(labels(R.string.webview_audio_play, R.string.webview_audio_stop), shown().buttons())
    }

    @Test
    fun `a private app shows neutral text and stays off the lock screen`() {
        play(private)
        assertEquals(app.getString(R.string.webview_audio_playing), foreground().title())
        assertNull(foreground().text())
        assertNull(foreground().getLargeIcon())
        assertEquals(Notification.VISIBILITY_SECRET, foreground().visibility)
        // Android shows media notifications on the lock screen whatever their visibility is.
        assertFalse(foreground().extras.containsKey(Notification.EXTRA_MEDIA_SESSION))
        assertEquals(labels(R.string.webview_audio_pause, R.string.webview_audio_stop), foreground().buttons())
    }

    @Test
    fun `the title of the last app goes away for a private one, also when Android hides the neutral text`() {
        play(radio)
        val publicId = shadowOf(service.get() as Service).lastForegroundNotificationId
        app.session.value = private
        idle()
        assertEquals(app.getString(R.string.webview_audio_playing), foreground().title())
        assertNotEquals(publicId, shadowOf(service.get() as Service).lastForegroundNotificationId)

        app.session.value = radio
        idle()
        assertEquals("Song", foreground().title())
        assertEquals(publicId, shadowOf(service.get() as Service).lastForegroundNotificationId)
    }

    @Test
    fun `a tap opens the web app through its usual entry, which asks for the lock`() {
        play(private)
        val intent = shadowOf(foreground().contentIntent).savedIntent
        assertEquals(WebViewActivity::class.java.name, intent.component?.className)
        assertEquals(APP_ID, WebViewActivity.appIdOf(intent))
    }

    @Test
    fun `buttons reach the page, and swiping the notification away stops it`() {
        play(radio)
        val pause = shadowOf(foreground().actions.first().actionIntent).savedIntent
        service.withIntent(pause).startCommand(0, 2)
        verify { app.backgroundAudio.control(AudioCommand.PAUSE) }
        service.withIntent(shadowOf(foreground().deleteIntent).savedIntent).startCommand(0, 3)
        verify { app.backgroundAudio.control(AudioCommand.STOP) }
    }

    @Test
    fun `service ends with the sound`() {
        play(radio)
        assertFalse(isStopped())
        app.session.value = null
        idle()
        assertTrue(isStopped())
    }

    @Test
    fun `sound that already ended does not start the service`() {
        service.startCommand(0, 1)
        assertNull(shadowOf(service.get() as Service).lastForegroundNotification)
        assertTrue(isStopped())
    }

    @Test
    fun `swiping the web app away stops it, and another one does not`() {
        play(radio)
        service.get().onTaskRemoved(Intent())
        service.get().onTaskRemoved(WebViewActivity.launchIntent(app, APP_ID + 1))
        verify(exactly = 0) { app.backgroundAudio.control(any()) }
        service.get().onTaskRemoved(WebViewActivity.launchIntent(app, APP_ID))
        verify(exactly = 1) { app.backgroundAudio.control(AudioCommand.STOP) }
    }

    private fun play(session: AudioSession) {
        app.session.value = session
        service.startCommand(0, 1)
        idle()
    }

    private fun idle() = ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
    private fun isStopped() = shadowOf(service.get() as Service).isStoppedBySelf
    private fun foreground(): Notification = shadowOf(service.get() as Service).lastForegroundNotification
    private fun shown(): Notification = shadowOf(manager).getNotification(BackgroundAudioNotifications.idOf(radio))
    private fun labels(vararg ids: Int) = ids.map(app::getString)
    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
    private fun Notification.text() = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
    private fun Notification.buttons() = actions.map { it.title.toString() }

    class TestApp : Application(), WebViewServiceProvider by mockk(relaxed = true) {
        val session = MutableStateFlow<AudioSession?>(null)
        override val backgroundAudio = mockk<BackgroundAudioController>(relaxed = true) {
            every { this@mockk.session } returns this@TestApp.session
        }
    }

    private companion object {
        const val APP_ID = 7L
    }
}
