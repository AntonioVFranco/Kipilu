package dev.engnotes

import androidx.compose.ui.test.*
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.Density
import org.junit.Assert.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "pt-rBR-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditorTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    @Test fun clipboardRoundTrip() {
        val app = ui.activity.application as NotesApp
        val clipboard = ui.activity.getSystemService(android.content.ClipboardManager::class.java)!!
        ui.runOnIdle { app.update(Note("begin  \r\n\n", Mode.DARK, Accent.GREEN)) }
        val entry = "  café 🌿\r\n\r\nação\t "
        listOf(entry, entry, "  \n ", "末尾").forEach { raw ->
            val previous = app.note
            ui.runOnIdle { clipboard.setPrimaryClip(android.content.ClipData.newPlainText("test", raw)) }
            ui.waitForIdle()
            Assert.assertEquals(previous, app.note)
            ui.onNodeWithText("Paste").performClick()
            ui.waitForIdle()
        }
        val expected = "begin  \n  café 🌿\n\nação\t \n  café 🌿\n\nação\t \n末尾"
        Assert.assertEquals(expected, app.note.text)
        ui.onNodeWithText("Copy all").performClick()
        ui.waitForIdle()
        val clip = clipboard.primaryClip!!
        Assert.assertEquals("text/plain", clip.description.getMimeType(0))
        Assert.assertArrayEquals(expected.toByteArray(), clip.getItemAt(0).text.toString().toByteArray())
        val file = app.getSharedPreferences("private", 0)
        Assert.assertEquals(mapOf("note" to expected, "mode" to "DARK", "accent" to "GREEN"), file.all)
    }

    private val app get() = ui.activity.application as NotesApp
    private fun capture(name: String) {
        val dir = System.getenv("ENGNOTES_QA") ?: return
        val image = ui.onRoot().captureToImage().asAndroidBitmap()
        java.io.File(dir, "$name.png").outputStream().use {
            check(image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    private fun checkActions(gap: Int) {
        val paste = ui.onNodeWithText("Paste").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        val copy = ui.onNodeWithText("Copy all").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        val field = ui.onNode(hasSetTextAction()).getUnclippedBoundsInRoot()
        assertTrue(paste.getUnclippedBoundsInRoot().top - field.bottom >= gap.dp)
        assertTrue(copy.getUnclippedBoundsInRoot().left - paste.getUnclippedBoundsInRoot().right >= 12.dp)
    }

    @Test fun englishSettingsAndTheme() {
        assertEquals("pt", app.resources.configuration.locales[0].language)
        ui.runOnIdle { app.update(Note("café da manhã\n一緒に\n", Mode.LIGHT)) }
        checkActions(16)
        capture("full")
        ui.onNodeWithContentDescription("Settings").performClick()
        ui.onNodeWithText("Dark").performClick()
        ui.onNodeWithText("Rose").performClick()
        ui.waitForIdle()
        assertEquals(Accent.ROSE, app.note.accent)
        assertEquals(Mode.DARK, app.note.mode)
        capture("settings")
        ui.onNodeWithText("Dynamic color").performClick()
        ui.onNodeWithContentDescription("Back to notes").performClick()
        checkActions(16)
        assertEquals(Accent.DEVICE, app.note.accent)
        assertEquals("café da manhã\n一緒に\n", app.note.text)
    }

    private fun panel(width: Int, height: Int, scale: Float, mode: Mode) {
        ui.runOnIdle {
            app.update(Note("estar à vontade\nmake yourself at home\n", mode, Accent.GREEN))
            ui.activity.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f, scale)) {
                    app.Appearance {
                        Box(Modifier.size(width.dp, height.dp)) { NotesPanel(app, {}, {}, {}) }
                    }
                }
            }
        }
        ui.waitForIdle()
        ui.onNodeWithContentDescription("Collapse").assertHeightIsAtLeast(48.dp)
        ui.onNodeWithContentDescription("Stop bubble").assertWidthIsAtLeast(48.dp)
    }

    @Test fun compactDarkPanel() {
        panel(340,316,1f,Mode.DARK)
        checkActions(16)
        capture("panel")
    }

    @Test fun limitedKeyboardHeight() {
        panel(320,216,1f,Mode.LIGHT)
        checkActions(8)
        capture("short")
    }

    @Test fun largeFontPanel() {
        panel(300,316,1.75f,Mode.LIGHT)
        checkActions(16)
        capture("large")
    }

    @Test fun collapsedCloudInBothThemes() {
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        val controller = org.robolectric.Robolectric.buildService(Bubble::class.java).create()
        try {
            controller.startCommand(0,1)
            ui.waitForIdle()
            val overlay = android.view.inspector.WindowInspector.getGlobalWindowViews().single {
                (it.layoutParams as android.view.WindowManager.LayoutParams).type ==
                    android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            }
            for (mode in listOf(Mode.LIGHT, Mode.DARK)) {
                ui.runOnIdle { app.update(Note(mode = mode)) }
                ui.waitForIdle()
                ui.onNodeWithContentDescription("Open notes").assertHasClickAction()
                    .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
                ui.runOnIdle {
                    val image = android.graphics.Bitmap.createBitmap(overlay.width, overlay.height,
                        android.graphics.Bitmap.Config.ARGB_8888)
                    overlay.draw(android.graphics.Canvas(image))
                    System.getenv("ENGNOTES_QA")?.let { dir ->
                        java.io.File(dir, "chip-$mode.png").outputStream().use {
                            check(image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it))
                        }
                    }
                    val x = image.width / 2
                    val y = image.height / 2
                    val body = image.getPixel(x,y)
                    val mouth = image.getPixel(x,y+5)
                    assertEquals(255, android.graphics.Color.alpha(body))
                    assertEquals(255, android.graphics.Color.alpha(mouth))
                    assertNotEquals(body, mouth)
                    assertEquals(image.getPixel(x,5), mouth)
                }
            }
        } finally { controller.destroy() }
    }

    @Test fun bubbleService() {
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        val controller = org.robolectric.Robolectric.buildService(Bubble::class.java).create()
        try {
            controller.startCommand(0,1)
            ui.waitForIdle()
            assertTrue(app.problem,app.running)
            val overlay = android.view.inspector.WindowInspector.getGlobalWindowViews().single {
                (it.layoutParams as android.view.WindowManager.LayoutParams).type ==
                    android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            }
            val params = overlay.layoutParams as android.view.WindowManager.LayoutParams
            val clipboard = app.getSystemService(android.content.ClipboardManager::class.java)!!
            for (term in listOf("café","ação","ação")) {
                ui.onNodeWithContentDescription("Open notes").assertExists()
                assertTrue(params.flags and android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0)
                ui.runOnIdle {
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("test",term))
                    for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
                        val e = android.view.MotionEvent.obtain(0,action * 30L,action,24f,24f,0)
                        overlay.dispatchTouchEvent(e)
                        e.recycle()
                    }
                }
                ui.waitForIdle()
                assertEquals(0, params.flags and android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
                assertTrue(params.flags and android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL != 0)
                ui.onNodeWithContentDescription("Collapse").assertExists()
                // Robolectric leaves focus on the activity after changing overlay flags.
                // First exercise the denial path. Then deliver the OS focus event explicitly.
                val root = org.robolectric.shadow.api.Shadow.extract<org.robolectric.shadows.ShadowViewRootImpl>(overlay.parent)
                ui.runOnIdle { root.callWindowFocusChanged(false) }
                val previous = app.note
                ui.onAllNodesWithText("Paste").onLast().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
                ui.onNodeWithText("Try in Kipilu").assertExists()
                assertEquals(previous, app.note)
                ui.runOnIdle { root.callWindowFocusChanged(true) }
                ui.waitForIdle()
                assertTrue(overlay.hasWindowFocus())
                ui.onAllNodesWithText("Paste").onLast().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
                ui.waitForIdle()
                ui.onAllNodesWithText("Copy all").onLast().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
                assertEquals(app.note.text,clipboard.primaryClip!!.getItemAt(0).text.toString())
                ui.onNodeWithContentDescription("Collapse").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            }
            ui.waitForIdle()
            assertEquals("café\nação\nação",app.note.text)
        } finally { controller.destroy() }
    }

    @Test fun keyboardInsetsAndEditing() {
        ui.onNode(hasSetTextAction()).performClick().performTextInput("naïve  \n")
        ui.waitForIdle()
        assertEquals("naïve  \n",app.note.text)
        val before = ui.onNodeWithText("Paste").getUnclippedBoundsInRoot()
        ui.runOnIdle {
            val keyboard = android.view.WindowInsets.Type.ime()
            val insets = android.view.WindowInsets.Builder()
                .setInsets(keyboard,android.graphics.Insets.of(0,0,0,350))
                .setVisible(keyboard,true).build()
            ui.activity.window.decorView.dispatchApplyWindowInsets(insets)
        }
        ui.waitForIdle()
        checkActions(16)
        val after = ui.onNodeWithText("Paste").getUnclippedBoundsInRoot()
        assertTrue("before=$before after=$after", after.bottom <= 450.dp && after.bottom < before.bottom)
    }

    @Test fun overlayDragAndInterrupt() {
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        val controller = org.robolectric.Robolectric.buildService(Bubble::class.java).create()
        try {
            controller.startCommand(0,1)
            ui.waitForIdle()
            val window = android.view.inspector.WindowInspector.getGlobalWindowViews().single {
                (it.layoutParams as android.view.WindowManager.LayoutParams).type ==
                    android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            }
            val params = window.layoutParams as android.view.WindowManager.LayoutParams
            fun event(action:Int, rawX:Int) {
                val e = android.view.MotionEvent.obtain(0,action*30L,action,rawX.toFloat(),300f,0)
                e.offsetLocation(-params.x.toFloat(),-params.y.toFloat())
                window.dispatchTouchEvent(e)
                e.recycle()
            }
            ui.runOnIdle {
                event(android.view.MotionEvent.ACTION_DOWN,318)
                event(android.view.MotionEvent.ACTION_MOVE,180)
                assertEquals(294 - (318 - 180),params.x)
            }
            ui.waitForIdle()
            ui.runOnIdle {
                event(android.view.MotionEvent.ACTION_UP,180)
                event(android.view.MotionEvent.ACTION_DOWN,180)
                val frozen = params.x
                event(android.view.MotionEvent.ACTION_MOVE,140)
                assertEquals((frozen-40).coerceAtLeast(10),params.x)
            }
            val held = params.x
            ui.mainClock.advanceTimeBy(300)
            ui.waitForIdle()
            assertEquals(held,params.x)
            ui.runOnIdle { event(android.view.MotionEvent.ACTION_UP,140) }
            org.robolectric.shadows.ShadowLooper.idleMainLooper(500,java.util.concurrent.TimeUnit.MILLISECONDS)
            ui.waitForIdle()
            assertEquals(10,params.x)
            ui.onNodeWithContentDescription("Open notes").assertExists()
        } finally { controller.destroy() }
    }

    @Test fun presetContrast() {
        val scheme = java.util.concurrent.atomic.AtomicReference<androidx.compose.material3.ColorScheme>()
        ui.runOnIdle {
            ui.activity.setContent {
                app.Appearance { scheme.set(androidx.compose.material3.MaterialTheme.colorScheme) }
            }
        }
        for (mode in Mode.entries) for (accent in Accent.entries.filter { it != Accent.DEVICE }) {
            ui.runOnIdle { app.update(Note(mode = mode, accent = accent)) }
            ui.waitForIdle()
            val colors = scheme.get()
            for ((text, background) in listOf(colors.onPrimary to colors.primary,
                colors.primary to colors.surface,
                colors.primary to colors.surfaceContainerLow,
                colors.onPrimaryContainer to colors.primaryContainer,
                colors.onSurface to colors.surfaceContainer,
                colors.onSurfaceVariant to colors.surfaceContainer)) {
                val a = text.luminance()
                val b = background.luminance()
                assertTrue("$mode $accent", (maxOf(a,b)+.05f)/(minOf(a,b)+.05f) >= 4.5f)
            }
        }
    }
}
