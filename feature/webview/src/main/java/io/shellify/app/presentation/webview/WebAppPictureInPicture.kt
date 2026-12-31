package io.shellify.app.presentation.webview

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import android.util.Rational
import io.shellify.app.core.video.FullScreenVideo
import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.model.isPrivate

/**
 * Lets the full screen video of one web app float over other apps when the user leaves while it plays,
 * if that is switched on for the app.
 *
 * Android 12 and later start the floating window themselves, so they must know beforehand whether they may.
 * Older versions are asked when the user leaves. [pauseMedia] is called when the user closes the window.
 */
internal class WebAppPictureInPicture(
    private val activity: Activity,
    private val pauseMedia: () -> Unit,
) {
    private val isSupported = activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    private val hasAutoEnter = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    private data class Window(val ratio: Rational, val canEnterOnLeave: Boolean)

    private var app: WebApp? = null
    private var video: FullScreenVideo? = null
    private var applied: Window? = null
    private var isFloating = false

    // Android says that the floating window is gone, but not yet whether it was closed or made large again.
    private var isLeavingWindow = false

    /** [app] is the stored one, because the switch or a lock can change while the video plays. Null if it is not stored. */
    fun onAppChanged(app: WebApp?) {
        this.app = app
        apply()
        if (isFloating && !isAllowed()) leave()
    }

    fun onVideoChanged(video: FullScreenVideo?) {
        this.video = video
        apply()
    }

    fun onUserLeaving() {
        if (hasAutoEnter || !canFloat()) return
        guarded { activity.enterPictureInPictureMode(params(window())) }
    }

    fun onModeChanged(isInPictureInPicture: Boolean, isActivityStarted: Boolean) {
        val wasFloating = isFloating
        isFloating = isInPictureInPicture
        if (isInPictureInPicture || !wasFloating) return
        if (isActivityStarted) isLeavingWindow = true else pauseMedia()
    }

    /** The video is large again. */
    fun onResume() {
        isLeavingWindow = false
    }

    /** Also called when the screen goes off, but then the window is still there. */
    fun onStop() {
        if (isLeavingWindow) pauseMedia()
        isLeavingWindow = false
    }

    /** The session ended, or the app may not float any more: nothing of it may stay on top of other apps. */
    fun leave() {
        if (!isFloating) return
        pauseMedia()
        activity.moveTaskToBack(true)
    }

    private fun isAllowed() = app?.let { it.pictureInPictureEnabled && !it.isPrivate } == true

    private fun canFloat() = isSupported && isAllowed() && video?.isPlaying == true

    private fun window(): Window = Window(
        // Keeps the last shape without a video, so that the window does not jump between two of them.
        ratio = video?.let { pictureInPictureRatio(it.width, it.height) } ?: applied?.ratio ?: Rational(DEFAULT_WIDTH, DEFAULT_HEIGHT),
        canEnterOnLeave = hasAutoEnter && canFloat(),
    )

    private fun apply() {
        if (!isSupported) return
        // Nothing to say before the first video.
        if (applied == null && !canFloat()) return
        val window = window()
        if (window == applied) return
        guarded { activity.setPictureInPictureParams(params(window)) }
        applied = window
    }

    private fun params(window: Window): PictureInPictureParams = PictureInPictureParams.Builder()
        .setAspectRatio(window.ratio)
        .apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setAutoEnterEnabled(window.canEnterOnLeave) }
        .build()

    // Android throws when it does not allow the window right now, for example on a pinned screen.
    private fun guarded(call: () -> Unit) {
        try {
            call()
        } catch (e: IllegalStateException) {
            Log.w(TAG, "No picture-in-picture: ${e.message}")
        }
    }

    private companion object {
        const val TAG = "PictureInPicture"
        const val DEFAULT_WIDTH = 16
        const val DEFAULT_HEIGHT = 9
    }
}

/** Android refuses a window that is longer or narrower than 2.39 to 1. */
internal fun pictureInPictureRatio(width: Int, height: Int): Rational {
    val longest = Rational(MAX_RATIO_LONG, MAX_RATIO_SHORT)
    val narrowest = Rational(MAX_RATIO_SHORT, MAX_RATIO_LONG)
    val ratio = Rational(width, height)
    return when {
        ratio > longest -> longest
        ratio < narrowest -> narrowest
        else -> ratio
    }
}

private const val MAX_RATIO_LONG = 239
private const val MAX_RATIO_SHORT = 100
