package io.shellify.app.core.engine

import android.view.MotionEvent

/**
 * Decides whether the current touch gesture may turn into pull-to-refresh.
 *
 * The document's own scroll position is not enough: chat-style sites keep the document still and
 * scroll an inner container, an iframe, or move content from script. Only the engine knows who
 * consumed the drag, and it answers asynchronously, so a gesture stays with the page until the
 * engine reports that nothing in the page could scroll up.
 *
 * Main thread only.
 */
internal class PullToRefreshGate(private val touchSlop: Float) {

    private enum class Gesture { NONE, UNDECIDED, PAGE, REFRESH }

    private var gesture = Gesture.NONE
    private var topmostY = 0f
    private val travelSamples = ArrayDeque<Pair<Long, Float>>()

    /** Identifies the current gesture, so that a late engine answer cannot affect the next one. */
    var gestureId = 0
        private set

    /** True while the page owns the gesture. A finished gesture never blocks the next one. */
    val isHeldByPage: Boolean
        get() = gesture == Gesture.UNDECIDED || gesture == Gesture.PAGE

    fun onTouchEvent(event: MotionEvent) = onTouch(event.actionMasked, event.y, event.eventTime)

    fun onTouch(action: Int, y: Float, time: Long) {
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                gestureId++
                gesture = Gesture.UNDECIDED
                topmostY = y
                travelSamples.clear()
                travelSamples.addLast(time to 0f)
            }
            MotionEvent.ACTION_MOVE -> if (gesture == Gesture.UNDECIDED) {
                topmostY = minOf(topmostY, y)
                travelSamples.addLast(time to y - topmostY)
                if (travelSamples.size > MAX_SAMPLES) travelSamples.removeFirst()
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (gesture == Gesture.UNDECIDED) gesture = Gesture.PAGE
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> gesture = Gesture.NONE
        }
    }

    /** The engine confirmed, for gesture [id], that no scroller under the finger can scroll up. */
    fun allowRefresh(id: Int = gestureId) {
        if (id == gestureId && gesture == Gesture.UNDECIDED) gesture = Gesture.REFRESH
    }

    /**
     * [distance] pixels of an upward scroll were left over after every scroller had its share.
     *
     * Only the first report counts. If the finger had already travelled much further than that
     * before the engine could have reacted, a scroller consumed the difference: the user is
     * scrolling back to the top of a list, which must not end in a reload.
     */
    fun onTopOverscroll(distance: Int, time: Long) {
        if (gesture != Gesture.UNDECIDED) return
        val travelled = travelSamples.lastOrNull { it.first <= time - REPORT_LATENCY_MS }?.second ?: 0f
        gesture = if (travelled <= distance + touchSlop * 2) Gesture.REFRESH else Gesture.PAGE
    }

    private companion object {
        /** Time the engine needs to turn a touch event into an overscroll report. */
        const val REPORT_LATENCY_MS = 64L
        const val MAX_SAMPLES = 64
    }
}
