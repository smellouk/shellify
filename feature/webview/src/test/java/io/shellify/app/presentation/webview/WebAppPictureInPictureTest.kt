package io.shellify.app.presentation.webview

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.util.Rational
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.shellify.app.core.video.FullScreenVideo
import io.shellify.app.domain.model.LockType
import io.shellify.app.domain.model.WebApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WebAppPictureInPictureTest {

    private val updates = mutableListOf<PictureInPictureParams>()
    private var isFeaturePresent = true
    private val activity = mockk<Activity>(relaxed = true) {
        every { packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) } answers { isFeaturePresent }
        every { setPictureInPictureParams(capture(updates)) } returns Unit
        every { enterPictureInPictureMode(any()) } returns true
    }
    private var pauses = 0
    private val pictureInPicture by lazy { WebAppPictureInPicture(activity) { pauses++ } }
    private val app = WebApp(id = 5, name = "Videos", url = "https://videos.test", pictureInPictureEnabled = true)
    private val playing = FullScreenVideo(1920, 1080, isPlaying = true)

    private fun play() {
        pictureInPicture.onAppChanged(app)
        pictureInPicture.onVideoChanged(playing)
    }

    @Test
    fun `leaving floats the video only while it plays in full screen`() {
        pictureInPicture.onAppChanged(app)
        assertTrue("nothing to say before a video", updates.isEmpty())

        pictureInPicture.onVideoChanged(playing)
        assertTrue(updates.last().isAutoEnterEnabled)
        assertEquals(Rational(16, 9), updates.last().aspectRatio)

        pictureInPicture.onVideoChanged(playing.copy(isPlaying = false))
        assertFalse(updates.last().isAutoEnterEnabled)
        pictureInPicture.onVideoChanged(playing)
        assertTrue(updates.last().isAutoEnterEnabled)
        pictureInPicture.onVideoChanged(null)
        assertFalse(updates.last().isAutoEnterEnabled)
        assertEquals(4, updates.size)
    }

    @Test
    fun `switched off, private, unknown and unsupported never float`() {
        pictureInPicture.onVideoChanged(playing)
        val off = app.copy(pictureInPictureEnabled = false)
        listOf(off, app.copy(lockType = LockType.SYSTEM), app.copy(alwaysIncognito = true), app.copy(useTor = true), null)
            .forEach(pictureInPicture::onAppChanged)
        assertTrue(updates.isEmpty())

        isFeaturePresent = false
        WebAppPictureInPicture(activity) { }.apply {
            onAppChanged(app)
            onVideoChanged(playing)
        }
        assertTrue(updates.isEmpty())
    }

    @Test
    fun `lock that is set while the video plays counts at once`() {
        play()
        pictureInPicture.onAppChanged(app.copy(lockType = LockType.SYSTEM))
        assertFalse(updates.last().isAutoEnterEnabled)
        verify(exactly = 0) { activity.moveTaskToBack(any()) }

        pictureInPicture.onAppChanged(app)
        pictureInPicture.onModeChanged(isInPictureInPicture = true, isActivityStarted = true)
        pictureInPicture.onAppChanged(app.copy(lockType = LockType.SYSTEM))
        verify(exactly = 1) { activity.moveTaskToBack(true) }
        assertEquals(1, pauses)
    }

    @Test
    fun `switching it off closes the window`() {
        play()
        pictureInPicture.onModeChanged(isInPictureInPicture = true, isActivityStarted = true)
        pictureInPicture.onAppChanged(app.copy(pictureInPictureEnabled = false))
        assertFalse(updates.last().isAutoEnterEnabled)
        verify(exactly = 1) { activity.moveTaskToBack(true) }
        assertEquals(1, pauses)
    }

    @Test
    @Config(sdk = [30])
    fun `older Android is asked when the user leaves`() {
        pictureInPicture.onUserLeaving()
        verify(exactly = 0) { activity.enterPictureInPictureMode(any()) }

        play()
        pictureInPicture.onUserLeaving()
        verify(exactly = 1) { activity.enterPictureInPictureMode(any()) }

        every { activity.enterPictureInPictureMode(any()) } throws IllegalStateException("pinned")
        pictureInPicture.onUserLeaving()
    }

    @Test
    fun `newer Android is not asked again when the user leaves`() {
        play()
        pictureInPicture.onUserLeaving()
        verify(exactly = 0) { activity.enterPictureInPictureMode(any()) }
    }

    @Test
    fun `closing the window pauses, in whatever order Android tells it`() {
        pictureInPicture.onModeChanged(isInPictureInPicture = true, isActivityStarted = true)
        pictureInPicture.onStop()
        pictureInPicture.onModeChanged(isInPictureInPicture = false, isActivityStarted = false)
        assertEquals(1, pauses)

        pictureInPicture.onModeChanged(isInPictureInPicture = true, isActivityStarted = true)
        pictureInPicture.onModeChanged(isInPictureInPicture = false, isActivityStarted = true)
        pictureInPicture.onStop()
        assertEquals(2, pauses)
    }

    @Test
    fun `making it large again and turning the screen off do not pause`() {
        pictureInPicture.onModeChanged(isInPictureInPicture = true, isActivityStarted = true)
        pictureInPicture.onStop()
        assertEquals("screen off", 0, pauses)

        pictureInPicture.onModeChanged(isInPictureInPicture = false, isActivityStarted = true)
        pictureInPicture.onResume()
        pictureInPicture.onStop()
        assertEquals("leaving later", 0, pauses)
    }

    @Test
    fun `shape stays within what Android allows`() {
        assertEquals(Rational(4, 3), pictureInPictureRatio(640, 480))
        assertEquals(Rational(9, 16), pictureInPictureRatio(1080, 1920))
        assertEquals(Rational(239, 100), pictureInPictureRatio(3000, 1000))
        assertEquals(Rational(100, 239), pictureInPictureRatio(100, 1000))
    }
}
