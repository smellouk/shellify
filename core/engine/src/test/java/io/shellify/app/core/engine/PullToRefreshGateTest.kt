package io.shellify.app.core.engine

import android.view.MotionEvent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mozilla.geckoview.PanZoomController

class PullToRefreshGateTest {

    private val gate = PullToRefreshGate(touchSlop = 20f)

    @Test
    fun `does not block a gesture that has not started`() {
        // SwipeRefreshLayout ignores the whole gesture if it is told no before ACTION_DOWN arrives.
        assertFalse(gate.isHeldByPage)
    }

    @Test
    fun `page holds the gesture until the engine answers`() {
        down()
        drag(until = 400f)

        assertTrue(gate.isHeldByPage)
    }

    @Test
    fun `overscroll of the whole drag allows refresh`() {
        down()
        drag(until = 100f)
        gate.onTopOverscroll(distance = 80, time = 100)

        assertFalse(gate.isHeldByPage)
    }

    @Test
    fun `reaching the top of a list while scrolling does not allow refresh`() {
        down()
        drag(until = 600f)
        gate.onTopOverscroll(distance = 15, time = 600)
        gate.onTopOverscroll(distance = 300, time = 610)

        assertTrue(gate.isHeldByPage)
    }

    @Test
    fun `drag down after moving up is measured from the topmost point`() {
        down(y = 500f)
        gate.onTouch(MotionEvent.ACTION_MOVE, 100f, 10)
        gate.onTouch(MotionEvent.ACTION_MOVE, 500f, 100)
        gate.onTopOverscroll(distance = 10, time = 200)

        assertTrue(gate.isHeldByPage)
    }

    @Test
    fun `second finger keeps the gesture with the page`() {
        down()
        gate.onTouch(MotionEvent.ACTION_POINTER_DOWN, 0f, 10)
        gate.onTopOverscroll(distance = 100, time = 20)
        gate.allowRefresh()

        assertTrue(gate.isHeldByPage)
    }

    @Test
    fun `lifting or cancelling frees the next gesture`() {
        listOf(MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL).forEach { end ->
            down()
            gate.onTouch(end, 0f, 10)
            assertFalse(gate.isHeldByPage)
        }
    }

    @Test
    fun `late answer for an earlier gesture is ignored`() {
        down()
        val earlier = gate.gestureId
        gate.onTouch(MotionEvent.ACTION_UP, 0f, 10)
        down()
        gate.allowRefresh(earlier)

        assertTrue(gate.isHeldByPage)
        gate.allowRefresh(gate.gestureId)
        assertFalse(gate.isHeldByPage)
    }

    @Test
    fun `gecko result allows refresh only at the top of a page that ignores the touch`() {
        val vertical = PanZoomController.OVERSCROLL_FLAG_VERTICAL
        val handled = PanZoomController.INPUT_RESULT_HANDLED

        assertTrue(leavesTopOverscroll(handled, PanZoomController.SCROLLABLE_FLAG_BOTTOM, vertical))
        assertFalse(leavesTopOverscroll(handled, PanZoomController.SCROLLABLE_FLAG_TOP, vertical))
        assertFalse(leavesTopOverscroll(PanZoomController.INPUT_RESULT_HANDLED_CONTENT, 0, vertical))
        assertFalse(leavesTopOverscroll(handled, 0, PanZoomController.OVERSCROLL_FLAG_NONE))
    }

    private fun down(y: Float = 0f) = gate.onTouch(MotionEvent.ACTION_DOWN, y, 0)

    /** One pixel per millisecond, one event every 10 ms. */
    private fun drag(until: Float) {
        var y = 0f
        while (y < until) {
            y += 10f
            gate.onTouch(MotionEvent.ACTION_MOVE, y, y.toLong())
        }
    }
}
