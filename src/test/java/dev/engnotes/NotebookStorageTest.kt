package dev.engnotes

import android.app.Instrumentation
import android.content.Context
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 35])
class NotebookStorageTest {
    private val app get() = RuntimeEnvironment.getApplication() as NotesApp
    private fun launch(context: Context) =
        (Instrumentation.newApplication(NotesApp::class.java, context) as NotesApp).apply { onCreate() }

    // These XML files were written by build 7's NotesApp.update and selectLanguage.
    private fun legacy(full: Boolean, interrupted: Boolean = false) {
        val context = app.createDeviceProtectedStorageContext()
        val dir = File(context.dataDir, "shared_prefs").apply { mkdirs() }
        fun fixture(name: String) = javaClass.getResourceAsStream("/code7-$name.xml")!!.use { it.readBytes() }
        val original = fixture(if (full) "full-private" else "empty-private")
        val text = if (full) "  café 🌿\r\n\r\nواژه\t \n  café 🌿\n    " else ""
        val privateFile = File(dir, "private.xml")
        File(dir, "language.xml").writeBytes(fixture("language"))
        if (interrupted) {
            // Android backs up the old XML before writing a replacement.
            File(dir,"private.xml.bak").writeBytes(original)
            privateFile.writeText("<map><long name=\"selected\"")
        } else privateFile.writeBytes(original)
        repeat(3) {
            val current = launch(context)
            assertEquals(listOf(Notebook(1)), current.books)
            assertEquals(Note(text, Mode.DARK, Accent.ROSE), current.note)
            assertEquals(Language.PT, current.language)
            assertArrayEquals(original, privateFile.readBytes())
        }
        launch(context).createBook()
        val next = launch(context)
        assertEquals(Notebook(2), next.current)
        assertEquals("", next.note.text)
        next.selectBook(1)
        assertEquals(text, next.note.text)
    }

    @Test fun populatedUpgrade() = legacy(true)
    @Test fun emptyUpgrade() = legacy(false)
    @Test fun interruptedFirstWrite() = legacy(true, interrupted = true)

    @Test fun reloadFromDiskInIsolatedContext() {
        app.update(Note("  café 🌙\r\n森\t", Mode.DARK, Accent.GREEN))
        app.selectLanguage(Language.FA)
        app.createBook("翻訳")
        app.update(app.note.copy(text = "abc\nabc"))
        app.renameBook(1, "  فارسی  ")
        app.createBook("  ")
        app.selectBook(2)
        val cold = app.createDeviceProtectedStorageContext()
        for (key in listOf("private", "language")) {
            assertTrue(app.getSharedPreferences(key, 0).edit().commit())
            val path = "shared_prefs/$key.xml"
            File(app.dataDir,path).copyTo(File(cold.dataDir,path))
        }
        val next = launch(cold)
        assertEquals(Language.FA,next.language)
        assertEquals(listOf(Notebook(1,"  فارسی  "),Notebook(2,"翻訳"),Notebook(3)),next.books)
        assertEquals(2L,next.active)
        assertEquals(Note("abc\nabc",Mode.DARK,Accent.GREEN),next.note)
        next.selectBook(1)
        assertEquals("  café 🌙\r\n森\t",next.note.text)
        next.createBook()
        assertEquals(Notebook(4),next.current)
    }

    @Test fun rapidSwitchesAndStaleInputConnections() {
        app.createBook()
        repeat(50) { n ->
            val stale = EditorInput(app)
            stale.accept(TextFieldValue("B$n"))
            app.selectBook(1)
            stale.accept(TextFieldValue("wrong"))
            val panel = EditorInput(app)
            val full = EditorInput(app)
            panel.accept(TextFieldValue("A$n"))
            full.accept(TextFieldValue("late"))
            assertEquals("A$n", app.note.text)
            app.selectBook(2)
            stale.accept(TextFieldValue("wrong again"))
            assertEquals("B$n",app.note.text)
            val closed = EditorInput(app)
            closed.close()
            closed.accept(TextFieldValue("disposed"))
            assertEquals("B$n",app.note.text)
        }
    }

    @Test fun repeatedClearsTrackTheirOwnBooksAndExpire() {
        app.update(Note("old α"))
        app.deleteAll()
        app.createBook()
        app.update(Note("old β"))
        app.deleteAll()
        app.deleteAll()
        app.update(Note("new β"))
        app.selectBook(1)
        app.update(Note("new α"))
        assertEquals(2L,app.undoBook!!.id)
        app.undo()
        assertEquals("new α",app.note.text)
        app.undo()
        assertEquals("old α\nnew α",app.note.text)
        assertFalse(app.canUndo)
        app.selectBook(2)
        assertEquals("old β\nnew β",app.note.text)
        app.deleteAll()
        val fresh = launch(app.baseContext)
        assertFalse(fresh.canUndo)
        assertEquals("",fresh.note.text)
        assertEquals(2L, fresh.active)
    }
}
