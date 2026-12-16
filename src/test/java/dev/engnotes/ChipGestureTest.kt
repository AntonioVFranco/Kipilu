package dev.engnotes

import android.view.MotionEvent
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ChipGestureTest {
    private val dock = Dock()
    private var frame = Frame(10,300,56,56)
    private var snaps = 0
    private var taps = 0
    private var right = 390
    private var bottom = 760
    private val drag = ChipGesture(8f, 500, { x,y ->
        frame = dock.frame(10,30,right,bottom,56,352,316,x,y)
    }, {
        snaps++
        dock.release(true,0,500,frame.x+28-10,right-10)
    }, { taps++ })

    // A synthetic display sample with a separately lagging window, exactly as delivered to dispatchTouchEvent.
    private fun send(action: Int, x: Int, y: Int, applied: Frame = frame, time: Long = 80) {
        val event = MotionEvent.obtain(0,time,action,x+28f,y+28f,0)
        event.offsetLocation(-applied.x.toFloat(),-applied.y.toFloat())
        drag.dispatch(event,frame.x,frame.y)
        event.recycle()
    }

    @Test fun heldAndMovingPointerWithDelayedLayout() {
        send(MotionEvent.ACTION_DOWN,10,300)
        var applied = 10
        var oldRequest = 10
        val old = List(8) {
            // Exact 0.1 Chip equation, with the window one additional sample behind.
            val local = 50 + 28 - applied
            val dx = local - 28 + oldRequest - 10
            applied = oldRequest
            oldRequest = 10 + dx
            oldRequest
        }
        assertEquals(listOf(50,90,90,50,10,10,50,90), old)
        var previous = frame
        val path = List(8) { 50 } + (30..130 step 20) + List(5) { listOf(310,50,211,149) }.flatten()
        val actual = path.map {
            val current = frame
            send(MotionEvent.ACTION_MOVE,it,300,previous)
            previous = current
            assertEquals(0, snaps)
            frame.x
        }
        assertEquals(path,actual)
        send(MotionEvent.ACTION_UP,149,300)
        assertEquals(1,snaps)
        assertEquals(0,taps)
        assertFalse(dock.right)
    }

    @Test fun verticalAndClampedTravelOnBothEdges() {
        for (x in listOf(10,334)) {
            frame = Frame(x,300,56,56)
            val before = snaps
            send(MotionEvent.ACTION_DOWN,x,300)
            for (y in listOf(310,550,1100,540,-50,100)) {
                send(MotionEvent.ACTION_MOVE,x,y)
                assertEquals(x,frame.x)
                assertEquals(y.coerceIn(30,704),frame.y)
            }
            for (desired in listOf(-100,900,200,x)) {
                send(MotionEvent.ACTION_MOVE,desired,100)
                assertEquals(desired.coerceIn(10,334),frame.x)
            }
            assertEquals(before,snaps)
            send(MotionEvent.ACTION_UP,x,100)
            assertEquals(before+1,snaps)
            assertEquals(x==334,dock.right)
        }
        assertEquals(0,taps)
    }

    @Test fun slopCancellationTapAndRegrab() {
        send(MotionEvent.ACTION_DOWN,10,300)
        for (x in 11..18) send(MotionEvent.ACTION_MOVE,x,300)
        assertEquals(10,frame.x)
        for (x in 19..140) send(MotionEvent.ACTION_MOVE,x,300)
        assertEquals(140,frame.x)
        send(MotionEvent.ACTION_CANCEL,0,0)
        assertEquals(140,frame.x)
        assertEquals(0,taps)
        frame = frame.copy(x=98) // displayed frame partway through settle
        send(MotionEvent.ACTION_DOWN,98,300)
        send(MotionEvent.ACTION_MOVE,120,300)
        assertEquals(120,frame.x)
        send(MotionEvent.ACTION_UP,98,300)
        assertEquals(0,taps)
        send(MotionEvent.ACTION_DOWN,98,300)
        send(MotionEvent.ACTION_UP,98,300,time=700)
        assertEquals(0,taps)
        send(MotionEvent.ACTION_DOWN,98,300)
        send(MotionEvent.ACTION_UP,100,301)
        assertEquals(1,taps)
    }

    @Test fun pointerReplacementAndRotation() {
        send(MotionEvent.ACTION_DOWN,10,300)
        send(MotionEvent.ACTION_MOVE,110,560)
        drag.replace(7,650f,680f,frame.x,frame.y)
        drag.sample(0,0f,0f)
        assertEquals(Frame(110,560,56,56),frame)
        drag.sample(7,660f,670f)
        assertEquals(Frame(120,550,56,56),frame)
        right = 740
        bottom = 280
        drag.geometryChanged()
        frame = dock.frame(10,30,right,bottom,56,352,316,frame.x,frame.y)
        assertEquals(Frame(120,224,56,56),frame)
        drag.replace(7,490f,90f,frame.x,frame.y)
        drag.sample(7,520f,70f)
        assertEquals(Frame(150,204,56,56),frame)
        drag.finish(200)
        assertEquals(1,snaps)
        assertEquals(0,taps)
    }

    @Test fun indexedRawCoordinatesWithHandoffAndInsets() {
        fun dispatch(action: Int, vararg points: Pair<Int, Int>) {
            val properties = Array(points.size) { i ->
                MotionEvent.PointerProperties().apply {
                    id = points[i].first
                    toolType = MotionEvent.TOOL_TYPE_FINGER
                }
            }
            val coords = Array(points.size) { i ->
                MotionEvent.PointerCoords().apply { x = points[i].second.toFloat(); y = 328f }
            }
            val e = MotionEvent.obtain(0,100,action,points.size,properties,coords,0,0,1f,1f,
                0,0,android.view.InputDevice.SOURCE_TOUCHSCREEN,0)
            e.offsetLocation(-frame.x.toFloat(),-frame.y.toFloat())
            drag.dispatch(e,frame.x,frame.y)
            e.recycle()
        }
        dispatch(MotionEvent.ACTION_DOWN,3 to 38)
        dispatch(MotionEvent.ACTION_MOVE,3 to 138)
        dispatch(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            3 to 138,7 to 156)
        dispatch(MotionEvent.ACTION_POINTER_UP,3 to 138,7 to 156)
        assertEquals(110,frame.x)
        dispatch(MotionEvent.ACTION_MOVE,7 to 170)
        assertEquals(124,frame.x)
        drag.geometryChanged()
        dispatch(MotionEvent.ACTION_MOVE,7 to 70)
        assertEquals(124,frame.x)
        dispatch(MotionEvent.ACTION_MOVE,7 to 50)
        assertEquals(104,frame.x)
        assertEquals(0,snaps)
        dispatch(MotionEvent.ACTION_UP,7 to 50)
        assertEquals(1,snaps)
        assertEquals(0,taps)
    }
}
