package com.noop.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Line icons the Material set lacks or draws too heavily, all on a 24-unit box with one stroke width. */
internal object TuupIcons {
    private fun line(name: String, vararg paths: String): ImageVector = make(name, *paths)

    fun make(name: String, vararg paths: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEach {
                addPath(addPathNodes(it), stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
            }
        }.build()

    val Strap = line("strap", "M8 8h8v8h-8z", "M9.5 8V3.5M14.5 8V3.5M9.5 16v4.5M14.5 16v4.5")
    val Sync = line("sync", "M19.5 9A8 8 0 0 0 5 8M4.5 4v4.5H9", "M4.5 15A8 8 0 0 0 19 16M19.5 20v-4.5H15")
    val Broadcast = line("broadcast", "M12 12v0.01", "M8.500 15.500a5 5 0 0 1 0 -7M15.500 8.500a5 5 0 0 1 0 7", "M5.600 18.400a9 9 0 0 1 0 -12.800M18.400 5.600a9 9 0 0 1 0 12.800")
    val Pulse = line("pulse", "M2.5 12h4l2.5 -7l5 14l2.5 -7h5")
    val Rise = line("rise", "M3 17l6 -6l4 4l8 -8", "M15.5 7H21v5.5")
    val Breath = line("breath", "M3 8.5h10a2.6 2.6 0 1 0 -2.6 -2.6", "M3 12.5h15.4a2.6 2.6 0 1 1 -2.6 2.6", "M3 16.5h8a2.2 2.2 0 1 1 -2.2 2.2")
    val Thermo = line("thermo", "M9.8 13.6V5.2a2.2 2.2 0 0 1 4.4 0v8.4a4.2 4.2 0 1 1 -4.4 0z", "M12 10v6.5")
    val Drop = line("drop", "M12 3.5c3.6 4.3 5.8 7.1 5.8 10.2a5.8 5.8 0 0 1 -11.6 0C6.2 10.6 8.4 7.8 12 3.5z")
    val Flame = line("flame", "M12 3c.6 3.6 5.6 5.6 5.6 11a5.6 5.6 0 0 1 -11.2 0c0 -2.2 1 -3.6 2.2 -4.8c.3 1.6 1 2.4 1.9 2.8C10.300 8.600 10.600 5.600 12 3z")
    val Steps = line("steps", "M8 4.500c1.700 0 2.500 1.700 2.500 3.700c0 1.500 -.4 2.400 -.6 3.800H6.200C6 10.600 5.500 9.700 5.500 8.200c0 -2 .8 -3.700 2.500 -3.700z", "M6.400 14.500h3.300", "M16 8c1.700 0 2.500 1.700 2.500 3.700c0 1.500 -.5 2.400 -.7 3.800h-3.700c-.2 -1.400 -.6 -2.300 -.6 -3.800C13.500 9.700 14.300 8 16 8z", "M14.300 18h3.300")
    val Battery = line("battery", "M9.500 4.500V3h5v1.500", "M8 4.500h8a1.500 1.500 0 0 1 1.500 1.500v13a1.500 1.500 0 0 1 -1.500 1.500H8a1.500 1.500 0 0 1 -1.500 -1.500V6a1.500 1.500 0 0 1 1.500 -1.500z", "M9.500 13h5M9.500 16.500h5")
    val Rings = line("rings", "M20.500 12a8.500 8.500 0 1 0 -17 0a8.500 8.500 0 1 0 17 0z", "M17 12a5 5 0 1 0 -10 0a5 5 0 1 0 10 0z", "M13.500 12a1.500 1.500 0 1 0 -3 0a1.500 1.500 0 1 0 3 0z")
    val Trophy = line("trophy", "M8 4h8v6a4 4 0 0 1 -8 0z", "M8 5.500H4.500c0 3.500 1.200 5 3.800 5.500M16 5.500h3.500c0 3.500 -1.200 5 -3.800 5.500", "M12 14v3.500", "M8.500 20h7l-1 -2.500h-5z")
    val Shield = line("shield", "M12 3.200l7 2.600v5.400c0 4.600 -2.900 7.900 -7 9.600c-4.100 -1.700 -7 -5 -7 -9.600V5.800z", "M8.800 12l2.300 2.300l4.200 -4.400")
    val Seat = line("seat", "M12 9.500a3 3 0 1 0 0 -6a3 3 0 0 0 0 6z", "M5.500 20.500c0 -4.500 2.500 -7.500 6.500 -7.500s6.500 3 6.500 7.500")
    val Meal = line("meal", "M7 4v6a2.500 2.500 0 0 1 -5 0V4M4.500 4v16M19.500 20V4c-3 1 -4.500 4 -4.500 8h4.500")
    val Glass = line("glass", "M7 4h10l-.8 5.500a4.250 4.250 0 0 1 -8.400 0zM12 13.500V20M8.500 20h7")
    val Cup = line("cup", "M5 9h11v5.500A4.500 4.500 0 0 1 11.500 19h-2A4.500 4.500 0 0 1 5 14.500zM16 10.500h1.500a2.500 2.500 0 0 1 0 5H16M8.500 3.500v2M12.500 3.500v2")
    val Phone = line("phone", "M9.500 3h5a2.500 2.500 0 0 1 2.500 2.500v13a2.500 2.500 0 0 1 -2.500 2.500h-5a2.500 2.500 0 0 1 -2.500 -2.500v-13a2.500 2.500 0 0 1 2.500 -2.500z", "M11 18h2")
    val Bolt = line("bolt", "M13 3L5.500 13.500H12L11 21l7.500 -10.500H12z")
    val Minus = line("minus", "M6 12h12")
    val Plus = line("plus", "M12 6v12M6 12h12")
    val Warn = line("warn", "M12 4l9 16H3z", "M12 10v4.500M12 17.300v.1")
    /** Someone lying back in a recliner: a nap, never the night. */
    val Nap = line("nap", "M5.6 8.2a2 2 0 1 0 0 -4a2 2 0 0 0 0 4z", "M7.6 9.6l4 4.6h4.6l3.6 3", "M3.6 10.6l5.6 7h6.4l3.4 2.6", "M10.4 17.8l-1.6 3M15 17.8v3", "M14.5 4h4.2l-4.2 5h4.2")
    val Pencil = line("pencil", "M4 20l1 -4.500L16 4.500a1.800 1.800 0 0 1 2.600 0l.9 .9a1.800 1.800 0 0 1 0 2.600L8.500 19z", "M14 6.500l3.500 3.500")
    val Note = line("note", "M6 4h12v16H6z", "M9 9h6M9 13h6")
}
