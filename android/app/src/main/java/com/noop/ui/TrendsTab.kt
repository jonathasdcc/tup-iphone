package com.noop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.R
import com.noop.analytics.DayMetrics
import com.noop.analytics.TrendCompare
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.roundToInt

/** The pages a tap in Trends can open; [route] is what follows "trends/". */
internal enum class TrendsRoute(val route: String) {
    STRONG("strong"), STILL("still"), ENERGY("energy"), BODY_AGE("age"), NIGHT_HEART("night"), RECORDS("records"), HELPS("helps")
}

internal fun chartRoute(f: Figure) = "chart-${f.name.lowercase()}"

/** Loads (or refreshes) what Trends shows, again whenever the strap brings something new. */
@Composable
internal fun rememberTrends(vm: AppViewModel): TrendsData? {
    val days by vm.recentDays.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle()
    LaunchedEffect(days, live.lastSyncAt) { TrendsStore.refresh(vm) }
    val data by TrendsStore.state.collectAsStateWithLifecycle()
    return data
}

/**
 * Trends: how each day of the last months went, is this week or month better than the last one, what changed,
 * what is usual, and the six longer metrics.
 */
@Composable
fun TrendsScreen(vm: AppViewModel, onOpen: (String) -> Unit = {}, onOpenDay: (LocalDate) -> Unit = {}, onOpenSettings: (() -> Unit)? = null) {
    val data = rememberTrends(vm)
    var period by rememberSaveable { mutableStateOf(TrendsPeriod.WEEK) }
    val today = data?.today ?: logicalDayNow()
    ScreenScaffold(
        title = uiString(R.string.nav_trends),
        leading = onOpenSettings?.let { open -> { AvatarButton(open) } },
        trailing = { Note(dayAndMonth(today)) },
    ) {
        if (data != null && !data.isEmpty) {
            val recovery = data.figures.getValue(Figure.RECOVERY)
            RecoveryMapCard(recovery, data.today) { MonthDays(recovery, data.today, onOpenDay) }
        }
        SegmentedPillControl(
            items = TrendsPeriod.entries, selection = period, adaptsToAvailableWidth = true,
            label = { uiString(if (it == TrendsPeriod.WEEK) R.string.tuup_week else R.string.tuup_tr_month) }, onSelect = { period = it },
        )
        if (data == null || data.isEmpty) {
            PageEmpty(TuupIcons.Rise, Palette.chargeColor, data == null, uiString(R.string.tuup_tr_empty))
            return@ScreenScaffold
        }
        val read = remember(data.figures, period) { trendsRead(data.figures, data.today, period) }
        Verdict(read, period, data.today)
        Movers(read, onOpen)
        SectionTitle(uiString(R.string.tuup_tr_usual), uiString(R.string.tuup_tr_usual_note))
        UsualCard(read, onOpen)
        SectionTitle(uiString(R.string.tuup_tr_metrics))
        SixTiles(data, onOpen)
        HelpCard(data) { onOpen(TrendsRoute.HELPS.route) }
    }
}

@Composable
private fun SectionTitle(title: String, note: String = "") {
    Row(Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = NoopType.title2, color = Palette.textPrimary, maxLines = 1, modifier = Modifier.weight(1f))
        Caption(note)
    }
}

// MARK: - Better or worse

private val HeroGreen = Color(0xFF006B2B)
private val HeroAmber = Color(0xFF6B4A12)
private val HeroPlain = Color(0xFF2B3140)
private val HeroSame = Color(0xFF9DB8AE)
private val HeroWorse = Color(0xFFFFC24B)

@Composable
private fun Verdict(read: TrendsRead, period: TrendsPeriod, today: LocalDate) {
    val better = read.better.size
    val worse = read.worse.size
    val known = read.compared >= 3
    val up = known && better > worse
    val down = known && worse > better
    val word = uiString(
        when {
            !known -> R.string.tuup_tr_gathering
            up -> R.string.tuup_tr_improving
            down -> R.string.tuup_tr_falling
            else -> R.string.tuup_tr_steady
        },
    )
    val against = if (period == TrendsPeriod.WEEK) uiString(R.string.tuup_tr_vs_last_week)
    else uiString(R.string.tuup_tr_vs_month, monthName(YearMonth.from(today).minusMonths(1)))
    // On black the card stays black and the word carries the colour.
    val black = Palette.isBlack
    val fill = if (black) Palette.surfaceRaised else if (up) HeroGreen else if (down) HeroAmber else HeroPlain
    val wordInk = if (!black) Color.White else if (up) Palette.statusPositive else if (down) Palette.statusWarning else Palette.textPrimary
    val noteInk = if (black) Palette.textSecondary else Color(0xFFDDEBE5)
    val arrowInk = if (black) wordInk else Color.White
    val t = rememberReveal(1300, 150)
    Box(Modifier.fillMaxWidth().clip(CardShape(Metrics.cardRadius)).background(fill)) {
        if (known) Canvas(Modifier.matchParentSize().clearAndSetSemantics {}) {
            // The arrow lives in the free top right corner, above the bar.
            val w = 98.dp.toPx()
            val h = 46.dp.toPx()
            val x0 = size.width - w - 18.dp.toPx()
            val y0 = 14.dp.toPx()
            fun p(x: Float, y: Float) = Offset(x0 + w * x, y0 + h * (if (down) 1 - y else y))
            val line = Path().apply {
                if (!up && !down) { moveTo(p(0f, 0.9f).x, p(0f, 0.9f).y); lineTo(p(0.97f, 0.9f).x, p(0.97f, 0.9f).y) }
                else listOf(p(0f, 1f), p(0.26f, 0.72f), p(0.46f, 0.86f), p(0.74f, 0.3f), p(1f, 0.02f)).forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) }
            }
            val m = PathMeasure().apply { setPath(line, false) }
            val part = Path().also { m.getSegment(0f, m.length * t, it, true) }
            val ink = arrowInk.copy(alpha = 0.22f)
            val pen = Stroke(7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            drawPath(part, ink, style = pen)
            if (t > 0.9f && (up || down)) drawPath(Path().apply {
                val a = p(0.80f, 0f); val b = p(1f, 0.02f); val c = p(0.97f, 0.5f)
                moveTo(a.x, a.y); lineTo(b.x, b.y); lineTo(c.x, c.y)
            }, ink, style = pen)
        }
        Column(Modifier.fillMaxWidth().padding(Metrics.cardPadding)) {
            Text(against, style = NoopType.subhead, color = noteInk, maxLines = 1)
            Text(word, style = NoopType.number(31f), color = wordInk, maxLines = 1)
            if (known) {
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val colors = read.better.map { Color.White } + read.same.map { HeroSame } + read.worse.map { HeroWorse }
                    colors.forEachIndexed { i, c ->
                        val g = rememberReveal(350, 300 + i * 110)
                        Box(Modifier.weight(1f).height(8.dp).graphicsLayer { scaleX = g; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f) }.clip(RoundedCornerShape(4.dp)).background(c))
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    listOf(
                        Triple(better, R.string.tuup_tr_one_better, R.string.tuup_tr_n_better),
                        Triple(read.same.size, R.string.tuup_tr_one_same, R.string.tuup_tr_n_same),
                        Triple(worse, R.string.tuup_tr_one_worse, R.string.tuup_tr_n_worse),
                    ).filter { it.first > 0 }.forEach { (n, one, many) -> Caption(if (n == 1) uiString(one) else uiString(many, n), color = Color.White, bold = true) }
                }
            } else {
                Spacer(Modifier.height(6.dp))
                Text(uiString(R.string.tuup_tr_gathering_note), style = NoopType.subhead, color = noteInk)
            }
        }
    }
}

@Composable
private fun Movers(read: TrendsRead, onOpen: (String) -> Unit) {
    val up = read.better.take(3)
    if (up.isNotEmpty()) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(Metrics.gap)) {
        up.forEach { r ->
            val c = r.change!!
            val l = look(r.figure)
            val (delta, unit) = figureDelta(r.figure, c)
            TapCardTight({ onOpen(chartRoute(r.figure)) }, Modifier.weight(1f).fillMaxHeight()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Icon(l.icon, null, tint = l.tint, modifier = Modifier.size(18.dp))
                    TrendGlyph(if (c.delta > 0) Trend.UP else Trend.DOWN, Palette.chargeColor)
                }
                Spacer(Modifier.height(8.dp))
                ValueUnit(delta, unit, 19f, Palette.chargeColor)
                Text(uiString(l.name), style = NoopType.caption, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(beforeNow(r.figure, c), style = NoopType.caption.copy(fontSize = NoopType.caption.fontSize * 0.92f), color = Palette.textSecondary, maxLines = 1)
            }
        }
    }
    read.worse.take(2).forEach { r ->
        val c = r.change!!
        val (delta, unit) = figureDelta(r.figure, c)
        TapCard({ onOpen(chartRoute(r.figure)) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TileIcon(look(r.figure).icon, Palette.statusWarning, size = 40.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(uiString(if (r.figure == Figure.STEPS) R.string.tuup_tr_steps_a_day else look(r.figure).name), style = NoopType.body.copy(fontWeight = FontWeight.SemiBold), color = Palette.textPrimary, maxLines = 1)
                    Caption(beforeNow(r.figure, c))
                }
                ValueUnit(delta, unit, 19f, Palette.statusWarning)
                Spacer(Modifier.width(8.dp))
                TrendGlyph(if (c.delta > 0) Trend.UP else Trend.DOWN, Palette.statusWarning)
            }
        }
    }
}

private fun beforeNow(f: Figure, c: TrendCompare.Change) = "${figureText(f, c.before)} \u2192 ${figureText(f, c.now)}"

@Composable
private fun TapCardTight(onClick: () -> Unit, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    NoopCard(modifier.liquidPress(press).clickable(press, null, role = Role.Button, onClick = onClick), padding = 12.dp) { Column(Modifier.fillMaxWidth(), content = content) }
}

// MARK: - Your usual

@Composable
internal fun standingWord(s: TrendCompare.Standing): Pair<String, Color> = when (s) {
    TrendCompare.Standing.NORMAL -> uiString(R.string.tuup_normal) to Palette.textSecondary
    TrendCompare.Standing.GREAT -> uiString(R.string.tuup_tr_great) to Palette.chargeColor
    TrendCompare.Standing.LOW -> uiString(R.string.tuup_low) to Palette.statusWarning
    TrendCompare.Standing.HIGH -> uiString(R.string.tuup_high) to Palette.statusWarning
}

@Composable
private fun UsualCard(read: TrendsRead, onOpen: (String) -> Unit) {
    NoopCard {
        Column {
            read.figures.forEachIndexed { i, r ->
                if (i > 0) RowLine()
                val l = look(r.figure)
                val word = if (r.now != null && r.usual != null) standingWord(TrendCompare.standing(r.now, r.usual, r.figure.rule.higherIsBetter)) else null
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpen(chartRoute(r.figure)) }.height(50.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(l.icon, null, tint = Palette.textSecondary, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(9.dp))
                    Text(uiString(l.name), style = NoopType.subhead, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(94.dp))
                    Box(Modifier.weight(1f)) {
                        if (r.now != null && r.usual != null) RangeBar(
                            r.usual.position(r.now), 0.333f..0.667f, word!!.second.let { if (it == Palette.textSecondary) Palette.textPrimary else it }, Modifier.fillMaxWidth(),
                        )
                    }
                    Box(Modifier.width(76.dp), contentAlignment = Alignment.CenterEnd) { ValueUnit(r.now?.let { figureText(r.figure, it) } ?: uiString(if (r.figure == Figure.RECOVERY) R.string.tuup_cal_title else R.string.tuup_waiting), if (r.now == null) "" else figureUnit(r.figure), 15.5f) }
                    Text(word?.first ?: "", style = NoopType.caption.copy(fontWeight = FontWeight.SemiBold), color = word?.second ?: Palette.textSecondary, textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.width(50.dp))
                }
            }
        }
    }
}

// MARK: - The month

@Composable
private fun MonthDays(recovery: Map<String, Double>, today: LocalDate, onOpenDay: (LocalDate) -> Unit) {
    val month = YearMonth.from(today)
    val lead = month.atDay(1).dayOfWeek.value - 1
    val cells = List(lead) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val monday = LocalDate.of(2024, 1, 1)
            (0L..6L).forEach { Text(dayLetter(monday.plusDays(it)), style = NoopType.caption, color = Palette.textSecondary, textAlign = TextAlign.Center, modifier = Modifier.weight(1f)) }
        }
        cells.chunked(7).forEach { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                week.forEach { d -> DayCell(d, d?.let { recovery[it.toString()] }, today, onOpenDay, Modifier.weight(1f)) }
                repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun DayCell(d: LocalDate?, score: Double?, today: LocalDate, onOpenDay: (LocalDate) -> Unit, modifier: Modifier) {
    if (d == null) { Spacer(modifier.height(38.dp)); return }
    val shape = RoundedCornerShape(10.dp)
    val future = d.isAfter(today)
    val t = rememberReveal(420, d.dayOfMonth * 22)
    val name = dayAndMonth(d) + (score?.let { ", ${it.roundToInt()}" } ?: "")
    Box(
        modifier.height(38.dp).graphicsLayer { val s = 0.7f + 0.3f * t; scaleX = s; scaleY = s; alpha = t }.clip(shape)
            .then(
                if (score != null) Modifier.background(recoveryTone(score.roundToInt().toDouble()))
                else Modifier.border(1.dp, Palette.hairline, shape),
            )
            .then(if (d == today) Modifier.border(2.dp, Palette.textPrimary, shape) else Modifier)
            .then(if (future) Modifier else Modifier.clickable(role = Role.Button) { onOpenDay(d) })
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        if (score != null) Text("${score.roundToInt()}", style = NoopType.captionNumber.copy(fontWeight = FontWeight.SemiBold), color = inkOn(recoveryTone(score.roundToInt().toDouble())), modifier = Modifier.clearAndSetSemantics {})
        else Text("${d.dayOfMonth}", style = NoopType.captionNumber, color = Palette.textTertiary, modifier = Modifier.clearAndSetSemantics {})
    }
}

// MARK: - The six metrics

@Composable
private fun SixTiles(data: TrendsData, onOpen: (String) -> Unit) {
    val m = data.minutes
    val waiting = uiString(R.string.tuup_waiting)
    Pair2(
        { mod ->
            val points = m?.strongWeek(0)?.filterNotNull()?.takeIf { it.isNotEmpty() }?.sumOf { it.points }
            Tile(mod, TuupIcons.Flame, uiString(R.string.tuup_tr_strong), Palette.effortColor, points?.toString() ?: waiting, if (points == null) "" else uiString(R.string.tuup_out_of, DayMetrics.weeklyGoal), { onOpen(TrendsRoute.STRONG.route) }) {
                FillBar((points ?: 0) / DayMetrics.weeklyGoal.toFloat(), Palette.effortColor)
            }
        },
        { mod ->
            val s = m?.still
            Tile(mod, TuupIcons.Seat, uiString(R.string.tuup_tr_still), Palette.statusWarning, s?.let { spanText(it.still.toDouble()) } ?: waiting, s?.longest?.let { uiString(R.string.tuup_tr_longest_short, spanText(it.minutes.toDouble())) } ?: "", { onOpen(TrendsRoute.STILL.route) }) {
                val hours = s?.movingByHour.orEmpty()
                val good = Palette.chargeColor
                val few = Palette.statusWarning
                if (hours.isEmpty()) FillBar(0f, few) else SlimBars(hours.map { it?.div(45f) }, { if ((hours[it] ?: 0) >= DayMetrics.movingHourMinutes) good else few }, 16.dp)
            }
        },
    )
    Pair2(
        { mod ->
            val e = m?.energyToday
            Tile(mod, TuupIcons.Battery, uiString(R.string.tuup_tr_energy), EnergyCyan, e?.now?.roundToInt()?.toString() ?: waiting, if (e == null) "" else uiString(R.string.tuup_out_of, 100), { onOpen(TrendsRoute.ENERGY.route) }) {
                FillBar(((e?.now ?: 0.0) / 100).toFloat(), EnergyCyan, height = 13.dp)
            }
        },
        { mod ->
            val b = m?.bodyAge?.result
            Tile(mod, TuupIcons.Rings, uiString(R.string.tuup_tr_body_age), Palette.sleepREM, b?.body?.roundToInt()?.toString() ?: waiting, if (m?.bodyAge?.settling != null) uiString(R.string.tuup_cal_short) else b?.let { ageGap(it.body, it.real) } ?: "", { onOpen(TrendsRoute.BODY_AGE.route) }) { AgeRuler(b?.body, b?.real) }
        },
    )
    Pair2(
        { mod ->
            val n = m?.night
            Tile(mod, Icons.Filled.Favorite, uiString(R.string.tuup_tr_asleep_short), Palette.metricRose, n?.asleepBpm?.roundToInt()?.toString() ?: waiting, n?.let { signed(-it.dropPct) + "%" } ?: "", { onOpen(TrendsRoute.NIGHT_HEART.route) }) {
                if (n == null) FillBar(0f, Palette.metricRose) else MiniLine(n.curve.map { it.second }, Palette.metricRose, Modifier.fillMaxWidth().height(16.dp))
            }
        },
        { mod ->
            val fresh = data.records.count { it.thisMonth }
            val gold = MedalGold
            val off = Palette.surfaceInset
            Tile(mod, TuupIcons.Trophy, uiString(R.string.tuup_tr_records), MedalGold, if (data.records.isEmpty()) waiting else "$fresh", if (data.records.isEmpty()) "" else uiString(R.string.tuup_tr_in_month), { onOpen(TrendsRoute.RECORDS.route) }) {
                Canvas(Modifier.fillMaxWidth().height(14.dp).clearAndSetSemantics {}) {
                    val r = size.height / 2
                    repeat(6) { i -> drawPath(hexagon(r + i * 20.dp.toPx(), r, r), if (i < fresh) gold else off) }
                }
            }
        },
    )
}

/** "\u22123 anos" from the two whole ages on screen, so the sum always closes. */
internal fun ageGap(body: Double, real: Double): String = (body.roundToInt() - real.roundToInt()).let { g ->
    if (g == 0) uiString(R.string.tuup_tr_same_age) else uiString(if (abs(g) == 1) R.string.tuup_tr_one_year else R.string.tuup_tr_n_years, signed(g.toDouble()))
}

@Composable
private fun Pair2(a: @Composable (Modifier) -> Unit, b: @Composable (Modifier) -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(Metrics.gap)) {
        a(Modifier.weight(1f).fillMaxHeight())
        b(Modifier.weight(1f).fillMaxHeight())
    }
}

@Composable
private fun Tile(modifier: Modifier, icon: ImageVector, name: String, tint: Color, value: String, side: String, onClick: () -> Unit, foot: @Composable () -> Unit) {
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    NoopCard(modifier.liquidPress(press).clickable(press, null, role = Role.Button, onClick = onClick), padding = 14.dp) {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(7.dp))
                Text(name, style = NoopType.subhead.copy(fontWeight = FontWeight.SemiBold), color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Chevron()
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).heightIn(min = 28.dp), contentAlignment = Alignment.CenterStart) { ValueUnit(value, size = 22f) }
                Text(side, style = NoopType.caption.copy(fontWeight = FontWeight.SemiBold), color = tint, maxLines = 1)
            }
            Box(Modifier.fillMaxWidth().heightIn(min = 16.dp), contentAlignment = Alignment.CenterStart) { foot() }
        }
    }
}

/** Years side by side: the tall purple mark is the body's age, the tall white one the real age. */
@Composable
private fun AgeRuler(body: Double?, real: Double?) {
    val purple = Palette.sleepREM
    val white = Palette.textPrimary
    val off = Palette.hairlineStrong
    Canvas(Modifier.fillMaxWidth().height(16.dp).clearAndSetSemantics {}) {
        val n = 21
        val mid = if (body != null && real != null) ((body + real) / 2).roundToInt() else 0
        repeat(n) { i ->
            val year = mid - n / 2 + i
            val mark = if (body == null || real == null) null else if (year == body.roundToInt()) purple else if (year == real.roundToInt()) white else null
            val h = if (mark != null) size.height else size.height / 2
            val w = 2.dp.toPx()
            drawRoundRect(mark ?: off, Offset((size.width - w) * i / (n - 1), size.height - h), androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(w / 2))
        }
    }
}

// MARK: - What helps

@Composable
internal fun helperName(h: Helper): String = when (h.auto) {
    null -> habitLook(h.name).first?.let { uiString(it) } ?: localLiteral(h.name)
    AutoHabit.MORE_SLEEP -> uiString(R.string.tuup_tr_habit_sleep)
    AutoHabit.EARLY_BED -> uiString(R.string.tuup_tr_habit_bed)
    AutoHabit.MORE_STEPS -> uiString(R.string.tuup_tr_habit_steps)
    AutoHabit.HARD_DAY -> uiString(R.string.tuup_tr_habit_effort)
}

@Composable
private fun HelpCard(data: TrendsData, onOpen: () -> Unit) {
    val left = HELP_DAYS - data.helpDays
    val waiting = data.helpers.isEmpty() && left > 0
    TapCard(onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TileIcon(TuupIcons.Rise, Palette.chargeColor, size = 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(uiString(R.string.tuup_tr_helps), style = NoopType.body.copy(fontWeight = FontWeight.SemiBold), color = Palette.textPrimary, maxLines = 1)
                Caption(
                    if (!waiting) uiString(if (data.helpers.isEmpty()) R.string.tuup_tr_helps_none else R.string.tuup_tr_helps_note)
                    else if (left > 1) uiString(R.string.tuup_tr_days_missing, left)
                    else uiString(R.string.tuup_tr_day_missing),
                )
            }
            if (waiting) ValueUnit("${data.helpDays}", uiString(R.string.tuup_out_of, HELP_DAYS), 19f)
            Chevron()
        }
        if (waiting) FillBar(data.helpDays / HELP_DAYS.toFloat(), Palette.chargeColor, Modifier.padding(top = 12.dp))
        else data.helpers.forEachIndexed { i, h ->
            if (i == 0) Spacer(Modifier.height(6.dp)) else RowLine()
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(helperName(h), style = NoopType.subhead, color = Palette.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 12.dp))
                Text(signed(h.delta), style = NoopType.number(17f), color = if (h.delta > 0) Palette.chargeColor else Palette.statusWarning)
            }
        }
    }
}
