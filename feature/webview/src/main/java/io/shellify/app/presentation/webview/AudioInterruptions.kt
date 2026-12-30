package io.shellify.app.presentation.webview

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager

/**
 * Tells when the sound of a page has to pause: headphones were unplugged, which neither engine handles, or
 * another app or a call needs the speaker. The second only for an engine that does not take audio focus itself.
 *
 * [onOver] follows [onInterrupted] once the page may play again.
 */
class AudioInterruptions(
    private val context: Context,
    private val onInterrupted: () -> Unit,
    private val onOver: () -> Unit,
) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private var focus: AudioFocusRequest? = null
    private var isWaiting = false
    private var isWatchingOutput = false

    private val outputReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) onInterrupted()
        }
    }

    /** Returns false if the page has to stay silent, for example during a call. */
    fun onPlaying(needsFocus: Boolean): Boolean {
        if (needsFocus && !takeFocus()) return false
        isWaiting = false
        if (!isWatchingOutput) context.registerReceiver(outputReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        isWatchingOutput = true
        return true
    }

    fun onPaused() {
        stopWatchingOutput()
        if (!isWaiting) giveUpFocus()
    }

    fun release() {
        stopWatchingOutput()
        giveUpFocus()
    }

    private fun takeFocus(): Boolean {
        if (focus != null && !isWaiting) return true
        val request = focus ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setOnAudioFocusChangeListener(::onFocusChanged)
            .build()
        val isGranted = audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (isGranted) focus = request
        return isGranted
    }

    // Android itself turns the volume down for short sounds like those of a navigation app.
    private fun onFocusChanged(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                giveUpFocus()
                onInterrupted()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                isWaiting = true
                onInterrupted()
            }
            AudioManager.AUDIOFOCUS_GAIN -> if (isWaiting) {
                isWaiting = false
                onOver()
            }
        }
    }

    private fun giveUpFocus() {
        focus?.let(audioManager::abandonAudioFocusRequest)
        focus = null
        isWaiting = false
    }

    private fun stopWatchingOutput() {
        if (isWatchingOutput) context.unregisterReceiver(outputReceiver)
        isWatchingOutput = false
    }
}
