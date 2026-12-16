package dev.engnotes

import org.junit.Assert.*
import org.junit.Test

class DockTest {
    private val dock = Dock()
    private fun frame(bottom: Int = 760, x: Int? = null, y: Int? = null) =
        dock.frame(10, 30, 390, bottom, 56, 352, 316, x, y)

    @Test fun expandPasteCollapsePreservesDraggedPosition() {
        frame(x = 15, y = 580)
        dock.release(true, 90, 500, 43, 400)
        val left = frame()
        assertEquals(Frame(10, 580, 56, 56), left)
        var note = Note()
        for (term in listOf("café", "ação 🌿", "ação 🌿")) {
            dock.release(false, 110, 500, 38, 400)
            assertTrue(dock.open)
            assertEquals(10, frame().x)
            note = note.append(term)!!
            assertTrue(frame(420).let { it.y + it.height <= 420 })
            dock.toggle()
            assertEquals(left, frame())
        }
        assertEquals("café\nação 🌿\nação 🌿", note.copyAll())
    }

    @Test fun dragAndLongPressDoNotOpen() {
        frame(x = 800, y = -100)
        dock.release(true, 40, 500, 368, 400)
        dock.release(false, 700, 500, 368, 400)
        assertFalse(dock.open)
        assertEquals(Frame(334, 30, 56, 56), frame())
    }
}
