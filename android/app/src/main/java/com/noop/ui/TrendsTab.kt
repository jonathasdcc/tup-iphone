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
import androidx.compose.foundation.layout.wrapContentWidth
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
import androidx.compose.ui.geometry.Size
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.R
import com.noop.analytics.DayMetrics
import com.noop.analytics.HealthSigns
import com.noop.analytics.HrZoneSet
import com.noop.analytics.TrendCompare
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.roundToInt

/** The pages a tap in Trends can open; [route] is what follows "trends/". */
internal enum class TrendsRoute(val route: String) {
    STRONG("strong"), STILL("still"), ENERGY("energy"), BODY_AGE("age"), NIGHT_HEART("night"), RECORDS("records"), HELPS("helps"), ZONES("zones"), LOAD("load"),

    /** Pages shared with other tabs. */
    CALORIES("vital/active_kcal"), VO2("vital/vo2max_est"), HEALTH("out/health")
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
 * Trends: the six metrics first, then whether this week or month is better than the last one with each figure
 * against its usual range, how each day of the last months went, and what helps.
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
        if (data == null || data.isEmpty) {
            PageEmpty(TuupIcons.Rise, Palette.chargeColor, data == null, uiString(R.string.tuup_tr_empty))
            return@ScreenScaffold
        }
        SectionTitle(uiString(R.string.tuup_tr_metrics))
        SixTiles(data, onOpen)
        data.minutes?.let { HeartZonesCard(it) { onOpen(TrendsRoute.ZONES.route) } }
        val read = remember(data.figures, period) { trendsRead(data.figures, data.today, period) }
        SectionTitle(uiString(R.string.tuup_tr_progress)) {
            SegmentedPillControl(
                items = TrendsPeriod.entries, selection = period,
                label = { uiString(if (it == TrendsPeriod.WEEK) R.string.tuup_week else R.string.tuup_tr_month) }, onSelect = { period = it },
            )
        }
        Verdict(read, period, data.today)
        FiguresCard(read, onOpen)
        SectionTitle(uiString(R.string.tuup_tr_body))
        BodyTiles(data, onOpen)
        val recovery = data.figures.getValue(Figure.RECOVERY)
        SectionTitle(uiString(R.string.tuup_tr_day_by_day))
        RecoveryMapCard(recovery, data.today) { MonthDays(recovery, data.today, onOpenDay) }
        HelpCard(data) { onOpen(TrendsRoute.HELPS.route) }
    }
}

@Composable
private fun SectionTitle(title: String, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = NoopType.title2, color = Palette.textPrimary, maxLines = 1, modifier = Modifier.weight(1f))
        trailing()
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

// MARK: - Your usual

@Composable
internal fun standingWord(s: TrendCompare.Standing): Pair<String, Color> = when (s) {
    TrendCompare.Standing.NORMAL -> uiString(R.string.tuup_normal) to Palette.textSecondary
    TrendCompare.Standing.GREAT -> uiString(R.string.tuup_tr_great) to Palette.chargeColor
    TrendCompare.Standing.LOW -> uiString(R.string.tuup_low) to Palette.statusWarning
    TrendCompare.Standing.HIGH -> uiString(R.string.tuup_high) to Palette.statusWarning
}

/** One line a figure: the period's mean against the usual range, and what changed since the period before. */
@Composable
private fun FiguresCard(read: TrendsRead, onOpen: (String) -> Unit) {
    NoopCard {
        Column {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Caption(uiString(R.string.tuup_tr_usual_note))
            }
            Spacer(Modifier.height(4.dp))
            read.figures.forEachIndexed { i, r ->
                if (i > 0) RowLine()
                FigureRow(r) { onOpen(chartRoute(r.figure)) }
            }
        }
    }
}

@Composable
private fun FigureRow(r: FigureRead, onOpen: () -> Unit) {
    val l = look(r.figure)
    val c = r.change
    val (word, wordInk) = if (r.now != null && r.usual != null) standingWord(TrendCompare.standing(r.now, r.usual, r.figure.rule.higherIsBetter)) else "" to Palette.textSecondary
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).heightIn(min = 62.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(l.icon, null, tint = l.tint, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(11.dp))
        Column(Modifier.width(102.dp * LocalDensity.current.fontScale)) {
            Text(uiString(l.name), style = NoopType.subhead.copy(fontWeight = FontWeight.SemiBold), color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (c != null) Caption(uiString(R.string.tuup_tr_before, figureText(r.figure, c.before)))
        }
        Column(Modifier.weight(1f).padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (r.now != null && r.usual != null) {
                RangeBar(r.usual.position(r.now), 0.333f..0.667f, if (wordInk == Palette.textSecondary) Palette.textPrimary else wordInk, Modifier.fillMaxWidth())
                Spacer(Modifier.height(3.dp))
                Text(word, style = NoopType.caption, color = wordInk, maxLines = 1, softWrap = false, modifier = Modifier.wrapContentWidth(unbounded = true))
            }
        }
        Column(Modifier.width(92.dp), horizontalAlignment = Alignment.End) {
            ValueUnit(r.now?.let { figureText(r.figure, it) } ?: uiString(if (r.figure == Figure.RECOVERY) R.string.tuup_cal_title else R.string.tuup_waiting), if (r.now == null) "" else figureUnit(r.figure), if (r.now == null) 14f else 19f)
            if (c != null) {
                val ink = when (c.verdict) {
                    TrendCompare.Verdict.BETTER -> Palette.chargeColor
                    TrendCompare.Verdict.WORSE -> Palette.statusWarning
                    TrendCompare.Verdict.SAME -> Palette.textSecondary
                }
                if (c.verdict == TrendCompare.Verdict.SAME) Caption(uiString(R.string.tuup_tr_same), color = ink)
                else Row(verticalAlignment = Alignment.CenterVertically) {
                    val (delta, unit) = figureDelta(r.figure, c)
                    TrendGlyph(if (c.delta > 0) Trend.UP else Trend.DOWN, ink)
                    Spacer(Modifier.width(5.dp))
                    Caption("$delta $unit".trim(), color = ink, bold = true)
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
            val e = m?.energyToday?.now?.roundToInt()
            BigTile(mod, TuupIcons.Battery, uiString(R.string.tuup_tr_energy), EnergyCyan, e?.toString() ?: waiting, if (e == null) "" else uiString(R.string.tuup_out_of, 100), { onOpen(TrendsRoute.ENERGY.route) }) { size ->
                EnergyBattery(e ?: 0, size)
            }
        },
        { mod ->
            val b = m?.bodyAge?.result
            // An age that still moves every day says nothing: until it settles, only how far along it is.
            val nights = m?.bodyAge?.settling
            BigTile(mod, TuupIcons.Rings, uiString(R.string.tuup_tr_body_age), Palette.sleepREM, nights?.toString() ?: b?.body?.roundToInt()?.toString() ?: waiting, if (nights != null) uiString(R.string.tuup_tr_of_nights, BODY_AGE_NIGHTS) else b?.let { ageGap(it.body, it.real) } ?: "", { onOpen(TrendsRoute.BODY_AGE.route) }) { size ->
                if (nights != null) SettlingRing(nights, size) else if (b != null) TreeRings(b.body.roundToInt(), b.real.roundToInt(), size, every = 3)
            }
        },
    )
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
private fun Tile(modifier: Modifier, icon: ImageVector, name: String, tint: Color, value: String, side: String, onClick: () -> Unit, sideTint: Color = tint, foot: @Composable () -> Unit) {
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val tight = tightTiles()
    val roomy = tileRoom() >= 392f
    NoopCard(modifier.liquidPress(press).clickable(press, null, role = Role.Button, onClick = onClick), padding = 14.dp) {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(7.dp))
                TileName(name, tight, Modifier.weight(1f))
                if (roomy) Chevron()
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = if (tight) 0.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).heightIn(min = 28.dp), contentAlignment = Alignment.CenterStart) { ValueUnit(value, size = 22f) }
                if (!tight) TileSide(side, sideTint)
            }
            if (tight) Box(Modifier.padding(bottom = 10.dp)) { TileSide(side, sideTint) }
            Box(Modifier.fillMaxWidth().heightIn(min = 16.dp), contentAlignment = Alignment.CenterStart) { foot() }
        }
    }
}

@Composable
private fun TileName(name: String, tight: Boolean, modifier: Modifier) = Text(
    name, style = (if (tight) NoopType.caption else NoopType.subhead).copy(fontWeight = FontWeight.SemiBold),
    color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier,
)

@Composable
private fun TileSide(side: String, tint: Color, lines: Int = 1) = Text(side, style = NoopType.caption.copy(fontWeight = FontWeight.SemiBold), color = tint, maxLines = lines)

/** A narrow phone or large text: the tiles stack what would not fit side by side. */
@Composable
private fun tightTiles(): Boolean = tileRoom() < 370f

@Composable
private fun tileRoom(): Float = LocalConfiguration.current.screenWidthDp / LocalDensity.current.fontScale

/** The two metrics that open the tab: the figure large, its own picture beside it. */
@Composable
private fun BigTile(modifier: Modifier, icon: ImageVector, name: String, tint: Color, value: String, side: String, onClick: () -> Unit, picture: @Composable (Dp) -> Unit) {
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val tight = tightTiles()
    val roomy = tileRoom() >= 392f
    NoopCard(modifier.liquidPress(press).clickable(press, null, role = Role.Button, onClick = onClick), padding = 14.dp) {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(7.dp))
                TileName(name, tight, Modifier.weight(1f))
                if (roomy) Chevron()
            }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp).height(if (tight) 76.dp else 96.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    ValueUnit(value, size = if (value.length > 3) 15f else 38f)
                    if (!tight) TileSide(side, tint, lines = 2)
                }
                picture(if (tight) 74.dp else if (roomy) 88.dp else 80.dp)
            }
            if (tight) Box(Modifier.padding(top = 6.dp)) { TileSide(side, tint) }
        }
    }
}

/** Nights gathered so far, as a ring that closes. */
@Composable
internal fun SettlingRing(nights: Int, size: Dp) {
    val t = rememberReveal(1000)
    val track = Palette.surfaceInset
    val ink = Palette.sleepREM
    Canvas(Modifier.size(size).clearAndSetSemantics {}) {
        val pen = this.size.width * 0.09f
        val at = Offset(pen, pen)
        val box = Size(this.size.width - pen * 2, this.size.height - pen * 2)
        drawArc(track, 0f, 360f, false, at, box, style = Stroke(pen))
        drawArc(ink, -90f, 360f * t * nights / BODY_AGE_NIGHTS, false, at, box, style = Stroke(pen, cap = StrokeCap.Round))
    }
}

// MARK: - Heart zones

@Composable
private fun HeartZonesCard(m: TrendsMinutes, onOpen: () -> Unit) {
    var week by rememberSaveable { mutableStateOf(true) }
    SectionTitle(uiString(R.string.tuup_tr_zones)) {
        SegmentedPillControl(
            items = listOf(false, true), selection = week,
            label = { uiString(if (it) R.string.tuup_week else R.string.today_day_today) }, onSelect = { week = it },
        )
    }
    val now = m.zoneSum(if (week) 7 else 1)
    val before = if (week && m.zones.dropLast(7).takeLast(7).count { it.second != null } >= 4) m.zoneSum(7, back = 7) else null
    TapCard(onOpen) {
        ZoneRows(now ?: List(5) { 0 }, before, m.zoneSet)
        RowLine()
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(uiString(R.string.tuup_tr_zones_more), style = NoopType.subhead.copy(fontWeight = FontWeight.SemiBold), color = Palette.textPrimary, modifier = Modifier.weight(1f))
            Chevron()
        }
    }
}

/** Zone 5 at the top: its beats, the time in it, and what changed since the week before. */
@Composable
internal fun ZoneRows(minutes: List<Int>, before: List<Int>?, zones: HrZoneSet) {
    // Zone 1 is any light moving about and would flatten the others, so past their scale its bar is just full.
    val top = minutes.drop(1).max().coerceAtLeast(30).toFloat()
    val scale = LocalDensity.current.fontScale
    Column {
        for (z in 5 downTo 1) {
            if (z < 5) RowLine()
            val color = Palette.hrZoneColor(z)
            val bounds = zones.zones[z - 1]
            val min = minutes[z - 1]
            Row(Modifier.fillMaxWidth().heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(color), contentAlignment = Alignment.Center) {
                    Text("$z", style = NoopType.bodyNumber.copy(fontWeight = FontWeight.Bold), color = Color(0xFF0B0C0F))
                }
                Spacer(Modifier.width(11.dp))
                Column(Modifier.width(84.dp * scale)) {
                    Text(zoneWord(z), style = NoopType.subhead.copy(fontWeight = FontWeight.SemiBold), color = Palette.textPrimary, maxLines = 1)
                    Caption(if (z == 5) "${bounds.lower.roundToInt()}+ bpm" else "${bounds.lower.roundToInt()}\u2013${bounds.upper.roundToInt() - 1} bpm")
                }
                FillBar(min / top, color, Modifier.weight(1f).padding(horizontal = 8.dp), height = 9.dp)
                Column(Modifier.width(72.dp * scale), horizontalAlignment = Alignment.End) {
                    ValueUnit(if (min < 60) "$min" else spanText(min.toDouble()), if (min < 60) "min" else "", 18f)
                    if (before != null) (min - before[z - 1]).let { d -> Caption(if (d == 0) uiString(R.string.tuup_tr_same) else signed(d.toDouble()) { v -> spanShort(v.roundToInt()) }) }
                }
            }
        }
    }
}

// MARK: - Your body

/** What used to be found only in Settings. */
@Composable
private fun BodyTiles(data: TrendsData, onOpen: (String) -> Unit) {
    val b = data.body
    val waiting = uiString(R.string.tuup_waiting)
    Pair2(
        { mod ->
            val days = b.effort.count { it.second != null }
            Tile(
                mod, TuupIcons.Bolt, uiString(R.string.tuup_tr_load), Palette.effortColor, b.load?.let { "${it.pct}%" } ?: "$days",
                b.load?.let { loadWord(it) } ?: uiString(R.string.tuup_tr_of_days, DayMetrics.loadDays), { onOpen(TrendsRoute.LOAD.route) },
                sideTint = b.load?.let { if (it.level == 0) Palette.chargeColor else Palette.statusWarning } ?: Palette.effortColor,
            ) { if (b.load == null) FillBar(days / DayMetrics.loadDays.toFloat(), Palette.effortColor) else LoadBar(b.load) }
        },
        { mod ->
            val today = b.calories[data.today.toString()]
            val week = weekEnding(data.today).map { b.calories[it.toString()] }
            val past = week.dropLast(1).filterNotNull()
            val top = week.filterNotNull().maxOrNull() ?: 1.0
            Tile(
                mod, TuupIcons.Flame, uiString(R.string.tuup_tr_calories), Palette.statusWarning, today?.let(::grouped) ?: waiting,
                if (past.isEmpty()) "" else uiString(R.string.tuup_tr_avg_short, grouped(past.average())), { onOpen(TrendsRoute.CALORIES.route) },
            ) {
                val old = Palette.statusWarning.copy(alpha = 0.45f)
                val ink = Palette.statusWarning
                SlimBars(week.map { v -> v?.let { (it / top).toFloat() } }, { if (it == 6) ink else old }, 16.dp)
            }
        },
    )
    Pair2(
        { mod ->
            val v = b.vo2.lastOrNull()
            Tile(
                mod, TuupIcons.Breath, uiString(R.string.tuup_tr_vo2), Palette.metricCyan, v?.let { "${it.roundToInt()}" } ?: waiting,
                if (v == null) "" else "ml/kg", { onOpen(TrendsRoute.VO2.route) },
            ) { if (b.vo2.size > 1) MiniLine(b.vo2.takeLast(12), Palette.metricCyan, Modifier.fillMaxWidth().height(16.dp)) else FillBar(((v ?: 0.0) / 65).toFloat(), Palette.metricCyan) }
        },
        { mod ->
            val known = b.signs.filter { it.level != null }
            val fine = known.count { it.level == HealthSigns.Level.NORMAL }
            Tile(
                mod, TuupIcons.Pulse, uiString(R.string.tuup_aj_health), Palette.metricRose, if (known.isEmpty()) waiting else "$fine",
                if (known.isEmpty()) "" else uiString(R.string.tuup_tr_signs_ok, known.size), { onOpen(TrendsRoute.HEALTH.route) },
                sideTint = if (fine == known.size) Palette.chargeColor else Palette.statusWarning,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    b.signs.ifEmpty { List(4) { null } }.forEach { r ->
                        Box(Modifier.weight(1f).height(7.dp).clip(RoundedCornerShape(4.dp)).background(r?.level?.let { levelColor(it) } ?: Palette.surfaceInset))
                    }
                }
            }
        },
    )
}

@Composable
internal fun loadWord(l: DayMetrics.Load): String = uiString(if (l.level < 0) R.string.tuup_tr_load_light else if (l.level == 0) R.string.tuup_tr_load_right else R.string.tuup_tr_load_heavy)

/** 40% to 170% of the usual load, with the stretch the body keeps up with marked. */
@Composable
internal fun LoadBar(l: DayMetrics.Load) = RangeBar(
    (l.pct - 40) / 130f, (DayMetrics.Load.easing - 40) / 130f..(DayMetrics.Load.heavy - 40) / 130f,
    if (l.level == 0) Palette.chargeColor else Palette.statusWarning, Modifier.fillMaxWidth(),
)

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
