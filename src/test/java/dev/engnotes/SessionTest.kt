package dev.engnotes

import android.app.Notification
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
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
import org.junit.Assert.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30,35], qualifiers = "pt-rBR-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SessionTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val app get() = ui.activity.application as NotesApp
    private val exact = "  café 🌿\r\nسلام\t \nسلام\t \n\n"
    private fun icon(label: String) = ui.onNodeWithContentDescription(label)
    private fun SemanticsNodeInteraction.invokeAction() = performSemanticsAction(SemanticsActions.OnClick)
    private fun withBubble(test: (Bubble) -> Unit) {
        ShadowSettings.setCanDrawOverlays(true)
        val controller = Robolectric.buildService(Bubble::class.java).create()
        try {
            controller.startCommand(0,1)
            ui.waitForIdle()
            assertTrue(app.problem,app.running)
            test(controller.get())
        } finally {
            controller.destroy()
        }
    }

    @Test fun deleteRepeatedlyRecreateAndRestore() {
        val clipboard = app.getSystemService(ClipboardManager::class.java)!!
        val prefs = app.getSharedPreferences("private",0)
        icon("Undo").assertDoesNotExist()
        icon("Delete all notes").assertWidthIsAtLeast(48.dp).performClick()
        icon("Undo").assertDoesNotExist()
        ui.runOnIdle {
            clipboard.setPrimaryClip(ClipData.newPlainText("synthetic","do not touch"))
            app.update(Note(exact, Mode.DARK, Accent.ROSE))
        }
        val trash = icon("Delete all notes")
        val before = trash.getUnclippedBoundsInRoot()
        trash.performTouchInput { doubleClick() }
        ui.waitForIdle()
        assertEquals(before, trash.getUnclippedBoundsInRoot())
        assertEquals(mapOf("note" to "", "mode" to "DARK", "accent" to "ROSE"),prefs.all)
        icon("Undo").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        org.robolectric.RuntimeEnvironment.setQualifiers("pt-rBR-w800dp-h360dp-land-mdpi")
        ui.activityRule.scenario.recreate()
        assertEquals(android.content.res.Configuration.ORIENTATION_LANDSCAPE,
            ui.activity.resources.configuration.orientation)
        ui.waitForIdle()
        icon("Undo").performClick()
        icon("Undo").assertDoesNotExist()
        assertEquals(Note(exact, Mode.DARK, Accent.ROSE),app.note)
        assertArrayEquals(exact.toByteArray(), prefs.getString("note",null)!!.toByteArray())
        assertEquals("do not touch",clipboard.primaryClip!!.getItemAt(0).text.toString())
    }

    @Test fun historySharedWithLiveServiceAndPreservesNewText() = withBubble {
        ui.runOnIdle { app.update(Note(exact)) }
        icon("Open notes").invokeAction()
        ui.onAllNodesWithContentDescription("Delete all notes").onLast().invokeAction()
        ui.onAllNodesWithContentDescription("Undo").assertCountEquals(2)
        icon("Collapse").invokeAction()
        ui.onNode(hasSetTextAction()).performTextInput("  追加\n")
        icon("Settings").invokeAction()
        ui.onNodeWithText("Dark").invokeAction()
        choose(Language.PT)
        icon("Voltar às notas").invokeAction()
        icon("Desfazer").invokeAction()
        ui.waitForIdle()
        assertEquals(Note(exact+"  追加\n",Mode.DARK),app.note)
        icon("Desfazer").assertDoesNotExist()
        icon("Excluir todas as notas").invokeAction()
        icon("Abrir notas").invokeAction()
        icon("Recolher").invokeAction()
        icon("Abrir notas").invokeAction()
        ui.onAllNodesWithContentDescription("Desfazer").onLast().invokeAction()
        ui.onAllNodesWithContentDescription("Desfazer").assertCountEquals(0)
        assertEquals(exact+"  追加\n",app.note.text)
    }

    private fun choose(choice: Language) {
        ui.onNodeWithTag("language").invokeAction()
        val title = app.language.resourcesFor(app).getString(R.string.language)
        ui.onAllNodesWithText(title).assertCountEquals(2)
        ui.onNodeWithTag(app.language.tag).assertIsSelected()
        ui.onNodeWithTag(choice.tag).performScrollTo().assertHeightIsAtLeast(48.dp).invokeAction()
        ui.waitForIdle()
        assertEquals(choice,app.language)
        ui.onNodeWithText(choice.autonym).assertExists()
    }

    @Test fun everyLanguageRoundTripAndLivePanel() = withBubble { service ->
        assertEquals("pt",app.resources.configuration.locales[0].language)
        assertEquals(Language.EN,app.language)
        val activity = ui.activity
        ui.runOnIdle { app.update(Note(exact)) }
        icon("Settings").invokeAction()
        icon("Open notes").invokeAction()
        val choices = Language.entries.flatMap { listOf(it,Language.EN) } +
            listOf(Language.AR,Language.TR,Language.FA,Language.UK,Language.EN)
        for (choice in choices) {
            choose(choice)
            val labels = choice.resourcesFor(app)
            val paste = labels.getString(R.string.paste)
            if (choice != Language.EN) assertNotEquals("Paste",paste)
            ui.onNodeWithText(labels.getString(R.string.theme)).assertExists()
            icon(labels.getString(R.string.collapse)).assertExists()
            icon(labels.getString(R.string.open_fullscreen)).assertWidthIsAtLeast(48.dp)
            assertEquals("Kipilu",labels.getString(R.string.app_name))
            val a = ui.onNodeWithText(paste).getUnclippedBoundsInRoot()
            val b = ui.onNodeWithText(labels.getString(R.string.copy_all)).getUnclippedBoundsInRoot()
            assertEquals(choice.tag,choice in listOf(Language.AR,Language.FA),a.left > b.left)
            val notification = shadowOf(service).lastForegroundNotification
            assertEquals(labels.getString(R.string.active),notification.extras.getString(Notification.EXTRA_TITLE))
            assertTrue(notification.extras.getString(Notification.EXTRA_TITLE)!!.startsWith("Kipilu • "))
            assertEquals(labels.getString(R.string.stop),notification.actions.single().title.toString())
            assertEquals(labels.getString(R.string.bubble),app.getSystemService(NotificationManager::class.java)!!
                .getNotificationChannel("bubble").name.toString())
            assertSame(activity,ui.activity)
            assertEquals(exact,app.note.text)
        }
    }

    @Test @Config(qualifiers = "pt-rBR-w320dp-h560dp-mdpi")
    fun pickerAndClipboardAfterSwitchOnNarrowPhone() {
        val clipboard = app.getSystemService(ClipboardManager::class.java)!!
        icon("Settings").performClick()
        ui.onNodeWithTag("language").performClick()
        ui.onNodeWithTag("ko").performScrollTo().assertIsDisplayed().performClick()
        icon("메모로 돌아가기").performClick()
        ui.runOnIdle { clipboard.setPrimaryClip(ClipData.newPlainText("synthetic"," café 🌿\r\n안녕\t ")) }
        repeat(2) { ui.onNodeWithText("붙여넣기").performClick() }
        val expected = " café 🌿\n안녕\t \n café 🌿\n안녕\t "
        icon("모든 메모 삭제").performClick()
        icon("실행 취소").performClick()
        ui.onNodeWithText("모두 복사").performClick()
        ui.waitForIdle()
        assertEquals(expected,app.note.text)
        assertEquals(expected,clipboard.primaryClip!!.getItemAt(0).text.toString())
    }

    @Test fun pasteAfterDeletionAndUndoWithoutTrailingNewline() {
        val clipboard = app.getSystemService(ClipboardManager::class.java)!!
        ui.runOnIdle {
            app.update(Note("  はい\n  はい\t"))
            clipboard.setPrimaryClip(ClipData.newPlainText("synthetic","  déjà vu\r\n  déjà vu  "))
        }
        icon("Delete all notes").performClick()
        ui.onNodeWithText("Paste").performClick()
        icon("Undo").performClick()
        ui.onNodeWithText("Copy all").performClick()
        val both = "  はい\n  はい\t\n  déjà vu\n  déjà vu  "
        assertEquals(both, app.note.text)
        assertEquals(both, clipboard.primaryClip!!.getItemAt(0).text.toString())
        icon("Undo").assertDoesNotExist()
    }

    @Test fun kipiluInLauncherAndEditorAcrossAllLocales() {
        val raw = "ENGNotes\nKipilu\n  ملاحظات  "
        ui.runOnIdle { app.update(Note(raw)) }
        assertEquals(16,Language.entries.size)
        for (choice in Language.entries) {
            ui.runOnIdle { app.selectLanguage(choice) }
            ui.onNodeWithText("Kipilu").assertIsDisplayed()
            val resources = choice.resourcesFor(app)
            assertEquals("Kipilu",resources.getString(app.applicationInfo.labelRes))
            val info = app.packageManager.getActivityInfo(ui.activity.componentName,0)
            assertEquals("Kipilu",info.loadLabel(app.packageManager).toString())
            for (id in listOf(R.string.active,R.string.try_app,R.string.allow,R.string.instructions)) {
                assertTrue(resources.getString(id).contains("Kipilu"))
                assertFalse(resources.getString(id).contains("ENGNotes"))
            }
            assertEquals(raw, app.note.text)
        }
    }

    @Test fun compactTranslatedPanels() {
        ui.runOnIdle {
            app.update(Note(exact))
            app.deleteAll()
            ui.activity.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f,1.75f)) {
                    app.Appearance {
                        Box(Modifier.size(300.dp,316.dp)) { NotesPanel(app, {}, {}, {}) }
                    }
                }
            }
        }
        for (choice in Language.entries) {
            ui.runOnIdle { app.selectLanguage(choice) }
            val labels = choice.resourcesFor(app)
            listOf(R.string.stop,R.string.collapse,R.string.delete_all,R.string.undo,R.string.open_fullscreen).forEach {
                icon(labels.getString(it)).assertIsDisplayed().assertWidthIsAtLeast(48.dp)
            }
            listOf(R.string.paste,R.string.copy_all).forEach {
                ui.onNodeWithText(labels.getString(it)).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            }
            ui.onNode(hasSetTextAction()).assertHeightIsAtLeast(56.dp)
            if (choice in listOf(Language.AR,Language.EL,Language.RU)) {
                val dir = System.getenv("ENGNOTES_QA") ?: continue
                val image = ui.onRoot().captureToImage().asAndroidBitmap()
                java.io.File(dir,"panel-"+choice.tag+".png").outputStream().use {
                    check(image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it))
                }
            }
        }
    }
}
