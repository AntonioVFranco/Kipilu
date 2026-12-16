package dev.engnotes

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.hypot

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "xxxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IconTest {
    private fun render(d: Drawable, size: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888)
        d.setBounds(0,0,size,size)
        d.draw(Canvas(bitmap))
        return bitmap
    }

    @Test fun renderMasks() {
        val app = RuntimeEnvironment.getApplication()
        for (size in listOf(48,288)) for (round in listOf(true,false)) {
            val icon = app.getDrawable(R.mipmap.launcher) as AdaptiveIconDrawable
            val bitmap = Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val edge = size.toFloat()
            val half = edge / 2
            canvas.clipPath(android.graphics.Path().apply {
                if (round) {
                    addCircle(half,half,half,android.graphics.Path.Direction.CW)
                } else {
                    // Squircle superellipse, x^4 + y^4 = 1.
                    for (i in 0 until 360) {
                        val t = Math.toRadians(i.toDouble())
                        val u = Math.cos(t)
                        val v = Math.sin(t)
                        val r = half / Math.sqrt(Math.hypot(u*u,v*v))
                        val x = (half + u*r).toFloat()
                        val y = (half + v*r).toFloat()
                        if (i == 0) moveTo(x,y) else lineTo(x,y)
                    }
                    close()
                }
            })
            // AdaptiveIconDrawable exposes the central 72 of the 108dp layer.
            for (layer in listOf(icon.background!!,icon.foreground!!)) {
                layer.setBounds(-size/4,-size/4,size*5/4,size*5/4)
                layer.draw(canvas)
            }
            val name = if (round) "circle" else "squircle"
            System.getenv("ENGNOTES_QA")?.let { dir ->
                java.io.File(dir, "$name-$size.png").outputStream().use {
                    check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))
                }
            }
            assertEquals(0,Color.alpha(bitmap.getPixel(0,0)))
            assertEquals(255,Color.alpha(bitmap.getPixel(size/2,size/2)))
            fun sample(x: Int, y: Int) = bitmap.getPixel(x*size/48,y*size/48)
            // All four sides retain the lilac halo at both mask sizes.
            for (edgePixel in listOf(sample(24,2), sample(24,45), sample(2,24), sample(45,24))) {
                assertEquals(255, Color.alpha(edgePixel))
                assertTrue(Color.blue(edgePixel) > 235)
                assertTrue(Color.red(edgePixel) > Color.green(edgePixel) + 15)
                assertTrue(Color.blue(edgePixel) > Color.red(edgePixel) + 15)
            }
            // Two plum eyes, pink smile, lilac body and mint tuft must survive both masks.
            fun hasColor(xs: IntRange, ys: IntRange, match: (Int,Int,Int) -> Boolean) =
                xs.any { x -> ys.any { y ->
                    val color = sample(x,y)
                    match(Color.red(color), Color.green(color), Color.blue(color))
                } }
            for (eye in listOf(17..21,26..30)) {
                assertTrue(hasColor(eye,21..24) { r,g,b -> g < 100 && r < 140 && b > g })
            }
            assertTrue(hasColor(23..25,25..28) { r,g,b -> r > g + 50 && r > b + 30 })
            assertTrue(hasColor(18..23,16..19) { r,g,b -> b > g + 28 && b > r + 20 })
            assertTrue(hasColor(27..31,10..13) { r,g,b -> g > r + 45 && b > r + 25 })
        }
    }

    @Test fun threeTransparentFacialCutoutsAtSmallSizes() {
        val cloud = RuntimeEnvironment.getApplication().getDrawable(R.drawable.kipilu_cloud)!!.mutate()
        cloud.setTint(Color.rgb(73,64,154))
        for (size in listOf(24,26,32,34,240)) {
            val bitmap = render(cloud, size)
            System.getenv("ENGNOTES_QA")?.let { dir ->
                java.io.File(dir, "cloud-$size.png").outputStream().use {
                    check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))
                }
            }
            // Count separate enclosed transparent regions, ignoring the exterior.
            val clear = BooleanArray(size*size) {
                Color.alpha(bitmap.getPixel(it % size,it / size)) < 128
            }
            val holes = mutableListOf<Int>()
            for (start in clear.indices) {
                if (!clear[start]) continue
                val queue = ArrayDeque<Int>()
                fun visit(index: Int) {
                    if (clear[index]) {
                        clear[index] = false
                        queue.addLast(index)
                    }
                }
                visit(start)
                var outside = false
                var area = 0
                while (queue.isNotEmpty()) {
                    val i = queue.removeFirst()
                    area++
                    val x = i % size
                    val y = i / size
                    if (x == 0 || x == size-1 || y == 0 || y == size-1) outside = true
                    if (x > 0) visit(i-1)
                    if (x < size-1) visit(i+1)
                    if (y > 0) visit(i-size)
                    if (y < size-1) visit(i+size)
                }
                if (!outside) holes.add(area)
            }
            assertEquals("size $size regions $holes",3,holes.size)
            assertTrue(holes.all { it >= 4 })
        }
    }

    @Test fun safeZoneAndSmallSize() {
        val app = RuntimeEnvironment.getApplication()
        val icon = app.getDrawable(R.mipmap.launcher) as AdaptiveIconDrawable
        listOf(icon.foreground!!, icon.monochrome!!).forEach {
            val bitmap = render(it,432)
            var ink = 0
            for (x in 0 until 432) for (y in 0 until 432) {
                val pixel = bitmap.getPixel(x,y)
                // The outer 18dp on each side is overscan. Only the background
                // gradient may extend past the central 66dp safe circle.
                val r = Color.red(pixel)
                val g = Color.green(pixel)
                val b = Color.blue(pixel)
                // Measure the outer halo separately from the pale cloud. At xxxhdpi
                // its RGB ranges are 167..213, 115..179 and 249..252 before filtering.
                val halo = b >= 247 && r in 164..216 && g in 111..182 && r > g + 29 && b > g + 68
                if (it === icon.foreground) assertEquals(255, Color.alpha(pixel))
                val visible = Color.alpha(pixel) > 127 && (it === icon.monochrome || !halo)
                if (visible) {
                    ink++
                    assertTrue("Outside 66dp safe circle at $x,$y", hypot(x+.5-216,y+.5-216) <= 132)
                }
            }
            if (it === icon.foreground) assertTrue(ink > 28000)
            else assertTrue(ink > 20000)
        }
        assertEquals(Color.WHITE, render(icon.background!!,48).getPixel(24,24))
        // The separate notification small icon remains unchanged.
        val small = render(app.getDrawable(R.drawable.mark)!!,24)
        fun solid(x:Int,y:Int) = Color.alpha(small.getPixel(x,y)) > 127
        // Both the body and two distinct text cutouts survive rasterization.
        assertTrue(solid(6,9))
        assertFalse(solid(9,8))
        assertTrue(solid(9,11))
        assertFalse(solid(10,13))
        val badge = render(app.getDrawable(R.mipmap.launcher)!!,48)
        System.getenv("ENGNOTES_QA")?.let { dir ->
            java.io.File(dir, "launcher.png").outputStream().use {
                check(badge.compress(Bitmap.CompressFormat.PNG,100,it))
            }
        }
    }
}
