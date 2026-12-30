package io.shellify.app.presentation.webview

import android.app.Application
import android.content.Intent
import android.media.AudioManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AudioInterruptionsTest {

    private val app: Application = RuntimeEnvironment.getApplication()
    private val audioManager = shadowOf(app.getSystemService(AudioManager::class.java))
    private val events = mutableListOf<String>()
    private val interruptions = AudioInterruptions(app, { events += "pause" }, { events += "play" })

    private fun unplug() {
        app.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        ShadowLooper.idleMainLooper()
    }

    private fun changeFocus(change: Int) = audioManager.lastAudioFocusRequest.listener.onAudioFocusChange(change)

    @Test
    fun `unplugged headphones pause the page, but only while it plays`() {
        interruptions.onPlaying(needsFocus = false)
        interruptions.onPlaying(needsFocus = false)
        unplug()
        interruptions.onPaused()
        unplug()
        interruptions.release()
        assertEquals(listOf("pause"), events)
    }

    @Test
    fun `an engine with its own audio focus is not asked twice`() {
        assertTrue(interruptions.onPlaying(needsFocus = false))
        assertNull(audioManager.lastAudioFocusRequest)
    }

    @Test
    fun `a call pauses the page and its end lets it go on`() {
        assertTrue(interruptions.onPlaying(needsFocus = true))
        changeFocus(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        interruptions.onPaused()
        assertNull("still waits", audioManager.lastAbandonedAudioFocusRequest)
        changeFocus(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(listOf("pause", "play"), events)
    }

    @Test
    fun `another player pauses the page for good`() {
        interruptions.onPlaying(needsFocus = true)
        changeFocus(AudioManager.AUDIOFOCUS_LOSS)
        assertNotNull(audioManager.lastAbandonedAudioFocusRequest)
        assertEquals(listOf("pause"), events)
    }

    @Test
    fun `a pause by the user frees the speaker for others`() {
        interruptions.onPlaying(needsFocus = true)
        interruptions.onPaused()
        assertNotNull(audioManager.lastAbandonedAudioFocusRequest)
    }

    @Test
    fun `the page stays silent when the speaker is not free`() {
        audioManager.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        assertFalse(interruptions.onPlaying(needsFocus = true))
    }
}
