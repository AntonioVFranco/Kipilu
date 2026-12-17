package dev.engnotes

import android.graphics.Color
import android.os.Build
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.io.File
import kotlin.math.abs
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[30,35], qualifiers="w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SelectorGeometryTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val app get() = ui.activity.application as NotesApp
    private val bar get() = ui.onNodeWithTag("notebooks")
    private val long = "Vocabulary notebook for daily reading ".repeat(3)
    private val arabic = "كلمات جديدة من القراءة اليومية ".repeat(4)

    private fun measure(name: String, rtl: Boolean, overflow: Boolean) {
        ui.waitForIdle()
        bar.assertHeightIsAtLeast(48.dp).assertHasClickAction()
        val layout = mutableListOf<TextLayoutResult>()
        bar.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layout) }
        val line = layout.single()
        val bounds = bar.fetchSemanticsNode().boundsInRoot
        val textBounds = ui.onNode(hasText(line.layoutInput.text.text) and
            hasAnyAncestor(hasTestTag("notebooks")), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(bounds.center.x, textBounds.center.x, 0.01f)
        val image = bar.captureToImage().asAndroidBitmap()
        val width = image.width
        val mid = image.height / 2
        val bg = Color.green(image.getPixel(width/2,5))
        fun ink(x: Int) = (mid-7..mid+7).any { y ->
            abs(Color.green(image.getPixel(x,y))-bg) > 32
        }
        val icon = (0 until 30).filter { ink(if (rtl) it else width-1-it) }
        val title = (30 until width-30).filter(::ink)
        val labelCenter = (line.getLineLeft(0)+line.getLineRight(0))/2f
        val delta = 30f + labelCenter - width/2f
        val stat = "$name width=$width height=${image.height} textBox=${line.size.width} boxDelta=${bounds.center.x-textBounds.center.x} lineDelta=$delta " +
            "icon=${icon.first()}..${icon.last()} ink=${title.firstOrNull()}..${title.lastOrNull()} ellipsis=${line.isLineEllipsized(0)}"
        println(stat)
        System.getenv("ENGNOTES_QA")?.let { dir ->
            val stem = "api${Build.VERSION.SDK_INT}-$name"
            File(dir,"$stem.txt").writeText(stat)
            File(dir,"$stem.png").outputStream().use {
                check(ui.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG,100,it))
            }
        }
        assertEquals(TextAlign.Center,line.layoutInput.style.textAlign)
        assertEquals(1,line.lineCount)
        assertEquals(width - 60,line.size.width)
        assertEquals(overflow,line.isLineEllipsized(0))
        if (!overflow) assertTrue(stat,abs(delta)<=1f)
        assertTrue(stat,icon.first() in 16..20 && icon.last() <= 29)
        assertTrue(stat,title.isNotEmpty())
        assertTrue(stat, !ink(if (rtl) 29 else width-30))
    }

    private fun panel(width: Int, height: Int, scale: Float = 1f) {
        ui.runOnIdle {
            ui.activity.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f,scale)) {
                    app.Appearance { Box(Modifier.size(width.dp,height.dp)) { NotesPanel(app,{},{},{}) } }
                }
            }
        }
    }

    @Test fun fullscreen() {
        measure("full", false, false)
        ui.runOnIdle { app.renameBook(1,long) }
        measure("full-long", false, true)
        ui.runOnIdle { app.selectLanguage(Language.AR); app.renameBook(1,arabic) }
        measure("full-ar", true, true)
    }

    @Test fun narrowFloating() {
        panel(352,316)
        measure("float",false,false)
        panel(340,316)
        measure("float340",false,true)
        panel(320,216)
        measure("short-default",false,true)
        ui.runOnIdle { app.renameBook(1,"A") }
        measure("short",false,false)
        ui.runOnIdle { app.selectLanguage(Language.AR); app.renameBook(1,"ورد") }
        panel(352,316)
        measure("float-short-ar",true,false)
        ui.runOnIdle { app.selectLanguage(Language.EN) }
        panel(300,316,1.75f)
        ui.runOnIdle { app.renameBook(1,long) }
        measure("float-long",false,true)
        ui.runOnIdle { app.selectLanguage(Language.AR); app.renameBook(1,arabic) }
        measure("float-ar",true,true)
    }

    @Test fun entireSelectorToggles() {
        for (language in listOf(Language.EN,Language.FA)) {
            ui.runOnIdle { app.selectLanguage(language) }
            for (x in listOf(3f, 160f, 297f, 317f)) {
                bar.performTouchInput { click(Offset(x,centerY)) }
                ui.onNodeWithTag("book-list").assertIsDisplayed()
                bar.performTouchInput { click(Offset(x,centerY)) }
                ui.onNodeWithTag("book-list").assertDoesNotExist()
            }
        }
    }
}
