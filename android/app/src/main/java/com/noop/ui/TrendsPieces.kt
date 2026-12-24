package com.noop.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.noop.R
import com.noop.analytics.TrendCompare
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as DateText
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

// Small parts shared by the Trends tab and the pages it opens.

internal val EnergyCyan = Color(0xFF35D0E6)
internal val EnergyDeep = Color(0xFF1D6F7C)
internal val MedalGold = Color(0xFFFFB52E)

// MARK: - Words for the six figures

internal data class Look(val icon: ImageVector, val name: Int, val tint: Color)

internal fun look(f: Figure): Look = when (f) {
    Figure.RECOVERY -> Look(TuupIcons.Shield, R.string.today_metric_charge, Palette.chargeColor)
    Figure.SLEEP -> Look(Icons.Outlined.Bedtime, R.string.nav_sleep, Palette.restColor)
    Figure.HRV -> Look(Icons.Outlined.MonitorHeart, R.string.tuup_hrv, Palette.metricCyan)
    Figure.RESTING -> Look(Icons.Filled.Favorite, R.string.tuup_resting, Palette.metricRose)
    Figure.STEPS -> Look(TuupIcons.Steps, R.string.tuup_steps, Palette.textPrimary)
    Figure.REGULARITY -> Look(Icons.Outlined.Alarm, R.string.tuup_regularity, Palette.restColor)
}

internal fun grouped(v: Double): String = String.format(Locale.getDefault(), "%,d", v.roundToInt())

internal fun oneDecimal(v: Double): String = String.format(Locale.getDefault(), "%.1f", v)

internal fun figureText(f: Figure, v: Double): String = when (f) {
    Figure.SLEEP -> spanText(v)
    Figure.STEPS -> grouped(v)
    else -> "${v.roundToInt()}"
}

internal fun figureUnit(f: Figure): String = when (f) {
    Figure.HRV -> "ms"
    Figure.RESTING -> "bpm"
    Figure.REGULARITY -> "%"
    else -> ""
}

internal fun signed(v: Double, text: (Double) -> String = { "${it.roundToInt()}" }): String =
    text(abs(v)).let { t -> if (v < 0) "\u2212$t" else "+$t" }

/** The change between two figures as they are printed, so "64 to 69" always reads "+5". */
internal fun figureDelta(f: Figure, c: TrendCompare.Change): Pair<String, String> {
    val d = (c.now.roundToInt() - c.before.roundToInt()).toDouble()
    return when (f) {
        Figure.SLEEP -> if (abs(d) >= 60) signed(d, ::spanText) to "" else signed(d) to "min"
        Figure.STEPS -> signed(d, ::grouped) to ""
        else -> signed(d) to figureUnit(f)
    }
}

internal fun dayAndMonth(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())).replace(".", "")

internal fun monthName(m: YearMonth, short: Boolean = false): String =
    m.month.getDisplayName(if (short) DateText.SHORT_STANDALONE else DateText.FULL_STANDALONE, Locale.getDefault()).trimEnd('.')

internal fun String.capital(): String = replaceFirstChar { it.titlecase(Locale.getDefault()) }

// MARK: - Page frame

/** A page opened from Trends. The tab bar stays; back returns to the tab. */
@Composable
internal fun TrendsPage(title: String, note: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onBack)
    Column(
        Modifier.fillMaxSize().background(Palette.surfaceBase).verticalScroll(rememberScrollState())
            .padding(horizontal = Metrics.screenPadding).padding(top = 10.dp, bottom = 28.dp + BottomBarStyleStore.barHeightForContent()),
        verticalArrangement = Arrangement.spacedBy(Metrics.gap),
    ) {
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) { BackButton(onBack) }
            Text(title, style = NoopType.headline.copy(fontSize = NoopType.headline.fontSize * 1.08f), color = Palette.textPrimary, maxLines = 1)
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { Note(note) }
        }
        content()
    }
}

/** What a page shows while the strap has nothing for it: the reason, in one line. */
@Composable
internal fun PageEmpty(icon: ImageVector, tint: Color, loading: Boolean, text: String) {
    NoopCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TileIcon(icon, tint, size = 40.dp)
            Spacer(Modifier.width(14.dp))
            Text(if (loading) uiString(R.string.tuup_tr_loading) else text, style = NoopType.body, color = Palette.textPrimary)
        }
    }
}

@Composable
internal fun Dotted(color: Color, text: String, modifier: Modifier = Modifier, square: Boolean = false) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(RoundedCornerShape(if (square) 3.dp else 4.dp)).background(color))
        Spacer(Modifier.width(6.dp))
        Text(text, style = NoopType.caption, color = Palette.textSecondary, maxLines = 1)
    }
}

/** A name above a figure. */
@Composable
internal fun Labelled(name: String, value: String, unit: String = "", size: Float = 20f, color: Color = Palette.textPrimary, end: Boolean = false, below: (@Composable () -> Unit)? = null) {
    Column(horizontalAlignment = if (end) Alignment.End else Alignment.Start) {
        Text(name, style = NoopType.caption, color = Palette.textSecondary, maxLines = 1)
        ValueUnit(value, unit, size, color)
        below?.invoke()
    }
}

/** Three equal cards, one figure each. */
@Composable
internal fun ThreeFacts(facts: List<Triple<String, String, String>>, colors: List<Color?> = listOf(null, null, null)) {
    Row(horizontalArrangement = Arrangement.spacedBy(Metrics.gap)) {
        facts.forEachIndexed { i, (name, value, unit) ->
            NoopCard(Modifier.weight(1f), padding = 14.dp) { Labelled(name, value, unit, color = colors[i] ?: Palette.textPrimary) }
        }
    }
}

@Composable
internal fun Caption(text: String, modifier: Modifier = Modifier, color: Color = Palette.textSecondary, bold: Boolean = false) = Text(
    text, modifier, style = NoopType.caption.copy(fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis,
)

// MARK: - Drawing helpers

/** Text on a canvas; [anchor] 0 starts at x, 0.5 is centred on it, 1 ends there. [y] is the vertical middle. */
internal fun DrawScope.label(m: TextMeasurer, text: String, style: TextStyle, color: Color, x: Float, y: Float, anchor: Float = 0.5f) {
    val r = m.measure(text, style)
    val left = (x - r.size.width * anchor).coerceIn(0f, (size.width - r.size.width).coerceAtLeast(0f))
    drawText(r, color, Offset(left, y - r.size.height / 2f))
}

internal fun curve(points: List<Offset>): Path = Path().apply {
    points.forEachIndexed { i, p ->
        if (i == 0) moveTo(p.x, p.y) else {
            val q = points[i - 1]
            val m = (q.x + p.x) / 2
            cubicTo(m, q.y, m, p.y, p.x, p.y)
        }
    }
}

internal fun hexagon(cx: Float, cy: Float, r: Float): Path = Path().apply {
    for (i in 0..5) {
        val a = Math.toRadians(60.0 * i - 90)
        val x = cx + r * kotlin.math.cos(a).toFloat()
        val y = cy + r * kotlin.math.sin(a).toFloat()
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

/** Upright bars of equal width filling the row; null is an empty slot. */
@Composable
internal fun SlimBars(values: List<Float?>, color: (Int) -> Color, height: Dp, modifier: Modifier = Modifier, gap: Dp = 3.dp, radius: Dp = 2.dp) {
    val t = rememberReveal(800)
    val empty = Palette.surfaceInset
    Canvas(modifier.fillMaxWidth().height(height).clearAndSetSemantics {}) {
        if (values.isEmpty()) return@Canvas
        val g = gap.toPx()
        val w = (size.width - g * (values.size - 1)) / values.size
        values.forEachIndexed { i, v ->
            val h = (size.height * (v ?: 0f).coerceIn(0f, 1f) * t).coerceAtLeast(3.dp.toPx())
            drawRoundRect(
                if (v == null) empty else color(i), Offset(i * (w + g), size.height - h),
                androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(radius.toPx()),
            )
        }
    }
}
