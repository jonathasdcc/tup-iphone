package com.noop.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.noop.R
import com.noop.analytics.Baselines
import com.noop.analytics.HealthSigns
import com.noop.analytics.HrZoneSet
import com.noop.analytics.HrZones
import com.noop.analytics.NapCandidate
import com.noop.analytics.ScoreReasons
import com.noop.analytics.StrainScorer
import com.noop.analytics.VitalBands
import com.noop.data.DailyMetric
import com.noop.data.HrBucket
import com.noop.data.SleepSession
import com.noop.data.WorkoutRow
import com.noop.widget.StressPoint
import com.noop.widget.StressTrace
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import kotlin.math.sqrt

// The pieces of Today and the two score pages opened from it. Every figure arrives resolved from
// TodayScreen; nothing here reads the strap or changes a score.

/** What the day's heart curve is made of. */
internal data class DayHeart(
    val buckets: List<HrBucket> = emptyList(),
    val sleep: SleepSession? = null,
    val workouts: List<WorkoutRow> = emptyList(),
    /** Sleep of the day apart from the night. */
    val naps: List<SleepSession> = emptyList(),
    /** False until the day was read, so an unread day is not mistaken for an empty one. */
    val loaded: Boolean = false,
    /** Where the day begins: midnight, or falling asleep when the day follows the sleep. */
    val start: Long = 0,
)

private val clock: DateTimeFormatter = DateTimeFormatter.ofPattern("H:mm")

internal fun clockOf(sec: Long): String = Instant.ofEpochSecond(sec).atZone(ZoneId.systemDefault()).format(clock)

/** 444 minutes as "7h24". */
internal fun spanText(minutes: Double): String {
    val m = minutes.roundToInt().coerceAtLeast(0)
    return "${m / 60}h${(m % 60).toString().padStart(2, '0')}"
}

/** "16 min", or "1h05" from an hour on. */
internal fun spanShort(minutes: Int): String = if (minutes < 60) "$minutes min" else spanText(minutes.toDouble())

/** The minutes awake between two times of a night, so that the times and the hours slept add up on screen. */
internal fun awakeMinutes(from: Long, to: Long, asleepMin: Double?): Int? {
    val slept = asleepMin?.roundToInt()?.takeIf { it > 0 } ?: return null
    return (Math.floorDiv(to, 60L) - Math.floorDiv(from, 60L) - slept).toInt().takeIf { it > 0 }
}

/** One letter for a weekday, in the phone's language. */
internal fun dayLetter(day: LocalDate): String =
    day.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()).uppercase(Locale.getDefault())

internal fun weekEnding(day: LocalDate): List<LocalDate> = (6 downTo 0).map { day.minusDays(it.toLong()) }

// MARK: - Header

/** Avatar, the day with its arrows, and the strap's charge. The day opens the calendar. */
@Composable
internal fun TodayTopBar(
    dayTitle: String,
    isToday: Boolean,
    canGoBack: Boolean,
    canGoForward: Boolean,
    battery: HeaderBatteryDisplay.State,
    syncing: Boolean,
    scanning: Boolean,
    onRescan: (() -> Unit)?,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onPickDay: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDevices: () -> Unit,
    newAward: Boolean = false,
    onOpenAwards: () -> Unit = {},
) {
    TopBarLayout(Modifier.fillMaxWidth().height(48.dp)) {
        Box {
            val label = uiString(R.string.l10n_today_screen_profile_and_settings_9b3d12f2)
            Box(Modifier.size(34.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onOpenSettings).semantics { contentDescription = label }) {
                ProfileAvatar(size = 34.dp)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            DayArrow(Icons.AutoMirrored.Filled.KeyboardArrowLeft, uiString(R.string.tuup_previous_day), canGoBack, onPrevious)
            Text(
                dayTitle, style = NoopType.headline.copy(fontSize = NoopType.headline.fontSize * 1.08f), maxLines = 1,
                // Today wears the brand green; every other day is plain, so a glance says which one is open.
                color = if (isToday && !Palette.isBlack) Palette.chargeColor else Palette.textPrimary,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).clip(RoundedCornerShape(50)).background(if (isToday && !Palette.isBlack) Palette.chargeColor.copy(alpha = 0.15f) else Color.Transparent).clickable(role = Role.Button, onClickLabel = uiString(R.string.today_action_change_day), onClick = onPickDay)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
            DayArrow(Icons.AutoMirrored.Filled.KeyboardArrowRight, uiString(R.string.tuup_next_day), canGoForward, onNext)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TrophyButton(newAward, onOpenAwards)
            StrapStatus(battery, syncing, scanning, onRescan, onOpenDevices)
        }
    }
}

/** Start, middle and end. The middle is centred, and gives way to the end when a long date or a larger font needs it. */
@Composable
private fun TopBarLayout(modifier: Modifier, content: @Composable () -> Unit) = Layout(content, modifier) { parts, limits ->
    val free = Constraints(maxHeight = limits.maxHeight)
    val start = parts[0].measure(free)
    val end = parts[2].measure(free)
    val room = (limits.maxWidth - start.width - end.width).coerceAtLeast(0)
    val middle = parts[1].measure(free.copy(maxWidth = room))
    layout(limits.maxWidth, limits.maxHeight) {
        fun top(p: Placeable) = (limits.maxHeight - p.height) / 2
        start.placeRelative(0, top(start))
        middle.placeRelative(((limits.maxWidth - middle.width) / 2).coerceIn(start.width, start.width + room - middle.width), top(middle))
        end.placeRelative(limits.maxWidth - end.width, top(end))
    }
}

/** The way to the awards. The gold dot is there until a new one was looked at. */
@Composable
private fun TrophyButton(new: Boolean, onClick: () -> Unit) {
    val label = uiString(R.string.tuup_aw_title) + if (new) ". ${uiString(R.string.tuup_aw_new)}" else ""
    Box(
        Modifier.size(width = 34.dp, height = 44.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(TuupIcons.Trophy, null, tint = Palette.textPrimary, modifier = Modifier.size(21.dp))
        if (new) Box(Modifier.align(Alignment.TopEnd).padding(top = 9.dp, end = 5.dp).size(8.dp).clip(CircleShape).background(MedalGold))
    }
}

@Composable
private fun DayArrow(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick).alpha(if (enabled) 1f else 0.3f),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = Palette.textSecondary, modifier = Modifier.size(20.dp)) }
}

/** Battery while the strap is here; a tap-to-search icon while it is away; the icon turns while data arrives. */
@Composable
private fun StrapStatus(battery: HeaderBatteryDisplay.State, syncing: Boolean, scanning: Boolean, onRescan: (() -> Unit)?, onOpenDevices: () -> Unit) {
    val away = onRescan != null
    val spin = if (syncing || scanning) rememberPulse(1_400) else 0f
    val pct = (battery as? HeaderBatteryDisplay.State.Charge)?.pct
    val tint = when {
        away -> Palette.textSecondary
        pct != null && pct < 20 -> Palette.statusCritical
        else -> if (Palette.isBlack) Palette.textPrimary else Palette.chargeColor
    }
    val label = uiString(if (away) R.string.tuup_find_strap else R.string.nav_devices)
    Row(
        Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button) { if (away) { if (!scanning) onRescan?.invoke() } else onOpenDevices() }
            .padding(horizontal = 4.dp).semantics { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (away || syncing) {
            Icon(TuupIcons.Sync, null, tint = tint, modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = 360f * spin })
        } else {
            Icon(TuupIcons.Strap, null, tint = tint, modifier = Modifier.size(18.dp))
        }
        if (pct != null && !away) {
            Spacer(Modifier.width(7.dp))
            Text("${pct.roundToInt()}%", style = NoopType.number(15.5f), color = Palette.textPrimary, maxLines = 1)
        }
    }
}

// MARK: - The three scores

internal data class ScoreArc(
    val label: String,
    val value: String?,
    val fraction: Double,
    val color: Color,
    val empty: String,
    val target: ClosedFloatingPointRange<Float>? = null,
    val faded: Boolean = false,
    /** One word under the number, while it is still being learned. */
    val note: String? = null,
    val onTap: (() -> Unit)?,
)

/** Sleep, Recovery and Effort side by side, Recovery larger. */
@Composable
internal fun ThreeArcs(sleep: ScoreArc, recovery: ScoreArc, effort: ScoreArc) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
        SmallArc(sleep, 96.dp, 9.dp, 27f)
        SmallArc(recovery, 142.dp, 12.dp, 42f)
        SmallArc(effort, 96.dp, 9.dp, 27f)
    }
}

@Composable
private fun SmallArc(a: ScoreArc, size: Dp, stroke: Dp, number: Float) {
    val press = remember { MutableInteractionSource() }
    Column(
        Modifier.width(size).liquidPress(press).clickable(
            press, null, enabled = a.onTap != null, role = Role.Button,
            onClickLabel = uiString(R.string.today_action_open_detail, a.label), onClick = { a.onTap?.invoke() },
        ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // The opening at the foot of the arc is empty, so the name moves up into it.
        ArcGauge(a.fraction, a.color, Modifier.size(size).alpha(if (a.faded) 0.7f else 1f), stroke = stroke, target = a.target) {
            if (a.value != null) {
                val n = a.value.toDoubleOrNull()
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (n != null && n % 1.0 == 0.0) CountUpText(n, { it.roundToInt().toString() }, style = NoopType.number(number), color = Palette.textPrimary)
                    else Text(a.value, style = NoopType.number(number), color = Palette.textPrimary, maxLines = 1)
                    a.note?.let { Text(it, style = NoopType.caption, color = Palette.textSecondary, maxLines = 1) }
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    a.note?.let { Text(it, style = NoopType.caption.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = Palette.textPrimary, maxLines = 1, softWrap = false) }
                    Text(a.empty, style = NoopType.caption, color = Palette.textSecondary, textAlign = TextAlign.Center, modifier = Modifier.width(size * 0.62f))
                }
            }
        }
        Text(
            a.label, style = NoopType.subhead.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = a.color,
            maxLines = 1, softWrap = false, modifier = Modifier.graphicsLayer { translationY = -size.toPx() * 0.075f },
        )
    }
}

// MARK: - Health and stress

@Composable
internal fun HealthStressRow(
    signs: List<HealthSigns.Reading>,
    stress: Double?,
    curve: List<StressPoint>,
    onOpenHealth: () -> Unit,
    onOpenStress: () -> Unit,
    isToday: Boolean = true,
) {
    val judged = signs.filter { it.level != null }
    val ok = judged.count { it.level == HealthSigns.Level.NORMAL }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(Metrics.gap)) {
        val allOk = judged.isNotEmpty() && ok == judged.size
        val healthTint = if (judged.isEmpty()) Palette.textTertiary else if (allOk) Palette.chargeColor else Palette.statusWarning
        DuoCard(Icons.Outlined.HealthAndSafety, uiString(R.string.nav_health), healthTint, onOpenHealth, Modifier.weight(1f)) {
            if (signs.isEmpty() && !isToday) DuoWait(uiString(R.string.tuup_no_reading).replaceFirstChar { it.uppercase() }, uiString(R.string.tuup_day_no_night))
            else if (signs.isEmpty()) DuoWait(uiString(R.string.tuup_after_sleep), uiString(R.string.tuup_health_waiting, HealthSigns.Sign.entries.size))
            else if (judged.isEmpty()) DuoWait(
                uiString(R.string.tuup_hs_learn_x, signs.maxOf { it.nights }.coerceAtMost(Baselines.minNightsTrust - 1), Baselines.minNightsTrust), uiString(R.string.tuup_hs_learn),
            )
            else DuoValue(
                uiString(R.string.tuup_x_of_y, ok, judged.size),
                uiString(if (allOk) R.string.tuup_normal else R.string.tuup_attention), healthTint,
            )
            if (judged.isNotEmpty()) Row(Modifier.fillMaxWidth().height(22.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                judged.forEach { Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(levelColor(it.level))) }
            }
        }
        val band = stress?.let { StressBand.forScore(it) }
        val stressTint = when (band) {
            null -> Palette.textTertiary
            StressBand.Low -> Palette.chargeColor
            StressBand.Medium -> Palette.statusWarning
            StressBand.High -> Palette.effortColor
        }
        DuoCard(Icons.Outlined.GraphicEq, uiString(R.string.nav_stress), stressTint, onOpenStress.takeIf { isToday }, Modifier.weight(1f)) {
            if (stress == null && !isToday) DuoWait(uiString(R.string.tuup_no_reading).replaceFirstChar { it.uppercase() }, uiString(R.string.tuup_day_no_heart))
            else if (stress == null) DuoWait(uiString(R.string.tuup_waiting), uiString(R.string.tuup_stress_waiting))
            else DuoValue(
                String.format(Locale.getDefault(), "%.1f", stress),
                when (band) {
                    null -> ""
                    StressBand.Low -> uiString(R.string.tuup_low)
                    StressBand.Medium -> uiString(R.string.tuup_medium)
                    StressBand.High -> uiString(R.string.tuup_high)
                },
                stressTint,
            ) { if (isToday) curve.lastOrNull { it.level != null }?.let { StressLatest(it.ts, it.level ?: 0.0) } }
            val t = rememberReveal(900)
            if (stress != null) Row(Modifier.fillMaxWidth().height(22.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
                val bars = StressTrace.bridged(curve).takeLast(24).map { it.level to it.estimated }
                bars.ifEmpty { List(16) { null to false } }.forEach { (l, estimated) ->
                    val c = if (l == null) Palette.surfaceInset else if (estimated) Palette.metricCyan.copy(alpha = 0.55f) else if (l < 1) Palette.chargeColor else if (l < 2) Palette.statusWarning else Palette.effortColor
                    Box(Modifier.weight(1f).height((22.dp * ((l ?: 0.0) / 3.0).toFloat() * t).coerceAtLeast(3.dp)).clip(RoundedCornerShape(2.dp)).background(c))
                }
            }
        }
    }
}

/**
 * The latest reading, small beside the day's mean. One that is no longer recent also says its hour, and where
 * there is no room (large letters, narrow phone) the hour goes first and then the reading, never the mean.
 */
@Composable
private fun StressLatest(ts: Long, level: Double) {
    val now by produceState(System.currentTimeMillis() / 1000) {
        while (true) { delay(60_000); value = System.currentTimeMillis() / 1000 }
    }
    val recent = stressIsNow(ts, now)
    val words = (if (recent) uiString(R.string.tuup_st_now) else uiString(R.string.tuup_st_last, pointTimeLabel(ts))) + " " + oneDecimal(level)
    val hour = Instant.ofEpochSecond(ts).atZone(ZoneId.systemDefault()).hour
    Layout({
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(StressRamp.color(level)))
            Text(oneDecimal(level), style = NoopType.caption, color = Palette.textSecondary, maxLines = 1, modifier = Modifier.padding(start = 4.dp))
        }
        if (!recent) Text("${hour}h", style = NoopType.caption, color = Palette.textTertiary, maxLines = 1, modifier = Modifier.padding(start = 5.dp))
    }, Modifier.padding(start = 9.dp).clearAndSetSemantics { contentDescription = words }) { items, c ->
        val placed = items.map { it.measure(Constraints()) }
        var used = 0
        val shown = placed.takeWhile { p -> (used + p.width <= c.maxWidth).also { if (it) used += p.width } }
        val tall = shown.maxOfOrNull { it.height } ?: 0
        layout(used, tall) { var x = 0; shown.forEach { it.place(x, (tall - it.height) / 2); x += it.width } }
    }
}

@Composable
private fun DuoCard(icon: ImageVector, title: String, tint: Color, onClick: (() -> Unit)?, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    TapCard(onClick, modifier.fillMaxHeight()) {
        CardHead(title, icon, if (Palette.isBlack) Palette.textPrimary else tint) { if (onClick != null) Chevron() }
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@Composable
private fun DuoValue(value: String, word: String, tint: Color, beside: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(value, style = NoopType.number(22f), color = Palette.textPrimary, maxLines = 1)
        Box(Modifier.weight(1f)) { beside() }
        Text(word, style = NoopType.subhead, color = tint, maxLines = 1)
    }
}

/** What a card says before its first number: when it comes, and what brings it. */
@Composable
private fun DuoWait(title: String, why: String) {
    Text(title, style = NoopType.headline, color = Palette.textPrimary, maxLines = 1)
    Spacer(Modifier.height(3.dp))
    Text(why, style = NoopType.caption, color = Palette.textSecondary, maxLines = 2)
}

// MARK: - The day

/** A day with nothing recorded says so and offers the way back. */
@Composable
internal fun EmptyDayCard(onToday: () -> Unit) {
    NoopCard {
        Column(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(TuupIcons.Strap, null, tint = Palette.textTertiary, modifier = Modifier.size(28.dp))
            Spacer(Modifier.height(12.dp))
            Text(uiString(R.string.tuup_empty_day), style = NoopType.headline, color = Palette.textPrimary, textAlign = TextAlign.Center)
            Spacer(Modifier.height(4.dp))
            Text(uiString(R.string.tuup_empty_day_why), style = NoopType.subhead, color = Palette.textSecondary, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            Text(
                uiString(R.string.tuup_back_today), style = NoopType.headline, color = Palette.surfaceBase,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(Palette.chargeColor)
                    .clickable(role = Role.Button, onClick = onToday).padding(horizontal = 22.dp, vertical = 11.dp),
            )
        }
    }
}

@Composable
internal fun MyDayCard(
    heart: DayHeart,
    asleepMin: Double?,
    dayStart: Long,
    isToday: Boolean,
    effortScale: EffortScale,
    onOpenSleep: () -> Unit,
    onOpenWorkout: (WorkoutRow) -> Unit,
    onOpenNap: (SleepSession) -> Unit = {},
    /** A stretch the app could not tell apart from resting awake. */
    doubt: NapCandidate? = null,
    onAnswerNap: (NapCandidate, Boolean) -> Unit = { _, _ -> },
) {
    val now = System.currentTimeMillis() / 1000
    val scrub = rememberDayScrub(dayStart, if (isToday) now else dayStart + 86_399)
    val picked = scrub.at
    val workouts = heart.workouts.filter { it.endTs >= dayStart && it.startTs < dayStart + 86_400 }.sortedBy { it.startTs }
    NoopCard(Modifier.dayScrub(scrub, dayStart, inset = Metrics.cardPadding)) {
        Column(Modifier.fillMaxWidth()) {
            CardHead(uiString(R.string.tuup_my_day)) {
                Spacer(Modifier.height(26.dp))   // the reading is taller than the clock; the card must not jump
                if (picked != null) MomentReading(picked, heart, workouts) else if (isToday) Note(clockOf(now))
            }
            Spacer(Modifier.height(10.dp))
            DayLine(
                dayStart,
                (listOfNotNull(heart.sleep) + heart.naps).map { DayBlock(it.effectiveStartTs, it.endTs, Palette.restColor) } +
                    workouts.map { DayBlock(it.startTs, it.endTs, Palette.effortColor) },
                now.takeIf { isToday },
                picked = picked,
                under = heartBlocks(heart.buckets.map { it.bucket }.filter { it >= dayStart }, Palette.textPrimary.copy(alpha = 0.26f), Palette.metricCyan.copy(alpha = 0.38f)),
            )
            DayHours(Modifier.padding(top = 2.dp))
            if (heart.sleep != null || workouts.isNotEmpty() || heart.naps.isNotEmpty() || doubt != null) Spacer(Modifier.height(10.dp))
            heart.sleep?.let {
                val awake = awakeMinutes(it.startTs, it.endTs, asleepMin)
                EventRow(
                    Icons.Outlined.Bedtime, spanText(asleepMin ?: ((it.endTs - it.startTs) / 60.0)), Palette.restColor,
                    uiString(R.string.nav_sleep), "${clockOf(it.startTs)} \u2013 ${clockOf(it.endTs)}", onOpenSleep,
                    under = awake?.let { m -> uiString(R.string.tuup_awake_min, spanShort(m)) },
                )
            }
            // In the order they happened, whatever they are.
            val order = (workouts.map { it.startTs } + heart.naps.map { it.effectiveStartTs }).distinct().sorted()
            order.forEach { at ->
                workouts.filter { it.startTs == at }.forEach { WorkoutEventRow(it, effortScale) { onOpenWorkout(it) } }
                heart.naps.filter { it.effectiveStartTs == at }.forEach { NapEventRow(it) { onOpenNap(it) } }
            }
            doubt?.let { NapQuestion(it) { yes -> onAnswerNap(it, yes) } }
        }
    }
}

/** The part of the day with heart rate, and in the estimate's blue the silences joined between readings. */
internal fun heartBlocks(times: List<Long>, measured: Color, estimated: Color): List<DayBlock> {
    val out = ArrayList<DayBlock>()
    for (i in times.indices) {
        val from = times[i]
        val to = from + HR_CARD_BUCKET_SECONDS
        val last = out.lastOrNull()
        if (last == null) out += DayBlock(from, to, measured)
        else if (hasHeartGap(listOf(times[i - 1], from))) {
            out += DayBlock(last.endSec, from, estimated)
            out += DayBlock(from, to, measured)
        } else out[out.lastIndex] = last.copy(endSec = to)
    }
    return out
}

/** What was going on at the moment under the finger: the time, the heart, and sleep or a workout by color. */
@Composable
private fun RowScope.MomentReading(at: Long, heart: DayHeart, workouts: List<WorkoutRow>) {
    val asleep = heart.sleep?.let { at in it.startTs..it.endTs } == true
    val napping = heart.naps.any { at in it.effectiveStartTs..it.endTs }
    val training = workouts.any { at in it.startTs..it.endTs }
    val bpm = heartAt(heart.buckets, at)
    if (asleep || napping || training) {
        Icon(
            if (training) sportIcon(workouts.first { at in it.startTs..it.endTs }.sport) else if (napping) TuupIcons.Nap else Icons.Outlined.Bedtime, null,
            tint = if (training) Palette.effortColor else Palette.restColor, modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(8.dp))
    }
    Note(clockOf(at))
    Spacer(Modifier.width(10.dp))
    if (bpm == null) Note(uiString(R.string.tuup_no_reading), color = Palette.textTertiary)
    else {
        Icon(Icons.Filled.Favorite, null, tint = if (bpm.estimated) Palette.metricCyan else Palette.metricRose, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(5.dp))
        ValueUnit((if (bpm.estimated) "\u2248" else "") + "${bpm.bpm.roundToInt()}", "bpm")
    }
}

@Composable
private fun WorkoutEventRow(w: WorkoutRow, scale: EffortScale, onClick: () -> Unit) {
    val minutes = (((w.durationS ?: (w.endTs - w.startTs).toDouble())) / 60).roundToInt()
    val km = w.distanceM?.takeIf { it >= 100 }?.let { " \u00b7 " + String.format(Locale.getDefault(), "%.1f km", it / 1000) } ?: ""
    EventRow(
        sportIcon(w.sport), w.strain?.let { UnitFormatter.effortDisplay(it, scale) } ?: "\u2013", Palette.effortColor,
        WorkoutEditing.displaySport(w.sport), "${clockOf(w.startTs)} \u00b7 $minutes min$km", onClick,
    )
}

/** Heart through the day with its low, mean and high. A tap opens the full chart. */
@Composable
internal fun HeartCard(heart: DayHeart, dayStart: Long, isToday: Boolean, title: String, live: Int?, showMax: Boolean, onClick: (() -> Unit)?) {
    val rows = heart.buckets.filter { it.bucket >= dayStart }
    val tint = Palette.metricRose
    val scrub = rememberDayScrub(dayStart, if (isToday) System.currentTimeMillis() / 1000 else dayStart + 86_399)
    val picked = scrub.at
    TapCard(onClick) {
        val last = live ?: rows.lastOrNull()?.avgBpm?.roundToInt()
        CardHead(title, Icons.Filled.Favorite, tint) {
            if (picked != null) MomentReading(picked, heart, emptyList())
            else if (showMax) rows.maxOfOrNull { it.maxBpm }?.let { ValueUnit("${it.roundToInt()}", uiString(R.string.tuup_max)) }
            else if (last != null) ValueUnit("$last", "bpm", 21f)
        }
        Spacer(Modifier.height(12.dp))
        if (rows.size < 2) {
            Box(Modifier.fillMaxWidth().height(76.dp), contentAlignment = Alignment.Center) { Note(uiString(if (isToday) R.string.tuup_heart_waiting else R.string.tuup_no_reading)) }
        } else {
            DayHeartChart(rows.map { it.bucket to it.avgBpm }, dayStart, tint, live = isToday, modifier = Modifier.dayScrub(scrub, dayStart, taps = false), picked = picked?.let { it to heartAt(rows, it) })
        }
        DayHours(Modifier.padding(top = 7.dp))
        if (hasHeartGap(rows.map { it.bucket })) {
            Spacer(Modifier.height(8.dp))
            Legend(uiString(R.string.tuup_estimate), Palette.metricCyan, start = 0.dp)
        }
        if (!showMax && rows.size >= 2) {
            Spacer(Modifier.height(12.dp))
            RowLine()
            Row(Modifier.fillMaxWidth().padding(top = 11.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Stat(uiString(R.string.tuup_min), rows.minOf { it.minBpm }.roundToInt())
                Stat(uiString(R.string.tuup_avg), rows.map { it.avgBpm }.average().roundToInt())
                Stat(uiString(R.string.tuup_max), rows.maxOf { it.maxBpm }.roundToInt())
            }
        }
    }
}

@Composable
private fun Stat(name: String, value: Int) {
    Row {
        Text("$name ", style = NoopType.subhead, color = Palette.textSecondary, modifier = Modifier.alignByBaseline())
        Text("$value", style = NoopType.number(15.5f), color = Palette.textPrimary, modifier = Modifier.alignByBaseline())
    }
}

// MARK: - The week

@Composable
internal fun WeekCard(days: List<DailyMetric>, restByDay: Map<String, Double>, effortToday: Double?, selectedDay: LocalDate) {
    val byDay = days.associateBy { it.day }
    NoopCard {
        Column(Modifier.fillMaxWidth()) {
            CardHead(uiString(R.string.tuup_week)) {
                Legend(uiString(R.string.today_metric_charge), Palette.chargeColor)
                Legend(uiString(R.string.today_metric_effort), Palette.effortColor)
                Legend(uiString(R.string.today_metric_rest), Palette.restColor)
            }
            Spacer(Modifier.height(16.dp))
            WeekTriples(weekEnding(selectedDay).map { d ->
                val m = byDay[d.toString()]
                val today = d == selectedDay
                WeekTriple(
                    dayLetter(d),
                    listOf(
                        m?.recovery to Palette.chargeColor,
                        (if (today) effortToday ?: m?.strain else m?.strain) to Palette.effortColor,
                        restByDay[d.toString()] to Palette.restColor,
                    ),
                    today,
                )
            })
        }
    }
}

@Composable
internal fun Legend(name: String, color: Color, start: Dp = 9.dp) {
    Row(Modifier.padding(start = start), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(5.dp))
        Text(name, style = NoopType.caption.copy(fontSize = NoopType.caption.fontSize * 0.92f), color = Palette.textSecondary, maxLines = 1)
    }
}

// MARK: - Score pages

/** A page that covers Today and closes with back. */
@Composable
internal fun ScorePage(title: String, day: LocalDate, onClose: () -> Unit, onInfo: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onClose)
    Column(
        Modifier.fillMaxSize().background(Palette.surfaceBase).verticalScroll(rememberScrollState())
            .padding(horizontal = Metrics.screenPadding).padding(top = 10.dp, bottom = 28.dp + BottomBarStyleStore.barHeightForContent()),
        verticalArrangement = Arrangement.spacedBy(Metrics.gap),
    ) {
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) { BackButton(onClose) }
            Text(title, style = NoopType.headline.copy(fontSize = NoopType.headline.fontSize * 1.08f), color = Palette.textPrimary, maxLines = 1)
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                Note(dayName(day))
                Box(Modifier.size(36.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onInfo), contentAlignment = Alignment.CenterEnd) {
                    Icon(Icons.Outlined.Info, uiString(R.string.apple_more_info), tint = Palette.textSecondary, modifier = Modifier.size(19.dp))
                }
            }
        }
        content()
    }
}

@Composable
private fun BigGauge(value: String?, fraction: Double, color: Color, line: String, target: ClosedFloatingPointRange<Float>? = null) {
    Box(Modifier.fillMaxWidth().height(224.dp), contentAlignment = Alignment.TopCenter) {
        ArcGauge(fraction, color, Modifier.size(252.dp), stroke = 17.dp, ticks = true, target = target) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val n = value?.toDoubleOrNull()
                if (n != null && n % 1.0 == 0.0) CountUpText(n, { it.roundToInt().toString() }, style = NoopType.number(54f), color = Palette.textPrimary)
                else Text(value ?: "\u2013", style = NoopType.number(54f), color = Palette.textPrimary)
                Text(line, style = NoopType.subhead.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = color, maxLines = 2, textAlign = TextAlign.Center, modifier = Modifier.width(170.dp))
            }
        }
    }
}

/** One vital against the last thirty days: the pale band is the usual spread, the dot is this night. */
private data class UsualRow(val icon: ImageVector, val name: String, val value: String, val unit: String, val series: List<Double>, val higherIsBetter: Boolean?, val key: String)

@Composable
private fun UsualRowView(r: UsualRow, onClick: () -> Unit) {
    val past = r.series.dropLast(1)
    val mean = past.average()
    val sd = if (past.size < 4) 0.0 else sqrt(past.sumOf { (it - mean) * (it - mean) } / past.size)
    val z = if (sd > 0) ((r.series.last() - mean) / sd).coerceIn(-3.0, 3.0) else 0.0
    val trend = if (past.size < 4) null else if (z > 0.35) Trend.UP else if (z < -0.35) Trend.DOWN else Trend.FLAT
    val color = when {
        trend == null || trend == Trend.FLAT || r.higherIsBetter == null -> Palette.textSecondary
        (trend == Trend.UP) == r.higherIsBetter -> Palette.chargeColor
        else -> Palette.statusWarning
    }
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).height(50.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(r.icon, null, tint = Palette.textSecondary, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(11.dp))
        Text(r.name, style = NoopType.body, color = Palette.textPrimary, maxLines = 1, modifier = Modifier.weight(1f))
        if (past.size >= 4) RangeBar((0.5 + z / 6).toFloat(), 0.33f..0.67f, color, Modifier.width(82.dp))
        Box(Modifier.width(92.dp), contentAlignment = Alignment.CenterEnd) { ValueUnit(r.value, r.unit) }
        Spacer(Modifier.width(10.dp))
        Box(Modifier.width(12.dp)) { TrendGlyph(trend, color) }
    }
}

@Composable
internal fun RecoveryPage(
    day: LocalDate,
    score: Double?,
    empty: String,
    row: DailyMetric?,
    days: List<DailyMetric>,
    restByDay: Map<String, Double>,
    why: ScoreReasons.Recovery?,
    /** Nights measured so far while the usual is still being learned, else null. */
    learning: Int?,
    onOpenMetric: (String) -> Unit,
    onInfo: () -> Unit,
    onClose: () -> Unit,
    more: @Composable ColumnScope.() -> Unit,
) = ScorePage(uiString(R.string.today_metric_charge), day, onClose, onInfo) {
    BigGauge(
        score?.roundToInt()?.toString(), (score ?: 0.0) / 100, if (score == null) Palette.textSecondary else Palette.recoveryColor(score),
        if (score == null) empty else uiString(if (score >= 67) R.string.tuup_ready else if (score >= 34) R.string.tuup_steady else R.string.tuup_rest_today),
    )
    val from = day.minusDays(29).toString()
    val past = days.filter { it.day >= from && it.day <= (row?.day ?: day.toString()) }
    fun series(pick: (DailyMetric) -> Double?) = past.mapNotNull(pick)
    fun one(v: Double?) = v?.let { String.format(Locale.getDefault(), "%.1f", it) }
    val hrv = series { it.avgHrv }
    val rhr = series { it.restingHr?.toDouble() }
    val resp = series { it.respRateBpm }
    val skin = series { it.skinTempDevC?.takeIf { v -> !VitalBands.isAbsoluteSkinTemp(v) } }
    val rest = past.mapNotNull { restByDay[it.day] }
    val rows = listOfNotNull(
        row?.avgHrv?.let { UsualRow(Icons.Outlined.MonitorHeart, uiString(R.string.tuup_hrv), "${it.roundToInt()}", "ms", hrv, true, "hrv") },
        row?.restingHr?.let { UsualRow(Icons.Filled.Favorite, uiString(R.string.tuup_resting), "$it", "bpm", rhr, false, "rhr") },
        row?.respRateBpm?.let { UsualRow(TuupIcons.Breath, uiString(R.string.today_metric_respiratory), one(it)!!, "rpm", resp, null, "resp") },
        row?.let { restByDay[it.day] }?.let { UsualRow(Icons.Outlined.Bedtime, uiString(R.string.nav_sleep), "${it.roundToInt()}", "%", rest, true, "rest") },
        row?.skinTempDevC?.takeIf { !VitalBands.isAbsoluteSkinTemp(it) }?.let { UsualRow(TuupIcons.Thermo, uiString(R.string.tuup_skin), String.format(Locale.getDefault(), "%+.1f", it), "\u00b0C", skin, null, "skin") },
    )
    if (learning != null && score == null) LearningCard(learning)
    // The reasons already carry every row's figure and its points; without them the rows stand alone.
    if (why != null) {
        val never = neverMeasured(days)
        RecoveryWhyCard(why, buildSet { if ("resp" in never) add(ScoreReasons.RecoveryInput.BREATH); if ("skin" in never) add(ScoreReasons.RecoveryInput.SKIN) }, onOpenMetric)
    } else if (rows.isNotEmpty()) NoopCard {
        Column {
            if (learning != null && score == null) CardHead(uiString(R.string.tuup_wy_tonight))
            rows.forEachIndexed { i, r ->
                if (i > 0) RowLine()
                UsualRowView(r) { onOpenMetric(r.key) }
            }
        }
    }
    ScoreWeek(day, { d -> days.firstOrNull { it.day == d }?.recovery }, { "${it.roundToInt()}" }, { Palette.recoveryColor(it) }, 100.0) { onOpenMetric(HERO_CHARGE_METRIC_KEY) }
    if (hrv.size >= 4) TapCard({ onOpenMetric("hrv") }) {
        CardHead(uiString(R.string.tuup_hrv), Icons.Outlined.MonitorHeart) { ValueUnit("${hrv.last().roundToInt()}", "ms", 21f) }
        MiniLine(hrv.takeLast(14), Palette.chargeColor, Modifier.fillMaxWidth().padding(top = 12.dp).height(56.dp))
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Note(uiString(R.string.tuup_days_ago, minOf(hrv.size, 14)))
            Note(uiString(R.string.today_day_today))
        }
    }
    if (why == null) more()
}

@Composable
internal fun ScoreWeek(
    day: LocalDate,
    pick: (String) -> Double?,
    text: (Double) -> String,
    color: @Composable (Double) -> Color,
    max: Double?,
    onClick: (() -> Unit)?,
) {
    val week = weekEnding(day)
    val values = week.map { pick(it.toString()) }
    val known = values.filterNotNull()
    TapCard(onClick) {
        CardHead(uiString(R.string.tuup_week)) { if (known.isNotEmpty()) Note(uiString(R.string.tuup_average_value, text(known.average()))) }
        Spacer(Modifier.height(14.dp))
        WeekColumns(week.mapIndexed { i, d -> WeekBar(dayLetter(d), values[i], values[i]?.let(text), color(values[i] ?: 0.0), d == day) }, max = max)
    }
}

@Composable
internal fun EffortPage(
    vm: AppViewModel,
    zoneSet: HrZoneSet,
    day: LocalDate,
    effort: Double?,
    recovery: Double?,
    scale: EffortScale,
    heart: DayHeart,
    dayStart: Long,
    isToday: Boolean,
    days: List<DailyMetric>,
    onOpenWorkout: (WorkoutRow) -> Unit,
    onOpenHeart: () -> Unit,
    onOpenMetric: (String) -> Unit,
    onInfo: () -> Unit,
    onClose: () -> Unit,
) = ScorePage(uiString(R.string.today_metric_effort), day, onClose, onInfo) {
    val outOf = if (scale == EffortScale.WHOOP) 21.0 else 100.0
    val shown = effort?.let { UnitFormatter.effortValue(it, scale) }
    val target = optimalFractionRange(recovery)
    val goal = target?.let { it.start * outOf }
    fun number(v: Double) = if (scale == EffortScale.WHOOP) String.format(Locale.getDefault(), "%.1f", v) else "${v.roundToInt()}"
    BigGauge(
        shown?.let { number(it) }, (shown ?: 0.0) / outOf, Palette.effortColor,
        when {
            shown == null -> uiString(if (isToday) R.string.tuup_waiting else R.string.tuup_no_reading)
            goal == null || !isToday -> uiString(R.string.tuup_out_of, outOf.toInt())
            shown < goal -> uiString(R.string.tuup_to_target, number(goal - shown))
            else -> uiString(R.string.tuup_target_met)
        },
        target,
    )
    val workouts = heart.workouts.filter { it.endTs >= dayStart && it.startTs < dayStart + 86_400 }.sortedByDescending { it.startTs }
    var zones by remember(day) { mutableStateOf<List<Double>?>(null) }
    // The split goes with the workouts it was made for, so a list that changes meanwhile never mislabels it.
    var why by remember(day) { mutableStateOf<Pair<ScoreReasons.Load, List<WorkoutRow>>?>(null) }
    val context = LocalContext.current
    LaunchedEffect(day, heart.buckets.size, effort, workouts, zoneSet) {
        withContext(Dispatchers.Default) {
            runCatching {
                val samples = vm.repo.hrSamplesUnion(vm.activeStrapId, dayStart, dayStart + 86_399, limit = 100_000)
                val profile = ProfileStore.from(context)
                val reasons = effort?.let {
                    ScoreReasons.effort(
                        shown = it, hr = samples, dayStart = dayStart,
                        maxHR = profile.hrMaxOverride.takeIf { hr -> hr > 0 }?.toDouble() ?: if (profile.age > 0) StrainScorer.tanakaHRmax(profile.age.toDouble()) else null,
                        restingHR = days.lastOrNull { d -> d.day == day.toString() }?.restingHr?.toDouble() ?: StrainScorer.defaultRestingHR,
                        method = NoopPrefs.effortMethod(context), sex = profile.sex,
                        spans = workouts.map { w -> ScoreReasons.Span(w.startTs, w.endTs) }, zones = zoneSet,
                    )
                }
                HrZones.timeInZone(samples, zoneSet).seconds.map { it / 60.0 } to reasons
            }.getOrNull()
        }?.let { (minutes, reasons) ->
            zones = minutes
            why = reasons?.let { it to workouts }
        }
    }
    if (shown != null) why?.let { (load, of) -> EffortWhyCard(load, of, shown, if (scale == EffortScale.WHOOP) 0.1 else 1.0, ::number, onOpenWorkout) }
    HeartCard(heart, dayStart, isToday, uiString(R.string.tuup_heart_day), null, showMax = true, onClick = onOpenHeart)
    if (why == null) zones?.takeIf { z -> z.any { it > 0 } }?.let { z ->
        NoopCard {
            Column {
                CardHead(uiString(R.string.tuup_zones)) { Note(zoneClock(z.sum())) }
                Spacer(Modifier.height(14.dp))
                ZoneBars(z)
            }
        }
    }
    if (why == null && workouts.isNotEmpty()) NoopCard { Column { workouts.forEach { w -> WorkoutEventRow(w, scale) { onOpenWorkout(w) } } } }
    ScoreWeek(
        day,
        { d -> (if (d == day.toString()) effort else days.firstOrNull { it.day == d }?.strain)?.let { UnitFormatter.effortValue(it, scale) } },
        { number(it) }, { Palette.effortColor }, null,
    ) { onOpenMetric(HERO_EFFORT_METRIC_KEY) }
}
