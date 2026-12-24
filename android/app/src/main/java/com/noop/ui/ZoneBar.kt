package com.noop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

// The bar that says where a number is and from which point on it stops being good. Used by Health; any page
// with zones can use it.

/** A stretch of the bar, [share] of its width. */
internal data class Zone(val share: Float, val color: Color)

/** A number written under the bar, at [at] of its width. */
internal data class ZoneMark(val at: Float, val text: String)

/**
 * [at] is where the dot sits, 0 to 1, or null for a bar with nothing to say yet. The zone under the dot is
 * bright and the others are faint. [hint] goes in the widest free space under the bar. It draws only: the caller says it out loud.
 */
@Composable
internal fun ZoneBar(zones: List<Zone>, at: Float?, marks: List<ZoneMark>, hint: String?, modifier: Modifier = Modifier, thick: Dp = 10.dp) {
    val t = rememberReveal(800)
    val knob = Palette.textPrimary
    val card = Palette.surfaceRaised
    val idle = Palette.surfaceInset
    val dot = thick + 10.dp
    Column(modifier.fillMaxWidth().clearAndSetSemantics {}) {
        Canvas(Modifier.fillMaxWidth().height(dot)) {
            val h = thick.toPx()
            val y = (size.height - h) / 2
            val gap = 2.dp.toPx()
            val round = CornerRadius(h / 2)
            val square = CornerRadius(3.dp.toPx())
            var from = 0f
            var bright: Color? = null
            zones.forEachIndexed { i, z ->
                val to = from + z.share
                val mine = at != null && at >= from && (at < to || i == zones.lastIndex)
                if (mine) bright = z.color
                val a = if (i == 0) round else square
                val b = if (i == zones.lastIndex) round else square
                val left = size.width * from + if (i == 0) 0f else gap / 2
                val right = size.width * to - if (i == zones.lastIndex) 0f else gap / 2
                drawPath(
                    Path().apply { addRoundRect(RoundRect(Rect(Offset(left, y), Size(right - left, h)), a, b, b, a)) },
                    if (at == null) idle else if (mine) z.color else z.color.copy(alpha = 0.3f),
                )
                from = to
            }
            if (at != null) {
                val r = size.height / 2
                val x = (size.width * (0.5f + (at - 0.5f) * t)).coerceIn(r, size.width - r)
                drawCircle(bright ?: knob, r, Offset(x, size.height / 2))
                drawCircle(card, r - 2.dp.toPx(), Offset(x, size.height / 2))
                drawCircle(knob, r - 5.dp.toPx(), Offset(x, size.height / 2))
            }
        }
        if (at != null && (marks.isNotEmpty() || hint != null)) Marks(marks, hint)
    }
}

@Composable
private fun Marks(marks: List<ZoneMark>, hint: String?) {
    val tick = Palette.textSecondary
    Layout({
        marks.forEach { m ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(Modifier.size(2.dp, 5.dp)) { drawRect(tick) }
                Text(m.text, style = NoopType.caption.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"), color = Palette.textPrimary, maxLines = 1)
            }
        }
        if (hint != null) Text(hint, style = NoopType.caption, color = Palette.textSecondary, maxLines = 1, modifier = Modifier.padding(top = 5.dp))
    }, Modifier.fillMaxWidth().padding(top = 4.dp)) { items, c ->
        val loose = c.copy(minWidth = 0, minHeight = 0)
        val placed = items.map { it.measure(loose) }
        val w = c.maxWidth
        val xs = marks.mapIndexed { i, m -> (w * m.at - placed[i].width / 2f).roundToInt().coerceIn(0, (w - placed[i].width).coerceAtLeast(0)) }
        layout(w, placed.maxOfOrNull { it.height } ?: 0) {
            marks.indices.forEach { placed[it].place(xs[it], 0) }
            if (hint != null) {
                // The free stretches between the numbers; an outer one is hugged by its edge, an inner one centred.
                val edges = listOf(0) + marks.indices.flatMap { listOf(xs[it], xs[it] + placed[it].width) } + w
                val free = edges.chunked(2).maxBy { it[1] - it[0] }
                val p = placed.last()
                val x = if (free[0] == 0 && free[1] != w) 0 else if (free[1] == w && free[0] != 0) w - p.width else (free[0] + free[1] - p.width) / 2
                // With very large letters there may be no room: better without the hint than over a number.
                if (p.width + 12 <= free[1] - free[0]) p.place(x, 0)
            }
        }
    }
}

/** The word for a zone with its sign, so that it never depends on color alone. */
@Composable
internal fun ZoneWord(text: String, color: Color, good: Boolean) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
    Icon(if (good) Icons.Outlined.Check else Icons.Outlined.WarningAmber, null, tint = color, modifier = Modifier.size(16.dp))
    Text(text, style = NoopType.subhead.copy(fontWeight = FontWeight.SemiBold), color = color, maxLines = 1)
}
