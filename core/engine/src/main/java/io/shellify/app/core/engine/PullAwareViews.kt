package io.shellify.app.core.engine

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import io.shellify.app.domain.model.DEFAULT_TEXT_SIZE_PERCENT
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.PanZoomController
import kotlin.math.roundToInt

/**
 * WebView that follows the system font size while it is alive.
 *
 * WebView reads the font scale only once, on creation. The Activity keeps it across a font scale change,
 * so without this the page text would stay at the old size until the web app is reopened.
 *
 * It can also be kept in front. Otherwise a page is told that it is hidden once its window is, and then
 * WebView pauses its videos and slows its timers, so a playlist would stop after the current track.
 */
internal open class FontScaledWebView(context: Context) : WebView(context) {
    private var fontScale = context.resources.configuration.fontScale

    /** On top of the font size of the phone. */
    var textSizePercent = DEFAULT_TEXT_SIZE_PERCENT
        set(value) {
            if (field == value) return
            field = value
            applyTextZoom()
        }

    var isKeptInFront = false
        set(value) {
            if (field == value) return
            field = value
            super.onWindowVisibilityChanged(if (value) VISIBLE else windowVisibility)
        }

    override fun onWindowVisibilityChanged(visibility: Int) =
        super.onWindowVisibilityChanged(if (isKeptInFront) VISIBLE else visibility)

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (newConfig.fontScale == fontScale) return
        fontScale = newConfig.fontScale
        applyTextZoom()
    }

    private fun applyTextZoom() {
        settings.textZoom = (textSizePercent * fontScale).roundToInt()
    }
}

/** Holds a full screen video, which WebView draws in a view of its own, and keeps it in front like [FontScaledWebView]. */
@SuppressLint("ViewConstructor")
internal class FullScreenFrame(content: View) : FrameLayout(content.context) {
    init {
        addView(content)
    }

    var isKeptInFront = false
        set(value) {
            if (field == value) return
            field = value
            super.dispatchWindowVisibilityChanged(if (value) VISIBLE else windowVisibility)
        }

    override fun dispatchWindowVisibilityChanged(visibility: Int) =
        super.dispatchWindowVisibilityChanged(if (isKeptInFront) VISIBLE else visibility)
}

/**
 * GeckoSession that can be kept in front. GeckoView sets a session inactive as soon as its surface is gone,
 * and Gecko then tells the page that it is hidden and slows its timers.
 */
internal class KeepableGeckoSession(settings: GeckoSessionSettings) : GeckoSession(settings) {
    private var isWantedActive = true

    var isKeptInFront = false
        set(value) {
            if (field == value) return
            field = value
            if (!isWantedActive) super.setActive(value)
        }

    override fun setActive(active: Boolean) {
        isWantedActive = active
        if (active || !isKeptInFront) super.setActive(active)
    }
}

/**
 * WebView that tells [gate] when the page had nothing left to scroll.
 *
 * Chromium calls [overScrollBy] only with the part of a drag that no scroller consumed, wherever
 * that scroller lives: inner container, cross-origin iframe or shadow root. Drags the page handles
 * itself (preventDefault, touch-action) are never reported, so they stay with the page.
 */
@SuppressLint("ViewConstructor")
internal class PullAwareWebView(context: Context, private val gate: PullToRefreshGate) : FontScaledWebView(context) {

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        gate.onTouchEvent(event)
        return super.onTouchEvent(event)
    }

    @Suppress("LongParameterList") // framework signature
    override fun overScrollBy(
        deltaX: Int,
        deltaY: Int,
        scrollX: Int,
        scrollY: Int,
        scrollRangeX: Int,
        scrollRangeY: Int,
        maxOverScrollX: Int,
        maxOverScrollY: Int,
        isTouchEvent: Boolean,
    ): Boolean {
        if (deltaY < 0) gate.onTopOverscroll(-deltaY, SystemClock.uptimeMillis())
        return super.overScrollBy(
            deltaX, deltaY, scrollX, scrollY, scrollRangeX, scrollRangeY, maxOverScrollX, maxOverScrollY, isTouchEvent,
        )
    }
}

/**
 * GeckoView for a container that already shrinks for the keyboard.
 *
 * On attach, GeckoView installs its own listener on the window root, out of reach of the container's inset
 * handling, and reports the keyboard height to the page. On top of the smaller view that counts the
 * keyboard twice and pushes whatever a site pins to the bottom out of sight.
 */
internal open class ResizedGeckoView(context: Context) : GeckoView(context) {
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ViewCompat.setOnApplyWindowInsetsListener(rootView, null)
    }
}

/** GeckoView that asks APZ, for each new gesture, whether the page can scroll up or wants the touch. */
@SuppressLint("ViewConstructor")
internal class PullAwareGeckoView(context: Context, private val gate: PullToRefreshGate) : ResizedGeckoView(context) {

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        gate.onTouchEvent(event)
        if (event.actionMasked != MotionEvent.ACTION_DOWN) return super.onTouchEvent(event)
        val gestureId = gate.gestureId
        // Forwards the event to the session exactly like super.onTouchEvent(), plus a result.
        onTouchEventForDetailResult(event).accept { detail ->
            if (detail != null && detail.leavesTopOverscroll()) gate.allowRefresh(gestureId)
        }
        return true
    }
}

private fun PanZoomController.InputResultDetail.leavesTopOverscroll(): Boolean =
    leavesTopOverscroll(handledResult(), scrollableDirections(), overscrollDirections())

internal fun leavesTopOverscroll(handledResult: Int, scrollableDirections: Int, overscrollDirections: Int): Boolean =
    handledResult != PanZoomController.INPUT_RESULT_HANDLED_CONTENT &&
        scrollableDirections and PanZoomController.SCROLLABLE_FLAG_TOP == 0 &&
        overscrollDirections and PanZoomController.OVERSCROLL_FLAG_VERTICAL != 0
