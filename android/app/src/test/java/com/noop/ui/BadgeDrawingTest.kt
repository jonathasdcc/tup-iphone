package com.noop.ui

import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BadgeDrawingTest {
    private val dir = listOf(File("src/main/assets/awards"), File("app/src/main/assets/awards")).first { it.isDirectory }

    @Test fun `every badge draws, with its groups closed`() {
        val files = dir.listFiles()!!.sorted()
        assertEquals(145, files.size)
        for (f in files) {
            val text = f.readText()
            assertEquals(f.name, text.lines().count { it.startsWith("T ") || it.startsWith("K ") }, text.lines().count { it == "Z" })
            val b = BadgeDrawing.bitmap(text, 120)
            assertTrue("${f.name} middle", b.getPixel(60, 60) ushr 24 >= 254)
            assertEquals("${f.name} corner", 0, b.getPixel(0, 0) ushr 24)
        }
    }

    @Test fun `the commands do what they say`() {
        val b: Bitmap = BadgeDrawing.bitmap("T 0.5 0.5 60 60\nF ff0000 M0 0H120V120H0Z\nZ\nK M0 0H20V20H0Z\nC 00ff00 20 20 20\nZ\nR 800000ff 0 60 40 40 0\nO ffffff 4 90 30 20", 240)
        assertEquals(0xFFFF0000.toInt(), b.getPixel(200, 200))
        assertEquals(0, b.getPixel(100, 100))
        assertEquals(0xFF00FF00.toInt(), b.getPixel(30, 30))
        assertEquals(0, b.getPixel(50, 50))
        assertTrue((b.getPixel(20, 140) ushr 24) in 127..129)
        assertEquals(0xFFFFFFFF.toInt(), b.getPixel(220, 60))
        assertEquals(0, b.getPixel(180, 60))
    }

    /** For a look at them: BADGES=/some/folder writes each at 900 pixels. */
    @Test fun `written out when asked`() {
        val out = System.getenv("BADGES") ?: return
        for (f in dir.listFiles()!!) File(out, f.nameWithoutExtension + ".png").outputStream().use { BadgeDrawing.bitmap(f.readText(), 900).compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
