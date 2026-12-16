package dev.engnotes

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.view.View
import android.view.WindowManager.LayoutParams
import android.view.inspector.WindowInspector
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowViewRootImpl

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30,35], qualifiers = "pt-rBR-w320dp-h560dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WindowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val app get() = ui.activity.application as NotesApp
    private val scenario get() = ui.activityRule.scenario
    private val expand = "Open full-screen editor"
    private val exit = "Return to floating bubble"
    private fun icon(label: String) = ui.onNodeWithContentDescription(label)
    private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick)
    private fun running(test: (View) -> Unit) {
        ShadowSettings.setCanDrawOverlays(true)
        val controller = Robolectric.buildService(Bubble::class.java).create()
        try {
            controller.startCommand(0,1)
            ui.waitForIdle()
            assertTrue(app.running)
            val window = WindowInspector.getGlobalWindowViews().single {
                (it.layoutParams as LayoutParams).type == LayoutParams.TYPE_APPLICATION_OVERLAY
            }
            test(window)
        } finally { controller.destroy() }
    }

    private fun nextIntent() = shadowOf(app as Application).nextStartedActivity

    // Robolectric records rather than delivers cross-window activity launches.
    // Deliver the service's actual intent to the existing singleTask instance.
    private fun deliver(intent: Intent) {
        assertEquals(MainActivity::class.java.name, intent.component!!.className)
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, intent.flags)
        assertNull(intent.data)
        assertNull(intent.extras)
        scenario.moveToState(Lifecycle.State.STARTED)
        scenario.onActivity {
            InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it,intent)
        }
        scenario.moveToState(Lifecycle.State.RESUMED)
        ui.waitForIdle()
    }

    @Test fun paddedClipboardInActualOverlay() = running { window ->
        val clipboard = app.getSystemService(ClipboardManager::class.java)!!
        val root = Shadow.extract<ShadowViewRootImpl>(window.parent)
        ui.runOnIdle { app.update(Note(" \n\t\r\n")) }
        val terms = listOf("\r \nenvironment\n\t", "\n \r\nassess\r\n ", "\t\rcommon\n ")
        val expected = mutableListOf<String>()
        repeat(2) {
            for (term in terms) {
                icon("Open notes").tap()
                ui.runOnIdle {
                    root.callWindowFocusChanged(true)
                    clipboard.setPrimaryClip(ClipData.newPlainText("synthetic",term))
                }
                ui.waitForIdle()
                assertTrue(window.hasWindowFocus())
                ui.onAllNodesWithText("Paste").onLast().tap()
                expected += term.trim()
                val content = expected.joinToString("\n")
                ui.onAllNodesWithText("Copy all").onLast().tap()
                ui.waitForIdle()
                assertEquals(content,app.note.text)
                assertEquals(content,clipboard.primaryClip!!.getItemAt(0).text.toString())
                val field = ui.onAllNodes(hasSetTextAction()).onLast().fetchSemanticsNode()
                assertEquals(TextRange(content.length),field.config[SemanticsProperties.TextSelectionRange])
                icon("Collapse").tap()
            }
        }
    }

    @Test fun explicitExpandReusesEditorAndReturnsToSameDock() = running { window ->
        val state = app
        ui.runOnIdle { state.update(Note("prior", Mode.DARK, Accent.GREEN)) }
        icon("Settings").tap()
        // Use the other dock edge before switching surfaces.
        val changeSide = icon("Open notes").fetchSemanticsNode()
            .config[SemanticsActions.CustomActions].single()
        ui.runOnIdle { changeSide.action() }
        val params = window.layoutParams as LayoutParams
        val original = params.x to params.y
        icon("Open notes").tap()
        icon("Delete all notes").tap()
        ui.onNode(hasSetTextAction()).performTextInput("new café")
        ui.onNode(hasSetTextAction()).performSemanticsAction(SemanticsActions.SetSelection) {
            it(3,3,false)
        }
        val open = icon(expand).assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
            .fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        ui.runOnIdle { open(); open() }
        val launch = nextIntent()!!
        assertNull(nextIntent())
        assertTrue(params.flags and LayoutParams.FLAG_NOT_FOCUSABLE != 0)
        deliver(launch)
        assertEquals(View.INVISIBLE,window.visibility)
        icon("Back to notes").assertDoesNotExist()
        val field = ui.onNode(hasSetTextAction()).fetchSemanticsNode()
        assertEquals(TextRange(3),field.config[SemanticsProperties.TextSelectionRange])
        assertEquals(Note("new café",Mode.DARK,Accent.GREEN),state.note)
        icon("Undo").performClick()
        assertEquals("prior\nnew café",state.note.text)
        val activity = ui.activity
        val close = icon(exit).assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
            .fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        ui.runOnIdle { close(); close() }
        assertTrue(activity.isFinishing)
        assertTrue(state.running)
        assertEquals(View.VISIBLE,window.visibility)
        assertEquals(original, params.x to params.y)
        assertEquals(56,params.width)
        assertNull(shadowOf(state as Application).nextStartedActivity)
    }

    @Test fun newActivityOpenedByServiceReturnsEditsToReopenedPanel() = running { window ->
        val state = app
        ui.runOnIdle { state.update(Note("environment\nassess\ncommon")) }
        icon("Open notes").tap()
        icon(expand).tap()
        val launch = nextIntent()!!
        scenario.moveToState(Lifecycle.State.CREATED)
        val cold = Robolectric.buildActivity(MainActivity::class.java,launch).setup()
        try {
            ui.waitForIdle()
            assertEquals(View.INVISIBLE,window.visibility)
            ui.onNodeWithText("Kipilu").assertIsDisplayed()
            ui.onNode(hasSetTextAction()).performTextInputSelection(TextRange(11))
            ui.onNode(hasSetTextAction()).performTextInput("!")
            ui.waitForIdle()
            assertEquals("environment!\nassess\ncommon",state.note.text)
            icon(exit).performClick()
            assertTrue(cold.get().isFinishing)
        } finally { cold.close() }
        assertEquals(View.VISIBLE,window.visibility)
        icon("Open notes").tap()
        val field = ui.onNode(hasSetTextAction()).fetchSemanticsNode()
        assertEquals(state.note.text,field.config[SemanticsProperties.EditableText].text)
        assertEquals(TextRange(12),field.config[SemanticsProperties.TextSelectionRange])
        icon("Collapse").tap()
        assertNull(shadowOf(state as Application).nextStartedActivity)
        scenario.moveToState(Lifecycle.State.RESUMED)
    }

    @Test fun backFromSettingsThenEditorAfterRotation() = running { window ->
        icon("Open notes").tap()
        icon(expand).tap()
        deliver(nextIntent()!!)
        RuntimeEnvironment.setQualifiers("pt-rBR-w560dp-h320dp-land-mdpi")
        scenario.recreate()
        ui.waitForIdle()
        assertEquals(View.INVISIBLE,window.visibility)
        val activity = ui.activity
        icon("Settings").performClick()
        ui.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        icon(exit).assertExists()
        assertFalse(activity.isFinishing)
        ui.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        assertTrue(activity.isFinishing)
        assertEquals(View.VISIBLE,window.visibility)
        assertEquals(56,(window.layoutParams as LayoutParams).width)
    }

    @Test fun directLaunchRtlWithImeAndActiveBubble() = running { window ->
        ui.runOnIdle { app.selectLanguage(Language.AR) }
        scenario.recreate()
        val activity = ui.activity
        val labels = app.language.resourcesFor(app)
        val inverse = labels.getString(R.string.return_bubble)
        icon(labels.getString(R.string.open)).tap()
        icon(labels.getString(R.string.open_fullscreen)).assertHeightIsAtLeast(48.dp)
        icon(labels.getString(R.string.collapse)).tap()
        ui.runOnIdle {
            val ime = android.view.WindowInsets.Type.ime()
            activity.window.decorView.dispatchApplyWindowInsets(android.view.WindowInsets.Builder()
                .setInsets(ime,android.graphics.Insets.of(0,0,0,240)).setVisible(ime,true).build())
        }
        val target = icon(inverse).assertIsDisplayed()
        assertTrue(target.getUnclippedBoundsInRoot().left >
            icon(labels.getString(R.string.settings)).getUnclippedBoundsInRoot().left)
        target.performClick()
        assertTrue(activity.isFinishing)
        assertEquals(View.VISIBLE,window.visibility)
        assertEquals(56,(window.layoutParams as LayoutParams).width)
    }

    @Test fun offDeniedAndRevokedNeverAutoStart() {
        ShadowSettings.setCanDrawOverlays(false)
        scenario.recreate()
        icon(exit).assertDoesNotExist()
        assertFalse(app.running)
        assertNull(nextIntent())
        ShadowSettings.setCanDrawOverlays(true)
        scenario.recreate()
        icon(exit).assertDoesNotExist()
        running {
            icon(exit).assertExists()
            ShadowSettings.setCanDrawOverlays(false)
            scenario.moveToState(Lifecycle.State.STARTED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            icon(exit).assertDoesNotExist()
            assertNull(nextIntent())
            assertFalse(ui.activity.isFinishing)
        }
        assertFalse(app.running)
        assertNull(nextIntent())
    }
}
