package com.noop.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.noop.R
import com.noop.analytics.BodyAge
import com.noop.analytics.DayMetrics
import com.noop.analytics.MorningCheck
import com.noop.analytics.TrendCompare
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// The pages Trends opens. Each has its own picture; all of them only draw what TrendsStore worked out.

@Composable
internal fun TrendsDetailScreen(vm: AppViewModel, route: String, onBack: () -> Unit) {
    val data = rememberTrends(vm)
    val today = data?.today ?: logicalDayNow()
    val figure = Figure.entries.firstOrNull { chartRoute(it) == route }
    when {
        figure != null -> FigurePage(figure, data?.figures?.get(figure).orEmpty(), today, data == null, onBack)
        route == TrendsRoute.STRONG.route -> StrongPage(data?.minutes, onBack)
        route == TrendsRoute.ZONES.route -> ZonesPage(data?.minutes, onBack)
        route == TrendsRoute.LOAD.route -> LoadPage(data?.body, onBack)
        route == TrendsRoute.STILL.route -> StillPage(data?.minutes, today, onBack)
        route == TrendsRoute.ENERGY.route -> EnergyPage(data?.minutes, today, onBack)
        route == TrendsRoute.BODY_AGE.route -> BodyAgePage(data?.minutes, today, onBack)
        route == TrendsRoute.NIGHT_HEART.route -> NightHeartPage(data?.minutes, today, onBack)
        route == TrendsRoute.HELPS.route -> HelpsPage(data, onBack)
        else -> RecordsPage(data, today, onBack)
    }
}

// MARK: - One figure over thirty days

@Composable
private fun FigurePage(f: Figure, all: Map<String, Double>, today: LocalDate, loading: Boolean, onBack: () -> Unit) =
    TrendsPage(uiString(look(f).name), uiString(R.string.tuup_tr_30_days), onBack) {
        val from = today.minusDays(29)
        val points = (0L..29L).mapNotNull { i -> all[from.plusDays(i).toString()]?.let { i.toInt() to it } }
        if (points.size < 2) {
            PageEmpty(look(f).icon, look(f).tint, loading, uiString(R.string.tuup_tr_need_days))
            return@TrendsPage
        }
        val usual = remember(all, today) { usualFor(all, today, f) }
        // Today's steps are still being counted, so they are drawn but not judged.
        val judged = if (f == Figure.STEPS) points.filter { it.first != 29 } else points
        val (lastIndex, last) = points.last()
        val unit = figureUnit(f)
        val line = Palette.chargeColor
        val off = Palette.statusWarning
        val estimate = Palette.metricCyan
        fun poor(v: Double) = usual != null && (if (f.rule.higherIsBetter) v < usual.low else v > usual.high)
        NoopCard {
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                    Labelled(if (lastIndex == 29) uiString(R.string.today_day_today) else dayAndMonth(from.plusDays(lastIndex.toLong())), figureText(f, last), unit, 38f)
                    if (usual != null) {
                        val s = TrendCompare.standing(last, usual, f.rule.higherIsBetter)
                        val (word, color) = when {
                            f == Figure.STEPS && lastIndex == 29 -> "" to Palette.textSecondary
                            s == TrendCompare.Standing.NORMAL -> uiString(R.string.tuup_tr_in_range) to Palette.chargeColor
                            s == TrendCompare.Standing.GREAT -> uiString(R.string.tuup_tr_better_than_range) to Palette.chargeColor
                            s == TrendCompare.Standing.LOW -> uiString(R.string.tuup_tr_below_range) to off
                            else -> uiString(R.string.tuup_tr_above_range) to off
                        }
                        Labelled(uiString(R.string.tuup_tr_usual), "${figureText(f, usual.low)} \u2013 ${figureText(f, usual.high)}", end = true) { if (word.isNotEmpty()) Caption(word, color = color, bold = true) }
                    }
                }
                Spacer(Modifier.height(16.dp))
                val t = rememberReveal(1300)
                val pulse = rememberPulse()
                val measurer = rememberTextMeasurer()
                val small = NoopType.captionNumber
                val muted = Palette.textSecondary
                val dot = Palette.textPrimary
                Canvas(Modifier.fillMaxWidth().height(170.dp).clearAndSetSemantics {}) {
                    val side = 44.dp.toPx()
                    val w = size.width - side
                    val lo = minOf(points.minOf { it.second }, usual?.low ?: Double.MAX_VALUE)
                    val hi = maxOf(points.maxOf { it.second }, usual?.high ?: -Double.MAX_VALUE)
                    val pad = 8.dp.toPx()
                    val span = (hi - lo).takeIf { it > 0 } ?: 1.0
                    fun x(i: Int) = 5.dp.toPx() + (w - 10.dp.toPx()) * i / 29f
                    fun y(v: Double) = pad + (size.height - pad * 2) * (1 - ((v - lo) / span).toFloat())
                    if (usual != null) {
                        drawRoundRect(line.copy(alpha = 0.18f), Offset(0f, y(usual.high)), Size(w, (y(usual.low) - y(usual.high)).coerceAtLeast(2f)), CornerRadius(8.dp.toPx()))
                        label(measurer, figureText(f, usual.high), small, muted, size.width, y(usual.high), 1f)
                        if (y(usual.low) - y(usual.high) > 14.dp.toPx()) label(measurer, figureText(f, usual.low), small, muted, size.width, y(usual.low), 1f)
                    }
                    val pts = points.map { (i, v) -> Offset(x(i), y(v)) }
                    clipRect(right = w * t + 1f) {
                        lineChartSegmentRanges(pts.size, hrGapSegmentIds(points.map { it.first.toLong() }, 1L)).also { runs ->
                            runs.zipWithNext { a, b -> drawEstimate(pts[a.last], pts[b.first], estimate, 2.dp.toPx()) }
                        }.forEach { run ->
                            val part = pts.subList(run.first, run.last + 1)
                            if (part.size == 1) drawCircle(line, 2.dp.toPx(), part[0])
                            else drawPath(curve(part), line, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                        }
                    }
                    if (t > 0.97f) {
                        judged.filter { poor(it.second) }.forEach { (i, v) -> drawCircle(off, 4.dp.toPx(), Offset(x(i), y(v))) }
                        drawCircle(dot.copy(alpha = 0.35f * (1 - pulse)), 5.dp.toPx() * (1 + 1.2f * pulse), pts.last())
                        drawCircle(dot, 5.dp.toPx(), pts.last())
                    }
                }
                AxisLabels(listOf(0L, 7L, 14L, 22L, 29L).map { dayAndMonth(from.plusDays(it)) }, Modifier.padding(top = 8.dp, end = 40.dp))
                if (points.zipWithNext().any { (a, b) -> b.first - a.first > 1 }) {
                    Spacer(Modifier.height(8.dp))
                    Legend(uiString(R.string.tuup_estimate), estimate, start = 0.dp)
                }
            }
        }
        if (judged.isNotEmpty()) {
            val v = judged.map { it.second }
            ThreeFacts(listOf(uiString(R.string.tuup_tr_average) to v.average(), uiString(R.string.tuup_tr_lowest) to v.min(), uiString(R.string.tuup_tr_highest) to v.max()).map { (n, x) -> Triple(n, figureText(f, x), if (f == Figure.SLEEP || f == Figure.STEPS) "" else unit) })
        }
        if (usual != null) NoopCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).clip(CircleShape).background(off))
                Spacer(Modifier.width(9.dp))
                Text(uiString(if (f.rule.higherIsBetter) R.string.tuup_tr_days_below else R.string.tuup_tr_days_above), style = NoopType.subhead, color = Palette.textPrimary, modifier = Modifier.weight(1f))
                ValueUnit("${judged.count { poor(it.second) }}", uiString(R.string.tuup_out_of, judged.size), 18f)
            }
        }
        NoopCard {
            Text(
                uiString(
                    when (f) {
                        Figure.RECOVERY -> R.string.tuup_tr_say_recovery
                        Figure.SLEEP -> R.string.tuup_tr_say_sleep
                        Figure.HRV -> R.string.tuup_tr_say_hrv
                        Figure.RESTING -> R.string.tuup_tr_say_resting
                        Figure.STEPS -> R.string.tuup_tr_say_steps
                        Figure.REGULARITY -> R.string.tuup_tr_say_regularity
                    },
                ),
                style = NoopType.subhead, color = Palette.textPrimary,
            )
        }
    }

// MARK: - Heart zones

@Composable
private fun ZonesPage(m: TrendsMinutes?, onBack: () -> Unit) = TrendsPage(uiString(R.string.tuup_tr_zones), uiString(R.string.tuup_tr_7_days), onBack) {
    val sum = m?.zoneSum(7)
    if (sum == null) {
        PageEmpty(Icons.Filled.Favorite, Palette.metricRose, m == null, uiString(R.string.tuup_tr_need_heart))
        return@TrendsPage
    }
    val before = if (m.zones.dropLast(7).takeLast(7).count { it.second != null } >= 4) m.zoneSum(7, back = 7) else null
    NoopCard { ZoneRows(sum, before, m.zoneSet) }
    val days = m.zones.takeLast(7)
    NoopCard {
        Column {
            CardHead(uiString(R.string.tuup_tr_per_day)) { Note(uiString(R.string.tuup_tr_zones_2_up)) }
            Spacer(Modifier.height(12.dp))
            val top = days.maxOf { (_, z) -> z?.drop(1)?.sum() ?: 0 }.coerceAtLeast(30)
            val t = rememberReveal(800)
            Row {
                days.forEach { (d, z) ->
                    val now = d == days.last().first
                    val total = z?.drop(1)?.sum()
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Caption(total?.toString() ?: "\u2013", color = if (now) Palette.textPrimary else Palette.textSecondary, bold = true)
                        Spacer(Modifier.height(7.dp))
                        Column(Modifier.height(100.dp), verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.Bottom)) {
                            if ((total ?: 0) == 0) Box(Modifier.width(26.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Palette.surfaceInset))
                            else for (i in 4 downTo 1) if (z!![i] > 0) {
                                Box(Modifier.width(26.dp).height((92.dp * (z[i].toFloat() / top) * t).coerceAtLeast(3.dp)).clip(RoundedCornerShape(4.dp)).background(Palette.hrZoneColor(i + 1)))
                            }
                        }
                        Spacer(Modifier.height(7.dp))
                        Caption(dayLetter(d), color = if (now) Palette.textPrimary else Palette.textSecondary, bold = now)
                    }
                }
            }
        }
    }
    NoopCard {
        Column {
            CardHead(uiString(R.string.tuup_tr_last_weeks)) { Note(uiString(R.string.tuup_tr_zones_2_up)) }
            Spacer(Modifier.height(6.dp))
            val weeks = (0..3).map { m.zoneSum(7, back = 7 * it) }
            val top = weeks.maxOf { it?.drop(1)?.sum() ?: 0 }.coerceAtLeast(1)
            weeks.forEachIndexed { i, w ->
                val total = w?.drop(1)?.sum() ?: 0
                Row(Modifier.fillMaxWidth().height(38.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (i == 0) uiString(R.string.tuup_tr_this_week) else if (i == 1) uiString(R.string.tuup_tr_last_week) else uiString(R.string.tuup_tr_weeks_ago, i), style = NoopType.subhead, color = if (i == 0) Palette.textPrimary else Palette.textSecondary, maxLines = 1, modifier = Modifier.width(104.dp))
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (total > 0) for (z in 1..4) if (w!![z] > 0) Box(Modifier.weight(w[z].toFloat()).height(10.dp).clip(RoundedCornerShape(4.dp)).background(Palette.hrZoneColor(z + 1)))
                        if (total < top) Spacer(Modifier.weight((top - total).toFloat()))
                    }
                    Text(if (w == null) "\u2013" else spanShort(total), style = NoopType.bodyNumber, color = Palette.textPrimary, textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.width(66.dp))
                }
            }
        }
    }
    NoopCard {
        Column {
            CardHead(uiString(R.string.tuup_tr_zones_for)) {}
            Spacer(Modifier.height(4.dp))
            for (z in 5 downTo 1) {
                if (z < 5) RowLine()
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(24.dp).clip(RoundedCornerShape(7.dp)).background(Palette.hrZoneColor(z)), contentAlignment = Alignment.Center) { Text("$z", style = NoopType.captionNumber.copy(fontWeight = FontWeight.Bold), color = Color(0xFF0B0C0F)) }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(uiString(listOf(R.string.tuup_le_z1_for, R.string.tuup_le_z2_for, R.string.tuup_le_z3_for, R.string.tuup_le_z4_for, R.string.tuup_le_z5_for)[z - 1]), style = NoopType.subhead.copy(fontWeight = FontWeight.SemiBold), color = Palette.textPrimary)
                        Caption(uiString(listOf(R.string.tuup_le_z1_feel, R.string.tuup_le_z2_feel, R.string.tuup_le_z3_feel, R.string.tuup_le_z4_feel, R.string.tuup_le_z5_feel)[z - 1]))
                    }
                }
            }
        }
    }
}

// MARK: - Training load

@Composable
private fun LoadPage(b: BodyNumbers?, onBack: () -> Unit) = TrendsPage(uiString(R.string.tuup_tr_load), uiString(R.string.tuup_tr_7_days), onBack) {
    val l = b?.load
    if (l == null) {
        PageEmpty(TuupIcons.Bolt, Palette.effortColor, b == null, uiString(R.string.tuup_tr_load_wait))
        return@TrendsPage
    }
    val scale = UnitPrefs.effortScale(LocalContext.current)
    val tint = if (l.level == 0) Palette.chargeColor else Palette.statusWarning
    NoopCard {
        Column {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                Labelled(uiString(R.string.tuup_tr_load_vs), "${l.pct}%", size = 44f)
                Text(loadWord(l), style = NoopType.headline, color = tint)
            }
            Spacer(Modifier.height(16.dp))
            LoadBar(l)
            Spacer(Modifier.height(8.dp))
            Caption(uiString(R.string.tuup_tr_load_range, DayMetrics.Load.easing, DayMetrics.Load.heavy))
        }
    }
    ThreeFacts(listOf(
        Triple(uiString(R.string.tuup_tr_7_days), UnitFormatter.effortDisplay(l.week, scale), ""),
        Triple(uiString(R.string.tuup_tr_28_days), UnitFormatter.effortDisplay(l.month, scale), ""),
        Triple(uiString(R.string.tuup_tr_highest), UnitFormatter.effortDisplay(b.effort.takeLast(7).mapNotNull { it.second }.max(), scale), ""),
    ))
    NoopCard {
        Column {
            CardHead(uiString(R.string.tuup_tr_load_days)) {}
            Spacer(Modifier.height(14.dp))
            WeekColumns(b.effort.takeLast(7).map { (d, v) -> WeekBar(dayLetter(d), v, v?.let { UnitFormatter.effortDisplay(it, scale) }, Palette.effortColor, false) })
        }
    }
    NoopCard { Text(uiString(R.string.tuup_tr_load_say), style = NoopType.subhead, color = Palette.textPrimary) }
}

// MARK: - Strong minutes

@Composable
private fun StrongPage(m: TrendsMinutes?, onBack: () -> Unit) = TrendsPage(uiString(R.string.tuup_tr_strong), uiString(R.string.tuup_tr_7_days), onBack) {
    val orange = Palette.effortColor
    val amber = Palette.statusWarning
    val days = m?.strong?.takeLast(7).orEmpty()
    val known = days.mapNotNull { it.second }
    if (known.isEmpty()) {
        PageEmpty(TuupIcons.Flame, orange, m == null, uiString(R.string.tuup_tr_need_heart))
        return@TrendsPage
    }
    val moderate = known.sumOf { it.moderate }
    val vigorous = known.sumOf { it.vigorous }
    val points = moderate + 2 * vigorous
    val goal = DayMetrics.weeklyGoal
    Box(Modifier.fillMaxWidth().height(224.dp), contentAlignment = Alignment.TopCenter) {
        ArcGauge(points / goal.toDouble(), orange, Modifier.size(252.dp), stroke = 17.dp, ticks = true) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CountUpText(points.toDouble(), { "${it.roundToInt()}" }, style = NoopType.number(50f), color = Palette.textPrimary)
                Note(uiString(R.string.tuup_tr_of_minutes, goal))
                Text(if (points >= goal) uiString(R.string.tuup_target_met) else uiString(R.string.tuup_tr_missing, goal - points), style = NoopType.subhead.copy(fontWeight = FontWeight.SemiBold), color = orange)
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Metrics.gap)) {
        ZonePart(uiString(R.string.tuup_tr_moderate), listOf(2 to Palette.zone2, 3 to Palette.zone3), moderate, "= $moderate", moderate / points.coerceAtLeast(1).toFloat(), amber, Modifier.weight(1f))
        ZonePart(uiString(R.string.tuup_tr_intense), listOf(4 to Palette.zone4, 5 to Palette.zone5), vigorous, "\u00d72 = ${vigorous * 2}", vigorous * 2 / points.coerceAtLeast(1).toFloat(), orange, Modifier.weight(1f))
    }
    NoopCard {
        Column {
            CardHead(uiString(R.string.tuup_tr_per_day)) {
                Dotted(amber, uiString(R.string.tuup_tr_moderate)); Spacer(Modifier.width(10.dp)); Dotted(orange, uiString(R.string.tuup_tr_intense) + " \u00d72")
            }
            Spacer(Modifier.height(12.dp))
            val top = known.maxOf { it.points }.coerceAtLeast(30)
            val t = rememberReveal(800)
            Row {
                days.forEach { (d, s) ->
                    val now = d == days.last().first
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Caption(s?.points?.toString() ?: "\u2013", color = if (now) Palette.textPrimary else Palette.textSecondary, bold = true)
                        Spacer(Modifier.height(7.dp))
                        Column(Modifier.height(88.dp), verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.Bottom)) {
                            val a = 84.dp * ((s?.vigorous ?: 0) * 2f / top) * t
                            val b = 84.dp * ((s?.moderate ?: 0).toFloat() / top) * t
                            if ((s?.points ?: 0) == 0) Box(Modifier.width(26.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Palette.surfaceInset))
                            else {
                                if (s!!.vigorous > 0) Box(Modifier.width(26.dp).height(a.coerceAtLeast(3.dp)).clip(RoundedCornerShape(5.dp)).background(orange))
                                if (s.moderate > 0) Box(Modifier.width(26.dp).height(b.coerceAtLeast(3.dp)).clip(RoundedCornerShape(5.dp)).background(amber))
                            }
                        }
                        Spacer(Modifier.height(7.dp))
                        Caption(dayLetter(d), color = if (now) Palette.textPrimary else Palette.textSecondary, bold = now)
                    }
                }
            }
        }
    }
    NoopCard {
        Column {
            CardHead(uiString(R.string.tuup_tr_last_weeks)) { Note(uiString(R.string.tuup_tr_goal, goal)) }
            Spacer(Modifier.height(6.dp))
            val weeks = (0..3).map { m!!.strongWeek(it).filterNotNull() }
            val top = maxOf(goal * 1.2f, weeks.maxOf { w -> w.sumOf { it.points } }.toFloat())
            weeks.forEachIndexed { i, w ->
                val sum = w.sumOf { it.points }
                Row(Modifier.fillMaxWidth().height(38.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (i == 0) uiString(R.string.tuup_tr_this_week) else if (i == 1) uiString(R.string.tuup_tr_last_week) else uiString(R.string.tuup_tr_weeks_ago, i), style = NoopType.subhead, color = if (i == 0) Palette.textPrimary else Palette.textSecondary, maxLines = 1, modifier = Modifier.width(104.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        FillBar(sum / top, if (i == 0) orange else orange.copy(alpha = 0.5f), height = 8.dp)
                        val mark = Palette.textPrimary
                        Canvas(Modifier.fillMaxWidth().height(16.dp)) { drawRoundRect(mark, Offset(size.width * goal / top - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height), CornerRadius(1.dp.toPx())) }
                    }
                    Text(if (w.isEmpty()) "\u2013" else "$sum", style = NoopType.bodyNumber, color = Palette.textPrimary, textAlign = TextAlign.End, modifier = Modifier.width(44.dp))
                    Box(Modifier.width(26.dp), contentAlignment = Alignment.CenterEnd) { if (sum >= goal) Icon(Icons.Outlined.Check, null, tint = Palette.chargeColor, modifier = Modifier.size(18.dp)) }
                }
            }
        }
    }
}

@Composable
private fun ZonePart(name: String, zones: List<Pair<Int, Color>>, minutes: Int, counts: String, share: Float, tint: Color, modifier: Modifier) {
    NoopCard(modifier) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, style = NoopType.subhead.copy(fontWeight = FontWeight.SemiBold), color = Palette.textPrimary, maxLines = 1, modifier = Modifier.weight(1f))
                zones.forEach { (n, c) ->
                    Spacer(Modifier.width(3.dp))
                    Box(Modifier.size(18.dp).clip(RoundedCornerShape(5.dp)).background(c), contentAlignment = Alignment.Center) { Text("$n", style = NoopType.captionNumber.copy(fontWeight = FontWeight.Bold), color = Color(0xFF0B0C0F)) }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                ValueUnit("$minutes", "min", 24f)
                Caption(counts, color = tint, bold = true)
            }
            FillBar(share, tint)
        }
    }
}

// MARK: - Time sitting still

@Composable
private fun StillPage(m: TrendsMinutes?, today: LocalDate, onBack: () -> Unit) = TrendsPage(uiString(R.string.tuup_tr_still_title), dayAndMonth(today), onBack) {
    val s = m?.still
    val amber = Palette.statusWarning
    val green = Palette.chargeColor
    val soft = green.copy(alpha = 0.45f)
    if (s == null) PageEmpty(TuupIcons.Seat, amber, m == null, uiString(R.string.tuup_tr_need_motion)) else {
        fun span(min: Int) = spanText(min.toDouble())
        NoopCard {
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                    Labelled(uiString(R.string.tuup_tr_still_today), span(s.still), size = 38f)
                    s.longest?.let { p -> Labelled(uiString(R.string.tuup_tr_longest), span(p.minutes), size = 22f, color = amber, end = true) { Caption("${clockOf(p.startSec)} \u2013 ${clockOf(p.endSec)}") } }
                }
                Spacer(Modifier.height(16.dp))
                val parts = listOf(Triple(R.string.tuup_tr_still, s.still, amber), Triple(R.string.tuup_tr_light, s.light, soft), Triple(R.string.tuup_tr_active, s.active, green))
                val t = rememberReveal(900)
                Row(Modifier.fillMaxWidth().height(14.dp).graphicsLayer { scaleX = t; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f) }, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    parts.filter { it.second > 0 }.forEach { (_, v, c) -> Box(Modifier.weight(v.toFloat()).fillMaxHeight().clip(RoundedCornerShape(5.dp)).background(c)) }
                }
                Spacer(Modifier.height(14.dp))
                Row { parts.forEach { (name, v, c) -> Column(Modifier.weight(1f)) { Dotted(c, uiString(name), square = true); ValueUnit(span(v), size = 17f) } } }
            }
        }
        NoopCard {
            Column {
                CardHead(uiString(R.string.tuup_tr_move_per_hour)) { Caption(uiString(R.string.tuup_tr_hours_of, s.movingHours, s.knownHours), color = green, bold = true) }
                Spacer(Modifier.height(14.dp))
                val hours = s.movingByHour
                SlimBars(hours.map { it?.div(60f) }, { if ((hours[it] ?: 0) >= DayMetrics.movingHourMinutes) green else amber }, 84.dp, gap = 5.dp, radius = 5.dp)
                Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    hours.indices.forEach { i -> Text(if (i % 3 == 0) "${s.firstHour + i}h" else "", style = NoopType.caption.copy(fontSize = NoopType.caption.fontSize * 0.92f), color = Palette.textSecondary, textAlign = TextAlign.Center, softWrap = false, maxLines = 1, overflow = TextOverflow.Visible, modifier = Modifier.weight(1f)) }
                }
            }
        }
        if (s.periods.isNotEmpty()) NoopCard {
            Column {
                CardHead(uiString(R.string.tuup_tr_longest_plural)) { Note(uiString(R.string.tuup_tr_n_today, s.periods.size)) }
                Spacer(Modifier.height(4.dp))
                val top = s.periods.sortedByDescending { it.minutes }.take(4)
                top.forEachIndexed { i, p ->
                    if (i > 0) RowLine()
                    Row(Modifier.fillMaxWidth().height(46.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${clockOf(p.startSec)} \u2013 ${clockOf(p.endSec)}", style = NoopType.subhead.copy(fontFeatureSettings = "tnum"), color = Palette.textPrimary, maxLines = 1, modifier = Modifier.width(112.dp))
                        FillBar(p.minutes / top.first().minutes.toFloat(), if (i == 0) amber else amber.copy(alpha = 0.55f), Modifier.weight(1f), height = 8.dp)
                        Text(span(p.minutes), style = NoopType.bodyNumber, color = Palette.textPrimary, textAlign = TextAlign.End, modifier = Modifier.width(60.dp))
                    }
                }
            }
        }
    }
    val week = m?.stillWeek.orEmpty()
    // Today is still running, so it would only pull the average down.
    val whole = week.filter { it.first != today }.mapNotNull { it.second }
    if (week.any { it.second != null }) NoopCard {
        Column {
            CardHead(uiString(R.string.tuup_week)) { if (whole.isNotEmpty()) Note(uiString(R.string.tuup_average_value, spanText(whole.average()))) }
            Spacer(Modifier.height(14.dp))
            WeekColumns(week.map { (d, v) -> WeekBar(dayLetter(d), v?.toDouble(), v?.let { spanText(it.toDouble()) }, amber, d == today) })
        }
    }
}

// MARK: - Energy

@Composable
private fun EnergyPage(m: TrendsMinutes?, today: LocalDate, onBack: () -> Unit) = TrendsPage(uiString(R.string.tuup_tr_energy_title), dayAndMonth(today), onBack) {
    val e = m?.energyToday
    if (e == null) {
        PageEmpty(TuupIcons.Battery, EnergyCyan, m == null, uiString(R.string.tuup_tr_need_night))
        return@TrendsPage
    }
    val now = e.now.roundToInt()
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        EnergyBattery(now)
        Spacer(Modifier.width(28.dp))
        Column(Modifier.weight(1f)) {
            CountUpText(e.now, { "${it.roundToInt()}" }, style = NoopType.number(56f), color = Palette.textPrimary)
            Text(uiString(R.string.tuup_tr_of_100_now), style = NoopType.subhead.copy(fontWeight = FontWeight.SemiBold), color = EnergyCyan)
            Spacer(Modifier.height(14.dp))
            Row {
                e.wake?.let { Box(Modifier.weight(1f)) { Labelled(uiString(R.string.tuup_tr_on_waking), "${it.roundToInt()}") } }
                e.late?.let { Box(Modifier.weight(1f)) { Labelled(uiString(R.string.tuup_tr_at_23), "\u2248${it.roundToInt()}") } }
            }
        }
    }
    val start = today.atStartOfDay(ZoneId.systemDefault()).toEpochSecond()
    NoopCard {
        Column {
            CardHead(uiString(R.string.tuup_tr_through_day)) { Note(clockOf(e.curve.last().first)) }
            Spacer(Modifier.height(14.dp))
            val t = rememberReveal(1300)
            val pulse = rememberPulse()
            val measurer = rememberTextMeasurer()
            val style = NoopType.captionNumber.copy(fontWeight = FontWeight.SemiBold)
            val ink = Palette.textPrimary
            val muted = Palette.textSecondary
            val grid = Palette.hairline
            Canvas(Modifier.fillMaxWidth().height(118.dp).clearAndSetSemantics {}) {
                val top = 20.dp.toPx()
                val bottom = size.height - 2.dp.toPx()
                fun x(s: Long) = size.width * ((s - start) / 86_400f).coerceIn(0f, 1f)
                fun y(v: Double) = bottom - (bottom - top) * (v / 100).toFloat()
                listOf(0.0, 50.0, 100.0).forEach { drawLine(grid, Offset(0f, y(it)), Offset(size.width, y(it)), 1.dp.toPx()) }
                val pts = e.curve.map { (s, v) -> Offset(x(s), y(v)) }
                val line = curve(pts)
                clipRect(right = size.width * t + 1f) {
                    drawPath(Path().apply { addPath(line); lineTo(pts.last().x, bottom); lineTo(pts.first().x, bottom); close() }, EnergyCyan.copy(alpha = 0.18f))
                    drawPath(line, EnergyCyan, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                if (t > 0.97f) {
                    val late = e.late
                    if (late != null) {
                        val end = Offset(x(start + 23 * 3_600L), y(late))
                        drawLine(EnergyCyan, pts.last(), end, 2.dp.toPx(), StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 5.dp.toPx())))
                        if (end.x - pts.last().x > 30.dp.toPx()) label(measurer, "${late.roundToInt()}", style, muted, end.x, end.y - 11.dp.toPx())
                    }
                    val peak = e.curve.maxBy { it.second }
                    label(measurer, "${e.high.roundToInt()}", style, ink, x(peak.first), y(peak.second) - 10.dp.toPx())
                    drawCircle(ink.copy(alpha = 0.35f * (1 - pulse)), 4.dp.toPx() * (1 + 1.4f * pulse), pts.last())
                    drawCircle(ink, 4.dp.toPx(), pts.last())
                }
            }
            DayHours(Modifier.padding(top = 8.dp))
        }
    }
    NoopCard {
        Column {
            CardHead(uiString(R.string.tuup_tr_in_out)) { Dotted(Palette.chargeColor, uiString(R.string.tuup_tr_filled)); Spacer(Modifier.width(10.dp)); Dotted(Palette.effortColor, uiString(R.string.tuup_tr_spent)) }
            Spacer(Modifier.height(10.dp))
            Waterfall(DayMetrics.Energy.whole(e.flow))
        }
    }
    NoopCard {
        Column {
            CardHead(uiString(R.string.tuup_week)) { Note(uiString(R.string.tuup_tr_high_low)) }
            Spacer(Modifier.height(12.dp))
            val t = rememberReveal(900)
            Row {
                m.energy.forEach { (d, day) ->
                    val on = d == today
                    val ink = if (on) Palette.textPrimary else Palette.textSecondary
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Caption(day?.high?.roundToInt()?.toString() ?: "\u2013", color = ink, bold = true)
                        Spacer(Modifier.height(4.dp))
                        Box(Modifier.width(14.dp).height(92.dp).clip(RoundedCornerShape(7.dp)).background(Palette.surfaceInset), contentAlignment = Alignment.BottomCenter) {
                            if (day != null) {
                                val h = 92.dp * ((day.high - day.low) / 100).toFloat()
                                Box(Modifier.offset(y = -(92.dp * (day.low / 100).toFloat())).width(14.dp).height((h * t).coerceAtLeast(6.dp)).clip(RoundedCornerShape(7.dp)).background(if (on) EnergyCyan else EnergyDeep))
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Caption(day?.low?.roundToInt()?.toString() ?: "\u2013", color = ink, bold = true)
                        Caption(dayLetter(d), color = ink, bold = on)
                    }
                }
            }
        }
    }
    Caption(uiString(R.string.tuup_tr_energy_note), Modifier.padding(horizontal = 4.dp))
}

/** A battery half full of moving water. */
@Composable
internal fun EnergyBattery(level: Int, height: Dp = 204.dp) {
    val still = rememberPoseStill()
    val t = rememberReveal(1500, 150)
    val phase = if (still) 0.2f else rememberInfiniteTransition(label = "sea").animateFloat(0f, 1f, infiniteRepeatable(tween(4_200, easing = LinearEasing), RepeatMode.Restart), label = "sea").value
    val shell = Palette.hairlineStrong
    Canvas(Modifier.size(width = height * 128 / 204, height = height).clearAndSetSemantics {}) {
        val k = size.height / 204
        val cap = 10 * k
        val gap = 3 * k
        drawRoundRect(shell, Offset(size.width / 3, 0f), Size(size.width / 3, cap), CornerRadius(4 * k))
        val pen = 4 * k
        val body = Size(size.width - pen, size.height - cap - gap - pen)
        val at = Offset(pen / 2, cap + gap + pen / 2)
        val r = 28 * k
        val inside = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(at.x + pen / 2, at.y + pen / 2, at.x + body.width - pen / 2, at.y + body.height - pen / 2, CornerRadius(r - pen / 2))) }
        val bottom = at.y + body.height
        val surface = bottom - body.height * (level / 100f) * t
        fun sea(shift: Float, dy: Float) = Path().apply {
            moveTo(0f, bottom)
            var x = 0f
            while (x <= size.width + 6f) {
                lineTo(x, surface + dy + sin((x / size.width * 1.3f + shift) * 2 * PI).toFloat() * 5 * k)
                x += 6f
            }
            lineTo(size.width, bottom); close()
        }
        clipPath(inside) {
            drawPath(sea(-phase, 0f), EnergyDeep)
            drawPath(sea(phase + 0.45f, 5 * k), EnergyCyan)
        }
        drawRoundRect(shell, at, body, CornerRadius(r), style = Stroke(pen))
    }
}

/** Where the energy came from and went, each step starting where the last one ended. */
@Composable
private fun Waterfall(whole: List<Int>) {
    val names = listOf(R.string.tuup_tr_night, R.string.nav_sleep, R.string.tuup_tr_routine, R.string.today_metric_effort, R.string.nav_stress, R.string.tuup_tr_pause, R.string.tuup_now)
    val measurer = rememberTextMeasurer()
    val style = NoopType.captionNumber.copy(fontWeight = FontWeight.SemiBold)
    val ink = Palette.textPrimary
    val gain = Palette.chargeColor
    val spend = Palette.effortColor
    val base = Palette.hairlineStrong
    val t = rememberReveal(1500, 200)
    Canvas(Modifier.fillMaxWidth().height(136.dp).clearAndSetSemantics {}) {
        val slot = size.width / 7
        val w = 28.dp.toPx()
        val top = 20.dp.toPx()
        fun y(v: Int) = size.height - (size.height - top) * v / 100f
        var level = whole.first()
        for (i in 0..6) {
            val shown = ((t * 7) - i).coerceIn(0f, 1f)
            val total = i == 0 || i == 6
            val from = if (total) 0 else level
            val to = if (total) whole[i] else level + whole[i]
            val hi = maxOf(from, to)
            val lo = minOf(from, to)
            val h = ((y(lo) - y(hi)) * shown).coerceAtLeast(2.dp.toPx())
            val color = if (i == 6) EnergyCyan else if (i == 0) base else if (whole[i] >= 0) gain else spend
            val yy = if (to >= from) y(lo) - h else y(hi)
            drawRoundRect(color, Offset(slot * i + (slot - w) / 2, yy), Size(w, h), CornerRadius(minOf(6.dp.toPx(), h / 2)))
            if (shown > 0.9f) label(measurer, if (total || whole[i] == 0) "${whole[i]}" else signed(whole[i].toDouble()), style, ink, slot * (i + 0.5f), y(hi) - 10.dp.toPx())
            if (!total) level = to
        }
    }
    Row(Modifier.padding(top = 6.dp)) {
        names.forEachIndexed { i, n ->
            Text(uiString(n), style = NoopType.caption.copy(fontSize = NoopType.caption.fontSize * 0.88f, fontWeight = if (i == 6) FontWeight.SemiBold else FontWeight.Normal), color = if (i == 6) Palette.textPrimary else Palette.textSecondary, textAlign = TextAlign.Center, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible, modifier = Modifier.weight(1f))
        }
    }
}

// MARK: - Body age

@Composable
private fun BodyAgePage(m: TrendsMinutes?, today: LocalDate, onBack: () -> Unit) = TrendsPage(uiString(R.string.tuup_tr_body_age), monthName(YearMonth.from(today)), onBack) {
    val b = m?.bodyAge
    val purple = Palette.sleepREM
    if (b == null) {
        PageEmpty(TuupIcons.Rings, purple, m == null, uiString(R.string.tuup_tr_need_nights))
        return@TrendsPage
    }
    val body = b.result.body.roundToInt()
    val real = b.result.real.roundToInt()
    val settling = b.settling
    Box(Modifier.fillMaxWidth().height(268.dp), contentAlignment = Alignment.Center) {
        if (settling != null) SettlingRing(settling, 200.dp) else TreeRings(body, real)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CountUpText((settling ?: body).toDouble(), { "${it.roundToInt()}" }, style = NoopType.number(44f), color = Palette.textPrimary)
            Text(if (settling != null) uiString(R.string.tuup_tr_of_nights, BODY_AGE_NIGHTS) else uiString(R.string.tuup_tr_years), style = NoopType.subhead.copy(fontWeight = FontWeight.SemiBold), color = purple)
        }
    }
    settling?.let { LearningCard(it, BODY_AGE_NIGHTS, uiString(R.string.tuup_cal_age)) }
    val before = b.history.getOrNull(b.history.size - 2)?.second
    val gap = body - real
    fun tint(v: Double): Color? = if (v < 0) Palette.chargeColor else if (v > 0) Palette.statusWarning else null
    val moved = before?.let { ((b.result.body - it) * 10).roundToInt() / 10.0 }
    if (settling == null) ThreeFacts(
        listOf(
            Triple(uiString(R.string.tuup_tr_real_age), "$real", ""),
            Triple(uiString(R.string.tuup_tr_difference), if (gap == 0) "0" else signed(gap.toDouble()), uiString(if (abs(gap) == 1) R.string.tuup_tr_year else R.string.tuup_tr_years)),
            Triple(uiString(R.string.tuup_tr_this_month), moved?.let { if (it == 0.0) "0" else signed(it, ::oneDecimal) } ?: "\u2013", ""),
        ),
        listOf(null, tint(gap.toDouble()), moved?.let { tint(it) }),
    )
    val profile = ProfileStore.from(LocalContext.current)
    if (profile.age == 30 && profile.weightKg == 75.0 && profile.heightCm == 178.0) NoopCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(Palette.statusWarning))
            Spacer(Modifier.width(9.dp))
            Text(uiString(R.string.tuup_tr_check_profile), style = NoopType.subhead, color = Palette.textPrimary)
        }
    }
    NoopCard {
        Column {
            CardHead(uiString(R.string.tuup_tr_what_changes)) { Dotted(Palette.chargeColor, uiString(R.string.tuup_tr_younger)); Spacer(Modifier.width(10.dp)); Dotted(Palette.statusWarning, uiString(R.string.tuup_tr_older)) }
            Spacer(Modifier.height(4.dp))
            val rows = b.result.factors.sortedBy { it.years }
            val top = rows.maxOf { abs(it.years) }.coerceAtLeast(0.5)
            rows.forEachIndexed { i, f ->
                if (i > 0) RowLine()
                FactorRow(f, factorValue(f.key, b), (f.years / top).toFloat())
            }
        }
    }
    if (settling == null && b.history.size >= 2) NoopCard {
        Column {
            CardHead(uiString(R.string.tuup_tr_n_months, b.history.size)) { Note(uiString(R.string.tuup_tr_age_note)) }
            Spacer(Modifier.height(14.dp))
            val measurer = rememberTextMeasurer()
            val style = NoopType.captionNumber
            val muted = Palette.textSecondary
            val ink = Palette.textPrimary
            val dash = Palette.textTertiary
            val t = rememberReveal(1300)
            val age = b.result.real
            val word = uiString(R.string.tuup_tr_real_age_n, real)
            Canvas(Modifier.fillMaxWidth().height(126.dp).clearAndSetSemantics {}) {
                val v = b.history.map { it.second }
                val lo = minOf(v.min(), age) - 0.4
                val hi = maxOf(v.max(), age) + 0.4
                val top = 26.dp.toPx()
                val bottom = size.height - 14.dp.toPx()
                fun y(q: Double) = top + (bottom - top) * ((hi - q) / (hi - lo)).toFloat()
                val slot = size.width / v.size
                val pts = v.mapIndexed { i, q -> Offset(slot * (i + 0.5f), y(q)) }
                val line = curve(pts)
                drawPath(Path().apply { addPath(line); lineTo(pts.last().x, y(age)); lineTo(pts.first().x, y(age)); close() }, purple.copy(alpha = 0.16f))
                drawLine(dash, Offset(0f, y(age)), Offset(size.width, y(age)), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 5.dp.toPx())))
                val above = v.average() <= age
                label(measurer, word, style, muted, size.width, y(age) + (if (above) -10 else 10).dp.toPx(), 1f)
                clipRect(right = size.width * t + 1f) { drawPath(line, purple, style = Stroke(2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)) }
                pts.forEachIndexed { i, p ->
                    val lastOne = i == pts.lastIndex
                    drawCircle(purple, (if (lastOne) 5 else 3.5f).toFloat().dp.toPx(), p)
                    label(measurer, oneDecimal(v[i]), style, if (lastOne) ink else muted, p.x, p.y + (if (above) 13 else -13).dp.toPx())
                }
            }
            Row { b.history.forEach { (mo, _) -> Text(monthName(mo, short = true), style = NoopType.caption, color = Palette.textSecondary, textAlign = TextAlign.Center, modifier = Modifier.weight(1f)) } }
        }
    }
}

private fun factorValue(key: String, b: BodyAgeRead): String = when (key) {
    "rhr" -> b.inputs.restingHR?.let { "${it.roundToInt()} bpm" }
    "vo2max" -> b.inputs.vo2max?.let { "${it.roundToInt()}" }
    "sleep" -> b.inputs.sleepHours?.let { spanText(it * 60) }
    "consistency" -> b.inputs.sleepConsistency?.let { "${(it * 100).roundToInt()}%" }
    "hrv" -> b.inputs.rmssd?.let { "${it.roundToInt()} ms" }
    "steps" -> b.inputs.steps?.let { grouped(it) }
    "zones" -> b.strong?.let { uiString(R.string.tuup_tr_min_week, it.roundToInt()) }
    "strength" -> b.strength?.let { uiString(R.string.tuup_tr_min_week, it.roundToInt()) }
    else -> null
} ?: ""

@Composable
private fun FactorRow(f: BodyAge.Factor, value: String, share: Float) {
    val name = when (f.key) {
        "rhr" -> R.string.tuup_resting
        "vo2max" -> R.string.tuup_tr_vo2
        "sleep" -> R.string.nav_sleep
        "consistency" -> R.string.tuup_tr_sleep_even
        "hrv" -> R.string.tuup_hrv
        "steps" -> R.string.tuup_steps
        "zones" -> R.string.tuup_tr_strong
        else -> R.string.tuup_tr_strength
    }
    val shown = (f.years * 10).roundToInt() / 10.0
    val color = if (shown < 0) Palette.chargeColor else if (shown > 0) Palette.statusWarning else Palette.textSecondary
    val axis = Palette.hairlineStrong
    val t = rememberReveal(900)
    Row(Modifier.fillMaxWidth().height(42.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(uiString(name), style = NoopType.subhead, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(108.dp))
        Caption(value, Modifier.width(82.dp))
        Canvas(Modifier.weight(1f).height(22.dp).clearAndSetSemantics {}) {
            val mid = size.width / 2
            drawRoundRect(axis, Offset(mid - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height), CornerRadius(1.dp.toPx()))
            val w = (mid - 4.dp.toPx()) * abs(share) * t
            if (shown != 0.0) drawRoundRect(color, Offset(if (share < 0) mid - 3.dp.toPx() - w else mid + 3.dp.toPx(), 7.dp.toPx()), Size(w, 8.dp.toPx()), CornerRadius(4.dp.toPx()))
        }
        Text(if (shown == 0.0) "0" else signed(shown, ::oneDecimal), style = NoopType.bodyNumber.copy(fontWeight = FontWeight.SemiBold), color = color, textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.width(44.dp))
    }
}

/** One ring a year, like a trunk; [every] draws fewer of them when it is small. Years the body has not "spent" (or has overspent) are dashed. */
@Composable
internal fun TreeRings(body: Int, real: Int, diameter: Dp = 264.dp, every: Int = 1) {
    val purple = Palette.sleepREM
    val grey = Palette.textTertiary
    val over = Palette.statusWarning
    val grow = rememberReveal(1600)
    val still = rememberPoseStill()
    val turn = if (still) 0f else rememberInfiniteTransition(label = "trunk").animateFloat(0f, 360f, infiniteRepeatable(tween(90_000, easing = LinearEasing)), label = "trunk").value
    Canvas(Modifier.size(diameter).clearAndSetSemantics {}) {
        val c = size.width / 2
        val total = maxOf(body, real)
        val inner = (if (every == 1) 46.dp else diameter * 0.08f).toPx()
        val step = (c - diameter.toPx() * 0.02f - inner) / total / 1.06f
        fun ring(k: Int) = Path().apply {
            val r = inner + step * k
            val n = 48
            for (i in 0..n) {
                val a = 2 * PI * i / n
                val q = r * (1 + 0.030 * sin(2 * a + 0.6) + 0.022 * sin(3 * a + 2) + 0.010 * sin(5 * a))
                val x = (c + q * cos(a)).toFloat()
                val y = (c + q * sin(a)).toFloat()
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
        rotate(turn) {
            for (k in 1..(total * grow).roundToInt()) {
                // Rings up to the smaller age are plain; between the two ages they show the difference.
                if (k % every != 0 && k != body && k != total) continue
                val beyond = k > minOf(body, real)
                val edge = k == body
                val color = if (edge) purple else if (!beyond) purple.copy(alpha = 0.28f + 0.5f * ((k * 7) % 5) / 5f) else if (body < real) grey else over.copy(alpha = 0.8f)
                drawPath(
                    ring(k), color,
                    style = Stroke((if (edge) 2.6f else 1.1f).dp.toPx(), join = StrokeJoin.Round, pathEffect = if (beyond && !edge) PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 4.dp.toPx())) else null),
                )
            }
        }
    }
}

// MARK: - The heart asleep

@Composable
private fun NightHeartPage(m: TrendsMinutes?, today: LocalDate, onBack: () -> Unit) = TrendsPage(uiString(R.string.tuup_tr_asleep), dayAndMonth(today), onBack) {
    val n = m?.night
    val rose = Palette.metricRose
    val green = Palette.chargeColor
    if (n == null) PageEmpty(Icons.Filled.Favorite, rose, m == null, uiString(R.string.tuup_tr_need_night_heart)) else {
        val awake = n.awakeBpm.roundToInt()
        val asleep = n.asleepBpm.roundToInt()
        val lowClock = clockOf(n.lowSec)
        val minute = n.lowSec.let { java.time.Instant.ofEpochSecond(it).atZone(ZoneId.systemDefault()).let { z -> z.hour * 60 + z.minute } }
        NoopCard {
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                    Labelled(uiString(R.string.tuup_tr_drop), "${n.dropPct.roundToInt()}%", size = 38f)
                    val (word, color) = lowWord(minute)
                    Labelled(uiString(R.string.tuup_tr_low_point), lowClock, size = 22f, end = true) { Caption(word, color = color, bold = true) }
                }
                Spacer(Modifier.height(16.dp))
                val t = rememberReveal(1500)
                val pulse = rememberPulse(1900)
                val measurer = rememberTextMeasurer()
                val style = NoopType.captionNumber
                val ink = Palette.textPrimary
                val muted = Palette.textSecondary
                val dash = Palette.textTertiary
                val word = uiString(R.string.tuup_tr_awake_n, awake)
                Canvas(Modifier.fillMaxWidth().height(158.dp).clearAndSetSemantics {}) {
                    val lo = n.lowBpm - 6
                    val hi = maxOf(n.curve.maxOf { it.second }, n.awakeBpm) + 1
                    val top = 18.dp.toPx()
                    fun x(s: Long) = size.width * ((s - n.startSec).toFloat() / (n.endSec - n.startSec))
                    fun y(v: Double) = top + (size.height - top) * ((hi - v) / (hi - lo)).toFloat()
                    drawLine(dash, Offset(0f, y(n.awakeBpm)), Offset(size.width, y(n.awakeBpm)), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 5.dp.toPx())))
                    label(measurer, word, style, muted, size.width, y(n.awakeBpm) - 10.dp.toPx(), 1f)
                    val pts = n.curve.map { (s, v) -> Offset(x(s), y(v)) }
                    val line = curve(pts)
                    clipRect(right = size.width * t + 1f) {
                        drawPath(Path().apply { addPath(line); lineTo(pts.last().x, size.height); lineTo(pts.first().x, size.height); close() }, rose.copy(alpha = 0.18f))
                        drawPath(line, rose, style = Stroke(HeartStroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                    if (t > 0.97f) {
                        val p = Offset(x(n.lowSec), y(n.lowBpm))
                        drawLine(green, p, Offset(p.x, size.height), 1.5.dp.toPx())
                        drawCircle(green.copy(alpha = 0.7f * (1 - pulse)), 5.dp.toPx() * (1 + 1.6f * pulse), p, style = Stroke(1.5.dp.toPx()))
                        drawCircle(green, 5.dp.toPx(), p)
                        label(measurer, "${n.lowBpm.roundToInt()}", style.copy(fontWeight = FontWeight.SemiBold), ink, p.x, p.y - 16.dp.toPx())
                    }
                }
                AxisLabels((0..4).map { clockOf(n.startSec + (n.endSec - n.startSec) * it / 4) }, Modifier.padding(top = 8.dp))
            }
        }
        NoopCard {
            Column {
                val top = maxOf(awake, asleep) * 1.1f
                HeartRow(Icons.Outlined.LightMode, uiString(R.string.tuup_tr_awake), awake, awake / top, Palette.statusWarning)
                HeartRow(Icons.Outlined.Bedtime, uiString(R.string.tuup_tr_asleep_word), asleep, asleep / top, Palette.restColor)
            }
        }
    }
    val nights = m?.nights.orEmpty()
    val known = nights.mapNotNull { it.second }
    if (known.isNotEmpty()) {
        NoopCard {
            Column {
                CardHead(uiString(R.string.tuup_tr_low_point)) { Dotted(green, uiString(R.string.tuup_tr_mid_night)); Spacer(Modifier.width(10.dp)); Dotted(Palette.statusWarning, uiString(R.string.tuup_tr_late)) }
                Spacer(Modifier.height(14.dp))
                val t = rememberReveal(900)
                val measurer = rememberTextMeasurer()
                val style = NoopType.captionNumber
                val muted = Palette.textSecondary
                val amber = Palette.statusWarning
                val side = 34.dp
                Canvas(Modifier.fillMaxWidth().height(104.dp).clearAndSetSemantics {}) {
                    val w = size.width - side.toPx()
                    // 22h to 9h on one line: hours before midnight are negative.
                    fun at(min: Int) = if (min > 720) min - 1_440 else min
                    val lo = minOf(60, known.minOf { at(it.lowMinute) })
                    val hi = maxOf(360, known.maxOf { at(it.lowMinute) })
                    val pad = 9.dp.toPx()
                    fun y(min: Int) = pad + (size.height - pad * 2) * (min - lo) / (hi - lo)
                    val a = y(DayMetrics.middleOfNight.first)
                    val b = y(DayMetrics.middleOfNight.last)
                    drawRoundRect(green.copy(alpha = 0.18f), Offset(0f, a), Size(w, b - a), CornerRadius(8.dp.toPx()))
                    label(measurer, "2h", style, muted, size.width, a, 1f)
                    label(measurer, "5h", style, muted, size.width, b, 1f)
                    nights.forEachIndexed { i, (d, p) ->
                        if (p != null) drawCircle(if (at(p.lowMinute) > DayMetrics.middleOfNight.last) amber else green, (if (d == today) 7 else 5.5f).toFloat().dp.toPx() * t, Offset(w * (i + 0.5f) / 7, y(at(p.lowMinute))))
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp, end = side)) { nights.forEach { (d, _) -> Text(dayLetter(d), style = NoopType.caption.copy(fontWeight = if (d == today) FontWeight.Bold else FontWeight.Normal), color = if (d == today) Palette.textPrimary else Palette.textSecondary, textAlign = TextAlign.Center, modifier = Modifier.weight(1f)) } }
            }
        }
        NoopCard {
            Column {
                CardHead(uiString(R.string.tuup_tr_drop_per_night)) { Note(uiString(R.string.tuup_average_value, "${known.map { it.dropPct }.average().roundToInt()}%")) }
                Spacer(Modifier.height(14.dp))
                WeekColumns(nights.map { (d, p) -> WeekBar(dayLetter(d), p?.dropPct?.coerceAtLeast(0.0), p?.let { "${it.dropPct.roundToInt()}" }, rose, d == today) })
            }
        }
    }
}

@Composable
private fun lowWord(minute: Int): Pair<String, Color> = when {
    minute in DayMetrics.middleOfNight -> uiString(R.string.tuup_tr_mid_night).lowercase() to Palette.chargeColor
    minute > DayMetrics.middleOfNight.last && minute < 720 -> uiString(R.string.tuup_tr_late).lowercase() to Palette.statusWarning
    else -> uiString(R.string.tuup_tr_early) to Palette.chargeColor
}

@Composable
private fun HeartRow(icon: ImageVector, name: String, bpm: Int, share: Float, tint: Color) {
    Row(Modifier.fillMaxWidth().height(38.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(name, style = NoopType.subhead, color = Palette.textPrimary, maxLines = 1, modifier = Modifier.width(78.dp))
        FillBar(share, tint, Modifier.weight(1f), height = 8.dp)
        Box(Modifier.width(70.dp), contentAlignment = Alignment.CenterEnd) { ValueUnit("$bpm", "bpm", 16f) }
    }
}

// MARK: - What helps

/** The effect of each habit on Recovery, and how far the others are from having one. */
@Composable
private fun HelpsPage(data: TrendsData?, onBack: () -> Unit) = TrendsPage(uiString(R.string.tuup_tr_helps), "", onBack) {
    if (data == null) {
        PageEmpty(TuupIcons.Rise, Palette.chargeColor, true, "")
        return@TrendsPage
    }
    val auto = data.helpers.filter { it.auto != null }.map { it to null }
    val asked = data.habits.filter { it.delta != null }.map { Helper(null, it.question, it.delta!!) to it }
    val effects = (auto + asked).sortedByDescending { abs(it.first.delta) }
    val most = effects.maxOfOrNull { abs(it.first.delta) }?.coerceAtLeast(10.0) ?: 10.0
    if (effects.isNotEmpty()) NoopCard {
        Column(Modifier.fillMaxWidth()) {
            CardHead(uiString(R.string.tuup_he_effect)) { Note(uiString(R.string.tuup_he_points)) }
            effects.forEachIndexed { i, (h, days) ->
                if (i > 0) RowLine()
                val points = h.delta.roundToInt()
                val tint = if (points > 0) Palette.chargeColor else if (points < 0) Palette.statusCritical else Palette.textSecondary
                Column(Modifier.padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HabitRow(habitLook(h.name).second.takeIf { h.auto == null } ?: TuupIcons.Strap, helperName(h), if (days == null) uiString(R.string.tuup_he_auto) else uiString(R.string.tuup_he_yes_no, days.yes, days.no)) {
                        Text(if (points == 0) "0" else signed(h.delta), style = NoopType.number(26f), color = tint, maxLines = 1)
                    }
                    FillBar((abs(h.delta) / most).toFloat(), tint)
                }
            }
        }
    }
    val counting = data.habits.filter { it.delta == null }
    if (counting.isNotEmpty()) {
        NoopCard {
            Column(Modifier.fillMaxWidth()) {
                CardHead(uiString(R.string.tuup_he_counting))
                counting.forEachIndexed { i, h ->
                    if (i > 0) RowLine()
                    val yes = h.missingYes > 0
                    val missing = if (yes) h.missingYes else h.missingNo
                    val text = when {
                        yes && missing == 1 -> uiString(R.string.tuup_he_yes_one)
                        yes -> uiString(R.string.tuup_he_yes_many, missing)
                        missing == 1 -> uiString(R.string.tuup_he_no_one)
                        else -> uiString(R.string.tuup_he_no_many, missing)
                    }
                    val (name, icon) = habitLook(h.question)
                    HabitRow(icon, name?.let { uiString(it) } ?: localLiteral(h.question), text, Modifier.heightIn(min = 68.dp)) {
                        Row(Modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            repeat(MorningCheck.DAYS_EACH_SIDE) { d ->
                                Box(Modifier.size(14.dp, 6.dp).clip(CircleShape).background(if (d < MorningCheck.DAYS_EACH_SIDE - missing) Palette.chargeColor else Palette.surfaceInset))
                            }
                        }
                    }
                }
            }
        }
        Text(uiString(R.string.tuup_he_rule), style = NoopType.subhead, color = Palette.textSecondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun HabitRow(icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, note: String, modifier: Modifier = Modifier, trailing: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Icon(icon, null, tint = Palette.textSecondary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(name, style = NoopType.body.copy(fontWeight = FontWeight.Medium), color = Palette.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Note(note)
        }
        trailing()
    }
}

// MARK: - Records

@Composable
private fun RecordsPage(data: TrendsData?, today: LocalDate, onBack: () -> Unit) = TrendsPage(uiString(R.string.tuup_tr_records), monthName(YearMonth.from(today)), onBack) {
    val records = data?.records.orEmpty()
    if (records.isEmpty()) {
        PageEmpty(TuupIcons.Trophy, MedalGold, data == null, uiString(R.string.tuup_tr_need_days))
        return@TrendsPage
    }
    val fresh = records.count { it.thisMonth }
    Box(Modifier.fillMaxWidth().height(136.dp).clip(CardShape(Metrics.cardRadius)).background(MedalGold)) {
        TrophyPicture(Modifier.matchParentSize())
        Column(Modifier.padding(start = Metrics.cardPadding).align(Alignment.CenterStart)) {
            CountUpText(fresh.toDouble(), { "${it.roundToInt()}" }, style = NoopType.number(58f), color = Color(0xFF2A1A00))
            Text(uiString(if (fresh == 1) R.string.tuup_tr_record_month else R.string.tuup_tr_records_month), style = NoopType.subhead.copy(fontWeight = FontWeight.SemiBold), color = Color(0xFF4A2E00))
        }
    }
    val scale = UnitPrefs.effortScale(LocalContext.current)
    records.chunked(3).forEachIndexed { r, row ->
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(Metrics.gap)) {
            row.forEachIndexed { i, rec -> Medal(rec, scale, r * 3 + i, Modifier.weight(1f).fillMaxHeight()) }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    val month = YearMonth.from(today)
    val last = month.minusMonths(1)
    fun mean(all: Map<String, Double>, m: YearMonth, skipToday: Boolean) =
        all.filterKeys { it.startsWith(m.toString()) && !(skipToday && it == today.toString()) }.values.takeIf { it.size >= TrendCompare.minPerSide }?.average()
    class Line(val name: Int, val tint: Color, val now: Double, val before: Double, val text: (Double) -> String, val higher: Boolean?, val same: Double)
    val lines = listOfNotNull(
        *listOf(Figure.RECOVERY, Figure.SLEEP).map { it to null }.toTypedArray(), null to "effort",
        *listOf(Figure.RESTING, Figure.HRV, Figure.STEPS).map { it to null }.toTypedArray(),
    ).mapNotNull { (f, _) ->
        val all = if (f == null) data!!.effort else data!!.figures[f].orEmpty()
        val skip = f == null || f == Figure.STEPS
        val a = mean(all, month, skip) ?: return@mapNotNull null
        val b = mean(all, last, skip) ?: return@mapNotNull null
        if (f == null) Line(R.string.today_metric_effort, Palette.effortColor, UnitFormatter.effortValue(a, scale), UnitFormatter.effortValue(b, scale), { if (scale == EffortScale.WHOOP) oneDecimal(it) else "${it.roundToInt()}" }, null, if (scale == EffortScale.WHOOP) 0.4 else 2.0)
        else Line(look(f).name, if (f == Figure.STEPS) EnergyCyan else look(f).tint, a, b, { figureText(f, it) }, f.rule.higherIsBetter, f.rule.same)
    }
    if (lines.isNotEmpty()) NoopCard {
        Column {
            CardHead(uiString(R.string.tuup_tr_month_vs, monthName(month).capital(), monthName(last))) { Dotted(Palette.textPrimary, monthName(month, short = true)); Spacer(Modifier.width(10.dp)); Dotted(Palette.textTertiary, monthName(last, short = true)) }
            lines.forEach { l ->
                val top = maxOf(l.now, l.before) * 1.15
                Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(uiString(l.name), style = NoopType.subhead, color = Palette.textPrimary, maxLines = 1, modifier = Modifier.width(98.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        FillBar((l.now / top).toFloat(), l.tint, height = 8.dp)
                        FillBar((l.before / top).toFloat(), Palette.textTertiary, height = 8.dp)
                    }
                    Column(Modifier.width(58.dp), horizontalAlignment = Alignment.End) { Caption(l.text(l.now), color = Palette.textPrimary, bold = true); Caption(l.text(l.before)) }
                    val same = l.text(l.now) == l.text(l.before)
                    // More effort is neither good nor bad by itself.
                    val color = if (l.higher == null || abs(l.now - l.before) < l.same) Palette.textSecondary else if ((l.now > l.before) == l.higher) Palette.chargeColor else Palette.statusWarning
                    // The gap between the two printed figures, so the row adds up on screen.
                    val whole = if (l.name == R.string.today_metric_effort && scale == EffortScale.WHOOP) ((l.now * 10).roundToInt() - (l.before * 10).roundToInt()) / 10.0 else (l.now.roundToInt() - l.before.roundToInt()).toDouble()
                    Text(if (same) "=" else if (l.name == R.string.nav_sleep && abs(whole) < 60) signed(whole) + " min" else signed(whole, l.text), style = NoopType.captionNumber.copy(fontWeight = FontWeight.SemiBold), color = color, textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.width(54.dp))
                }
            }
        }
    }
}

@Composable
private fun Medal(r: PersonalRecord, scale: EffortScale, index: Int, modifier: Modifier) {
    val v = r.best.value
    val (icon, name, value) = when (r.kind) {
        RecordKind.SLEEP -> Triple(Icons.Outlined.Bedtime, R.string.tuup_tr_best_sleep, spanText(v) to "")
        RecordKind.RECOVERY -> Triple(TuupIcons.Shield, R.string.today_metric_charge, "${v.roundToInt()}" to "")
        RecordKind.RESTING -> Triple(Icons.Filled.Favorite, R.string.tuup_resting, "${v.roundToInt()}" to "bpm")
        RecordKind.HRV -> Triple(Icons.Outlined.MonitorHeart, R.string.tuup_hrv, "${v.roundToInt()}" to "ms")
        RecordKind.STEPS -> Triple(TuupIcons.Steps, R.string.tuup_steps, grouped(v) to "")
        RecordKind.EFFORT -> Triple(TuupIcons.Flame, R.string.today_metric_effort, UnitFormatter.effortDisplay(v, scale) to "")
    }
    val tint = if (r.thisMonth) MedalGold else Palette.textSecondary
    val fill = if (r.thisMonth) MedalGold.copy(alpha = 0.18f) else Palette.surfaceInset
    val t = rememberReveal(600, 200 + index * 90)
    NoopCard(modifier, padding = 10.dp) {
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(64.dp).graphicsLayer { scaleX = t; scaleY = t }, contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val h = hexagon(size.width / 2, size.height / 2, size.height / 2 - 2.dp.toPx())
                    drawPath(h, fill)
                    drawPath(h, tint, style = Stroke(3.dp.toPx(), join = StrokeJoin.Round))
                }
                Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.height(6.dp))
            ValueUnit(value.first, value.second, 18f)
            Caption(uiString(name), color = Palette.textPrimary)
            Caption(dayAndMonth(LocalDate.parse(r.best.day)), color = tint, bold = r.thisMonth)
        }
    }
}

/** A trophy that floats a little, with bits of paper around it. */
@Composable
private fun TrophyPicture(modifier: Modifier) {
    val still = rememberPoseStill()
    val phase = if (still) 0f else rememberInfiniteTransition(label = "cup").animateFloat(0f, 1f, infiniteRepeatable(tween(5_000, easing = LinearEasing)), label = "cup").value
    val cream = Color(0xFFFFF3D1)
    val brown = Color(0xFF7A4A00)
    Canvas(modifier.clearAndSetSemantics {}) {
        val k = size.height / 136f
        val left = size.width - 138 * k
        fun paper(x: Float, y: Float, turn: Float, c: Color, delay: Float) {
            val at = Offset(left + x * k, y * k)
            rotate(turn, at) { drawRoundRect(c.copy(alpha = 0.55f + 0.45f * abs(sin((phase * 2 + delay) * PI).toFloat())), at, Size(9 * k, 5 * k), CornerRadius(1.5f * k)) }
        }
        paper(-34f, 22f, 20f, Color.White, 0f); paper(-10f, 92f, -30f, Color(0xFFFF5D6C), .4f); paper(112f, 26f, 40f, Color(0xFF4A63F0), .8f)
        paper(118f, 104f, -15f, Color.White, .2f); paper(-48f, 70f, 60f, Color(0xFF4A63F0), 1.1f); paper(-18f, 52f, 10f, brown, .6f)
        val dy = 14 * k + sin(phase * 2 * PI).toFloat() * 3 * k
        fun p(x: Float, y: Float) = Offset(left + x * k, dy + y * k)
        fun shape(build: Path.() -> Unit) = Path().apply(build)
        fun Path.m(x: Float, y: Float) = p(x, y).let { moveTo(it.x, it.y) }
        fun Path.l(x: Float, y: Float) = p(x, y).let { lineTo(it.x, it.y) }
        fun Path.c(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float) = cubicTo(p(a, b).x, p(a, b).y, p(c, d).x, p(c, d).y, p(e, f).x, p(e, f).y)
        drawPath(shape { m(34f, 22f); l(18f, 22f); c(18f, 42f, 24f, 54f, 38f, 56f); m(86f, 22f); l(102f, 22f); c(102f, 42f, 96f, 54f, 82f, 56f) }, brown, style = Stroke(7 * k, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(shape { m(32f, 12f); l(88f, 12f); l(88f, 38f); c(88f, 58f, 76f, 70f, 60f, 70f); c(44f, 70f, 32f, 58f, 32f, 38f); close() }, cream)
        drawPath(shape { m(42f, 20f); l(42f, 38f); c(42f, 48f, 46f, 55f, 51f, 59f) }, Color(0xFFFFC24B), style = Stroke(5 * k, cap = StrokeCap.Round))
        drawRect(brown, p(54f, 68f), Size(12 * k, 14 * k))
        drawRoundRect(cream, p(35f, 82f), Size(50 * k, 14 * k), CornerRadius(5 * k))
    }
}
