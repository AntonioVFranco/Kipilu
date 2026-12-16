package dev.engnotes

import android.app.Instrumentation
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextRange
import org.junit.Assert.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w320dp-h560dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CaptureTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val app get() = ui.activity.application as NotesApp
    private val clipboard get() = app.getSystemService(ClipboardManager::class.java)!!
    private val prefs get() = app.getSharedPreferences("private",0)
    private val terms = listOf("\r\n \t\r\nenvironment\r\n \r\n", "\r \rassess\r\t\r", "\t\ncommon\n\n ")
    private val block = "environment\nassess\ncommon"
    private fun loadClip(text: String) {
        ui.runOnIdle { clipboard.setPrimaryClip(ClipData.newPlainText("synthetic",text)) }
    }

    @Test fun repeatedPaddedTerms() {
        ui.runOnIdle { app.update(Note("\t \n \r\n")) }
        repeat(2) { i ->
            for (term in terms) {
                loadClip(term)
                ui.onNodeWithText("Paste").performClick()
            }
            ui.onNodeWithText("Copy all").performClick()
            ui.waitForIdle()
            val saved = prefs.getString("note",null)
            val exported = clipboard.primaryClip!!.getItemAt(0).text.toString()
            assertEquals(app.note.text,saved)
            assertEquals(saved,exported)
            val exact = List(i+1) { block }.joinToString("\n")
            assertEquals(exact,exported)
            System.getenv("ENGNOTES_QA")?.let { dir ->
                val image = ui.onRoot().captureToImage().asAndroidBitmap()
                java.io.File(dir,"padded-"+(i+1)+".png").outputStream().use {
                    check(image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it))
                }
            }
            assertEquals(TextRange(exact.length),
                ui.onNode(hasSetTextAction()).fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
        }
        // Recreate application state from the same local preferences.
        val fresh = Instrumentation.newApplication(NotesApp::class.java,app.baseContext) as NotesApp
        fresh.onCreate()
        assertEquals("$block\n$block",fresh.note.text)
    }

    @Test fun copyLegacyWithoutChangingItAndUndoAfterEditing() {
        val legacy = " \r\n\t \r  naïve\t\r\n\r\n  森  \r \n"
        ui.runOnIdle { app.update(Note(legacy)) }
        ui.onNodeWithText("Copy all").performClick()
        assertEquals("  naïve\t\n\n  森  ", clipboard.primaryClip!!.getItemAt(0).text.toString())
        assertEquals(legacy,prefs.getString("note",null))
        loadClip("\n\t\r ")
        ui.onNodeWithText("Paste").performClick()
        assertEquals(legacy,app.note.text)
        ui.onNodeWithContentDescription("Delete all notes").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("β  ")
        loadClip("\t\nação\r\n \t\r\n  café\n ")
        ui.onNodeWithText("Paste").performClick()
        ui.onNodeWithContentDescription("Undo").performClick()
        ui.waitForIdle()
        assertEquals(legacy + "β  \nação\n \t\n  café",app.note.text)
        ui.onNodeWithContentDescription("Undo").assertDoesNotExist()
    }
}
