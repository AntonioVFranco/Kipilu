package dev.engnotes

import android.view.MotionEvent
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Only the initial origin is sampled from the window. Movement uses display pixels throughout. */
internal class ChipGesture(
    private val slop: Float,
    private val longPress: Long,
    private val move: (Int, Int) -> Unit,
    private val settle: () -> Unit,
    private val tap: () -> Unit
) {
    private var pointer = -1
    private var downX = 0f
    private var downY = 0f
    private var originX = 0
    private var originY = 0
    private var time = 0L
    private var dragged = false
    private var rebase = false
    val active get() = pointer != -1

    fun down(id: Int, x: Float, y: Float, left: Int, top: Int, timestamp: Long) {
        pointer = id
        downX = x
        downY = y
        originX = left
        originY = top
        time = timestamp
        dragged = false
        rebase = false
    }

    fun replace(id: Int, x: Float, y: Float, left: Int, top: Int) {
        down(id, x, y, left, top, time)
        dragged = true
    }

    fun geometryChanged() {
        if (active) rebase = true
    }

    fun sample(id: Int, x: Float, y: Float) {
        if (!active || id != pointer || rebase) return
        val dx = x - downX
        val dy = y - downY
        if (hypot(dx, dy) > slop) dragged = true
        if (dragged) move(originX + dx.roundToInt(), originY + dy.roundToInt())
    }

    fun finish(timestamp: Long, cancelled: Boolean = false) {
        if (!active) return
        pointer = -1
        if (!cancelled && !dragged && !rebase && timestamp - time in 0 until longPress) tap()
        else settle()
    }

    fun dispatch(event: MotionEvent, left: Int, top: Int) {
        val t = event.eventTime
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> down(event.getPointerId(0), event.rawX, event.rawY, left, top, t)
            MotionEvent.ACTION_POINTER_DOWN -> dragged = true
            MotionEvent.ACTION_CANCEL -> finish(t, true)
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.actionIndex) != pointer) return
                val next = if (event.actionIndex == 0) 1 else 0
                if (next >= event.pointerCount) return finish(t, true)
                replace(event.getPointerId(next), event.getRawX(next), event.getRawY(next), left, top)
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                val i = event.findPointerIndex(pointer)
                if (i < 0) return finish(t, true)
                val x = event.getRawX(i)
                val y = event.getRawY(i)
                if (rebase) replace(pointer, x, y, left, top)
                sample(pointer, x, y)
                if (event.actionMasked == MotionEvent.ACTION_UP) finish(t)
            }
        }
    }
}
