package com.noop.widget

import android.graphics.Bitmap
import android.graphics.Color
import org.robolectric.RuntimeEnvironment
import com.noop.NoopApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.noop.ui.BlackTokens
import com.noop.ui.DarkTokens
import com.noop.ui.LightTokens
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt-rBR", application = NoopApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetPainterTest {
    /** Every subject, size, theme and amount of data gives a picture with something on the card. */
    @Test fun everyWidgetDrawsInEverySizeAndState() {
        val app = RuntimeEnvironment.getApplication() as NoopApplication
        val sizes = listOf(40f to 40f, 78f to 100f, 160f to 90f, 170f to 230f, 250f to 60f, 360f to 110f, 354f to 220f, 370f to 460f, 800f to 300f)
        val days = listOf(WidgetSamples.full(), WidgetSamples.full().let { it.on(it.day.plusDays(1)) }, WidgetSamples.first(), WidgetSamples.empty())
        for (colors in listOf(BlackTokens, DarkTokens, LightTokens)) for (kind in WidgetKind.entries) for ((w, h) in sizes) for (day in days) {
            val picture = WidgetPainter(app, colors, WidgetSamples.now).draw(kind, day, w, h, 1f)
            assertEquals(w.toInt(), picture.width)
            assertEquals(h.toInt(), picture.height)
            assertTrue("$kind $w x $h is blank", colours(picture) > 3)
        }
    }

    private fun colours(b: Bitmap): Int {
        val p = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        return p.filter { Color.alpha(it) == 255 }.distinct().size
    }
}
