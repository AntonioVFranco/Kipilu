package dev.engnotes

import kotlin.math.roundToInt

/** All coordinates are physical pixels inside the display's safe rectangle. */
data class Frame(val x: Int, val y: Int, val width: Int, val height: Int)

class Dock {
    var right = true
    var fraction = .35f
        private set
    var open = false
        private set

    fun toggle() { open = !open }

    fun release(dragged: Boolean, duration: Long, timeout: Long, center: Int, screen: Int) {
        if (dragged) right = center >= screen / 2
        else if (duration in 0 until timeout) toggle()
    }

    fun frame(left: Int, top: Int, rightLimit: Int, bottom: Int,
              chip: Int, panelWidth: Int, panelHeight: Int, dragX: Int? = null, dragY: Int? = null): Frame {
        val available = (bottom - top).coerceAtLeast(chip)
        if (dragY != null) {
            fraction = ((dragY - top).toFloat() / (available - chip).coerceAtLeast(1)).coerceIn(0f, 1f)
        }
        val width = if (open) minOf(panelWidth, rightLimit - left) else chip
        val height = if (open) minOf(panelHeight, available) else chip
        val x = dragX?.coerceIn(left, maxOf(left, rightLimit - chip))
            ?: if (right) rightLimit - width else left
        return Frame(x, top + ((available - height) * fraction).roundToInt(), width, height)
    }
}
