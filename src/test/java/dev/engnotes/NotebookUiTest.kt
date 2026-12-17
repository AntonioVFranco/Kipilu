package dev.engnotes

import android.content.ClipData
import android.content.ClipboardManager
import android.view.WindowManager.LayoutParams
import android.view.inspector.WindowInspector
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowViewRootImpl

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30,35], qualifiers = "pt-rBR-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NotebookUiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val app get() = ui.activity.application as NotesApp
    private val clipboard get() = app.getSystemService(ClipboardManager::class.java)!!
    private fun tag(key: String) = ui.onAllNodesWithTag(key).onLast()
    private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick)
    private fun capture(name: String) {
        val dir = System.getenv("ENGNOTES_QA") ?: return
        val bitmap = ui.onRoot().captureToImage().asAndroidBitmap()
        java.io.File(dir,"books-$name.png").outputStream().use {
            check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it))
        }
    }

    @Test fun createRenameAndUndoFromAnotherNotebook() {
        ui.onNodeWithText("Notes 1").performClick()
        tag("book-1").assertIsSelected()
        tag("add").performClick()
        tag("save-book").performClick()
        ui.onNodeWithText("Notes 2").assertIsDisplayed()
        ui.onNode(hasSetTextAction()).performTextInput("old 🌿")
        ui.onNodeWithContentDescription("Delete all notes").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("new")
        tag("notebooks").performClick()
        tag("options-2").performClick()
        ui.onNodeWithText("Rename").performClick()
        tag("book-name").performTextReplacement("سلام 🌿")
        tag("book-name").performImeAction()
        tag("notebooks").performClick()
        tag("book-1").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("first")
        capture("undo")
        ui.onNodeWithContentDescription("Undo clear in سلام 🌿").performClick()
        assertEquals("first",app.note.text)
        tag("notebooks").performClick()
        capture("list")
        tag("book-2").performClick()
        ui.onNode(hasSetTextAction()).assertTextEquals("old 🌿\nnew")
        ui.activityRule.scenario.recreate()
        ui.onNodeWithText("سلام 🌿").assertIsDisplayed()
        assertEquals("old 🌿\nnew",app.note.text)
    }

    @Test fun defaultNameCancelAndActivityBack() {
        tag("notebooks").performClick()
        tag("add").performClick()
        tag("book-name").performTextInput("cancel me")
        ui.onNodeWithText("Cancel").performClick()
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        tag("book-list").assertDoesNotExist()
        assertEquals(1, app.books.size)
        tag("notebooks").performClick()
        tag("add").performClick()
        tag("book-name").performImeAction()
        ui.waitForIdle()
        assertEquals(Notebook(2), app.current)
        ui.runOnIdle { app.selectLanguage(Language.PT) }
        tag("notebooks").assertTextEquals("Notas 2")
        ui.runOnIdle { app.renameBook(2, "Notes 2"); app.selectLanguage(Language.AR) }
        tag("notebooks").assertTextEquals("Notes 2")
    }

    @Test fun realOverlayAndActivityShareActiveContentOnly() {
        ShadowSettings.setCanDrawOverlays(true)
        val service = Robolectric.buildService(Bubble::class.java).create()
        try {
            service.startCommand(0,1)
            ui.waitForIdle()
            val window = WindowInspector.getGlobalWindowViews().single {
                (it.layoutParams as LayoutParams).type == LayoutParams.TYPE_APPLICATION_OVERLAY
            }
            val root = Shadow.extract<ShadowViewRootImpl>(window.parent)
            ui.onNode(hasSetTextAction()).performTextInput("first")
            ui.onNodeWithContentDescription("Open notes").tap()
            ui.runOnIdle { root.callWindowFocusChanged(true) }
            tag("notebooks").tap()
            tag("add").tap()
            tag("book-name").performTextInput("旅行")
            tag("save-book").tap()
            assertEquals(Notebook(2,"旅行"),app.current)
            for (text in listOf(" ", "\r\n café\r", " café")) {
                ui.runOnIdle { clipboard.setPrimaryClip(ClipData.newPlainText("synthetic",text)) }
                ui.onAllNodesWithText("Paste").onLast().tap()
                ui.waitForIdle()
                if (text.isBlank()) assertEquals("",app.note.text)
            }
            ui.onAllNodesWithText("Copy all").onLast().tap()
            assertEquals(" café\n café",clipboard.primaryClip!!.getItemAt(0).text.toString())
            repeat(3) { i ->
                tag("notebooks").tap()
                tag("book-1").tap()
                ui.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("panel $i")
                tag("notebooks").tap()
                tag("book-2").tap()
                ui.onAllNodes(hasSetTextAction()).onLast().assertTextEquals(" café\n café")
            }
            ui.onAllNodesWithContentDescription("Delete all notes").onLast().tap()
            tag("notebooks").tap()
            tag("book-1").tap()
            ui.onNodeWithContentDescription("Collapse").tap()
            ui.onNodeWithContentDescription("Undo clear in 旅行").tap()
            ui.onNodeWithText("Copy all").performClick()
            assertEquals("panel 2",clipboard.primaryClip!!.getItemAt(0).text.toString())
            tag("notebooks").performClick()
            tag("book-2").performClick()
            ui.onNode(hasSetTextAction()).assertTextEquals(" café\n café")
        } finally { service.destroy() }
    }

    @Test fun narrowPanelRtlLargeTypeAndOverflow() {
        val long = "語彙 🌙 ".repeat(12)
        ui.runOnIdle {
            repeat(14) { app.createBook() }
            app.renameBook(1, long)
            ui.activity.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f,1.75f)) {
                    app.Appearance { Box(Modifier.size(300.dp,316.dp)) { NotesPanel(app,{},{},{}) } }
                }
            }
        }
        for (language in Language.entries) {
            ui.runOnIdle { app.selectLanguage(language) }
            val labels = language.resourcesFor(app)
            val expected = labels.getString(R.string.book_default,15)
            if (language != Language.EN && language != Language.FR) assertNotEquals("Notes 15",expected)
            tag("notebooks").assertTextEquals(expected).assertHeightIsAtLeast(48.dp).tap()
            tag("add").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            tag("book-list").performScrollToIndex(14)
            tag("book-15").assertIsSelected().assertIsDisplayed()
            tag("options-15").assertWidthIsAtLeast(48.dp).tap()
            ui.onNodeWithText(labels.getString(R.string.rename)).assertIsDisplayed()
            if (language == Language.FA) capture("fa")
            tag("notebooks").tap()
            assertEquals(long, app.books.first().name)
        }
    }
}
