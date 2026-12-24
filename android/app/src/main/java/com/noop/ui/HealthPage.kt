package com.noop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Air
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.noop.R
import com.noop.analytics.Baselines
import com.noop.analytics.HealthSigns.Cause
import com.noop.analytics.HealthSigns.Level
import com.noop.analytics.HealthSigns.Reading
import com.noop.analytics.HealthSigns.Sign
import com.noop.analytics.HealthSigns.Why
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

// The four signs of the night: the summary, a card with its bar for each, and the page behind each card. What
// is good or not comes from HealthSigns; these pieces put it into words and draw it.

private class SignText(val name: Int, val icon: ImageVector, val hint: Int, val what: Int, val ifOff: Int)

private fun textOf(s: Sign) = when (s) {
    Sign.HRV -> SignText(R.string.tuup_hrv, Icons.Outlined.MonitorHeart, R.string.tuup_hs_h_high, R.string.tuup_hs_what_hrv, R.string.tuup_hs_if_hrv)
    Sign.RESTING -> SignText(R.string.tuup_resting, Icons.Outlined.FavoriteBorder, R.string.tuup_hs_h_low, R.string.tuup_hs_what_rhr, R.string.tuup_hs_if_rhr)
    Sign.BREATH -> SignText(R.string.today_metric_respiratory, Icons.Outlined.Air, R.string.tuup_hs_h_mid, R.string.tuup_hs_what_resp, R.string.tuup_hs_if_resp)
    Sign.SKIN -> SignText(R.string.tuup_skin, TuupIcons.Thermo, R.string.tuup_hs_h_mid, R.string.tuup_hs_what_skin, R.string.tuup_hs_if_skin)
}

internal fun signName(s: Sign): String = uiString(textOf(s).name)

private fun unit(s: Sign, fahrenheit: Boolean) = when (s) {
    Sign.HRV -> "ms"
    Sign.RESTING -> "bpm"
    Sign.BREATH -> uiString(R.string.tuup_hs_per_min)
    Sign.SKIN -> if (fahrenheit) "\u00b0F" else "\u00b0C"
}

/** [plain] is a temperature itself; without it a skin figure is a difference and carries its sign. */
private fun figure(s: Sign, v: Double, fahrenheit: Boolean, plain: Boolean = false): String = when (s) {
    Sign.HRV, Sign.RESTING -> "${v.roundToInt()}"
    Sign.BREATH -> oneDecimal(v)
    Sign.SKIN -> {
        val shown = if (!fahrenheit) v else if (plain) v * 9 / 5 + 32 else v * 9 / 5
        if (plain) oneDecimal(shown) else if (abs(shown) < 0.05) oneDecimal(0.0) else (if (shown > 0) "+" else "\u2212") + oneDecimal(abs(shown))
    }
}

private fun figure(r: Reading, f: Boolean) = figure(r.sign, r.value, f, plain = r.level == null && r.value >= 20)

@Composable
internal fun levelColor(l: Level?): Color = when (l) {
    Level.NORMAL -> Palette.chargeColor
    Level.WATCH -> Palette.statusWarning
    Level.FAR -> Palette.statusCritical
    null -> Palette.textTertiary
}

private fun levelWord(l: Level) = uiString(when (l) { Level.NORMAL -> R.string.tuup_hs_ok; Level.WATCH -> R.string.tuup_hs_watch; Level.FAR -> R.string.tuup_hs_far })

/** Why it is where it is, in the few words that fit beside the number. */
private fun short(r: Reading): String {
    val usual = r.usual ?: return ""
    val by = abs(r.value - usual)
    val size = figure(r.sign, by, false).removePrefix("+")
    val good = r.level == Level.NORMAL
    return when (r.sign) {
        Sign.HRV -> if (by < 0.5) uiString(R.string.tuup_hs_same) else if (!r.above) uiString(R.string.tuup_hs_below, size) else uiString(R.string.tuup_hs_rested, size)
        Sign.RESTING -> if (by < 0.5) uiString(R.string.tuup_hs_same) else if (r.above) uiString(R.string.tuup_hs_above, size) else uiString(R.string.tuup_hs_calm, size)
        Sign.BREATH -> if (good) uiString(R.string.tuup_hs_like) else uiString(if (r.above) R.string.tuup_hs_above else R.string.tuup_hs_below, size)
        Sign.SKIN -> uiString(if (good) R.string.tuup_hs_small else if (r.above) R.string.tuup_hs_warmer else R.string.tuup_hs_cooler)
    }
}

private fun full(r: Reading): String {
    val good = r.level == Level.NORMAL
    val moved = abs(r.value - (r.usual ?: r.value)) >= 0.5
    return uiString(
        when (r.sign) {
            Sign.HRV -> if (!good) R.string.tuup_hs_hrv_bad else if (r.above && moved) R.string.tuup_hs_hrv_up else R.string.tuup_hs_hrv_ok
            Sign.RESTING -> if (!good) R.string.tuup_hs_rhr_bad else if (!r.above && moved) R.string.tuup_hs_rhr_down else R.string.tuup_hs_rhr_ok
            Sign.BREATH -> if (good) R.string.tuup_hs_resp_ok else R.string.tuup_hs_resp_bad
            Sign.SKIN -> if (good) R.string.tuup_hs_skin_ok else R.string.tuup_hs_skin_bad
        },
    )
}

private fun limitText(r: Reading, f: Boolean): String {
    fun v(x: Double) = figure(r.sign, x, f)
    return if (r.low != null && r.high != null) uiString(R.string.tuup_hs_if_both, v(r.low), v(r.high))
    else if (r.low != null) uiString(R.string.tuup_hs_if_low, v(r.low)) else uiString(R.string.tuup_hs_if_high, v(r.high ?: r.value))
}

@Composable
private fun SignBar(r: Reading, f: Boolean, big: Boolean = false) {
    val good = Zone(0f, levelColor(Level.NORMAL))
    val watch = Zone(0.125f, levelColor(Level.WATCH))
    val far = Zone(0.125f, levelColor(Level.FAR))
    val zones = when (r.sign) {
        Sign.HRV -> listOf(far, watch, good.copy(share = 0.75f))
        Sign.RESTING -> listOf(good.copy(share = 0.75f), watch, far)
        else -> listOf(far, watch, good.copy(share = 0.5f), watch, far)
    }
    ZoneBar(
        zones, r.at.takeIf { r.level != null },
        listOfNotNull(r.low?.let { ZoneMark(0.25f, figure(r.sign, it, f)) }, r.high?.let { ZoneMark(0.75f, figure(r.sign, it, f)) }),
        uiString(textOf(r.sign).hint), thick = if (big) 14.dp else 10.dp,
    )
}

private fun spoken(r: Reading, f: Boolean): String = listOfNotNull(
    signName(r.sign), "${figure(r, f)} ${unit(r.sign, f)}",
    r.level?.let { levelWord(it) } ?: uiString(R.string.tuup_hs_learn), short(r).ifEmpty { null }, r.level?.let { limitText(r, f) },
).joinToString(". ")

@Composable
private fun SignHead(s: Sign, trailing: @Composable RowScope.() -> Unit) = CardHead(signName(s), textOf(s).icon, Palette.textPrimary, trailing)

/** [today] is the night the page is about; a sign that comes from an older night says which. */
@Composable
internal fun SignCard(r: Reading, today: String, fahrenheit: Boolean, onClick: () -> Unit) {
    TapCard(onClick, Modifier.semantics(mergeDescendants = true) { contentDescription = spoken(r, fahrenheit) }) {
        Column(Modifier.clearAndSetSemantics {}, verticalArrangement = Arrangement.spacedBy(9.dp)) {
            SignHead(r.sign) {
                if (r.level != null) ZoneWord(levelWord(r.level), levelColor(r.level), r.level == Level.NORMAL)
                else Note(uiString(R.string.tuup_hs_learn_x, r.nights.coerceAtMost(Baselines.minNightsTrust - 1), Baselines.minNightsTrust))
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ValueUnit(figure(r, fahrenheit), unit(r.sign, fahrenheit), 27f)
                Text(
                    if (r.day != today) uiString(R.string.tuup_hs_from, dayName(LocalDate.parse(r.day))) else short(r),
                    style = NoopType.subhead, color = Palette.textSecondary, textAlign = TextAlign.End, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 12.dp),
                )
            }
            SignBar(r, fahrenheit)
        }
    }
}

@Composable
internal fun SignMissing(s: Sign) = TapCard(null) { SignHead(s) { Note(uiString(R.string.tuup_hs_missing)) } }

@Composable
internal fun HealthSummary(signs: List<Reading>) {
    val judged = signs.filter { it.level != null }
    TapCard(null) {
        if (signs.isEmpty()) {
            Text(uiString(R.string.tuup_hs_wait), style = NoopType.headline, color = Palette.textPrimary)
            Spacer(Modifier.height(4.dp))
            Note(uiString(R.string.tuup_hs_wait_n))
        } else if (judged.isEmpty()) {
            val need = Baselines.minNightsTrust
            val nights = signs.maxOf { it.nights }.coerceAtMost(need - 1)
            CardHead(uiString(R.string.tuup_hs_learn)) { Note(uiString(R.string.tuup_hs_learn_x, nights, need)) }
            Row(Modifier.fillMaxWidth().padding(vertical = 13.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(need) { Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(3.dp)).background(if (it < nights) Palette.textPrimary else Palette.surfaceInset)) }
            }
            Text(uiString(R.string.tuup_hs_learn_n), style = NoopType.subhead, color = Palette.textSecondary)
        } else {
            val off = judged.count { it.level != Level.NORMAL }
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                Text("${judged.size - off}", style = NoopType.number(44f), color = Palette.textPrimary)
                Text(uiString(R.string.tuup_x_of_y, judged.size - off, judged.size).removePrefix("${judged.size - off}"), style = NoopType.title2, color = Palette.textSecondary)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(
                        if (off == 0) uiString(R.string.tuup_hs_all) else if (off == 1) uiString(R.string.tuup_hs_one) else uiString(R.string.tuup_hs_many, off),
                        style = NoopType.headline, color = Palette.textPrimary,
                    )
                    Text(uiString(if (off == 0) R.string.tuup_hs_all_n else if (off == 1) R.string.tuup_hs_one_n else R.string.tuup_hs_many_n), style = NoopType.subhead, color = Palette.textSecondary)
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                signs.forEach { Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(if (it.level == null) Palette.surfaceInset else levelColor(it.level))) }
            }
        }
    }
}

/** What happened that usually moves these signs, on the side that matters: what helped, or what weighed. */
@Composable
internal fun ReasonsCard(all: List<Why>, good: Boolean) {
    val list = all.filter { it.good == good }
    if (list.isEmpty()) return
    val scale = UnitPrefs.effortScale(LocalContext.current)
    TapCard(null) {
        CardHead(uiString(if (good) R.string.tuup_hs_helped else R.string.tuup_hs_hurt))
        Spacer(Modifier.height(4.dp))
        list.forEachIndexed { i, w ->
            if (i > 0) RowLine()
            val (icon, name) = when (w.cause) {
                Cause.SLEEP -> Icons.Outlined.Bedtime to if (good) R.string.tuup_hs_sleep_good else R.string.tuup_hs_sleep_bad
                Cause.EFFORT -> Icons.Outlined.Bolt to if (good) R.string.tuup_hs_effort_good else R.string.tuup_hs_effort_bad
                Cause.ALCOHOL -> Icons.Outlined.WaterDrop to if (good) R.string.tuup_hs_alcohol_good else R.string.tuup_hs_alcohol_bad
                Cause.LATE_MEAL -> Icons.Outlined.Restaurant to R.string.tuup_hs_meal
                Cause.STRESS -> Icons.Outlined.Psychology to R.string.tuup_hs_stress
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = Palette.textSecondary, modifier = Modifier.size(18.dp))
                Text(uiString(name), style = NoopType.body, color = Palette.textPrimary, modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
                val v = w.value
                if (v == null) Note(uiString(R.string.tuup_hs_you_said))
                else Text(if (w.cause == Cause.SLEEP) "${(v.roundToInt()) / 60}h%02d".format(Locale.ROOT, v.roundToInt() % 60) else UnitFormatter.effortDisplay(v, scale), style = NoopType.bodyNumber.copy(fontWeight = FontWeight.SemiBold), color = Palette.textPrimary)
            }
        }
    }
}

@Composable
internal fun DoctorNote() = TapCard(null) { Text(uiString(R.string.tuup_hs_doctor), style = NoopType.subhead, color = Palette.textSecondary) }

/** A line of the list at the end of the page. */
internal class MoreRow(val icon: ImageVector, val name: Int, val value: @Composable () -> Unit = {}, val open: () -> Unit)

@Composable
internal fun MoreList(rows: List<MoreRow>) {
    Text(uiString(R.string.tuup_hs_more), style = NoopType.headline, color = Palette.textPrimary, modifier = Modifier.padding(top = 8.dp))
    NoopCard(padding = 0.dp) { Column {
        rows.forEachIndexed { i, r ->
            if (i > 0) Box(Modifier.padding(horizontal = 16.dp)) { RowLine() }
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = r.open).heightIn(min = 52.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(r.icon, null, tint = Palette.textPrimary, modifier = Modifier.size(20.dp))
                Text(uiString(r.name), style = NoopType.body, color = Palette.textPrimary, modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
                r.value()
                Spacer(Modifier.width(6.dp))
                Chevron()
            }
        }
    } }
}

// MARK: - One sign

@Composable
internal fun SignPage(r: Reading, past: List<Reading>, reasons: List<Why>, fahrenheit: Boolean, onHistory: () -> Unit, onBack: () -> Unit) =
    TrendsPage(signName(r.sign), dayName(LocalDate.parse(r.day)), onBack) {
        val unit = unit(r.sign, fahrenheit)
        TapCard(null) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { ValueUnit(figure(r, fahrenheit), unit, 50f) }
                    if (r.level != null) ZoneWord(levelWord(r.level), levelColor(r.level), r.level == Level.NORMAL)
                    else Note(uiString(R.string.tuup_hs_learn_x, r.nights.coerceAtMost(Baselines.minNightsTrust - 1), Baselines.minNightsTrust))
                }
                Box(Modifier.semantics { contentDescription = spoken(r, fahrenheit) }) { SignBar(r, fahrenheit, big = true) }
                Text(
                    if (r.level == null) uiString(R.string.tuup_hs_learn_n) else full(r),
                    style = NoopType.body, color = Palette.textPrimary,
                )
                if (r.usual != null) {
                    RowLine()
                    Row(Modifier.fillMaxWidth()) {
                        Note(uiString(R.string.tuup_hs_your), Modifier.weight(1f))
                        Text("${figure(r.sign, r.usual, fahrenheit)} $unit", style = NoopType.subhead.copy(fontWeight = FontWeight.SemiBold), color = Palette.textPrimary)
                    }
                }
            }
        }
        if (r.level != null) {
            ReasonsCard(reasons, r.level == Level.NORMAL)
            TapCard(null) {
                CardHead(limitText(r, fahrenheit), Icons.Outlined.WarningAmber, Palette.statusWarning)
                Spacer(Modifier.height(5.dp))
                Text(uiString(textOf(r.sign).ifOff), style = NoopType.subhead, color = Palette.textSecondary)
            }
        }
        if (past.size >= 2) TapCard(onHistory) {
            val judged = past.filter { it.level != null }
            CardHead(uiString(R.string.tuup_hs_nights)) {
                if (judged.isNotEmpty()) Note(uiString(R.string.tuup_hs_nights_ok, judged.count { it.level == Level.NORMAL }, judged.size))
                Chevron()
            }
            NightsChart(past, r)
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Note(dayName(LocalDate.parse(past.first().day)))
                if (r.usual != null) Dotted(Palette.chargeColor.copy(alpha = 0.35f), uiString(R.string.tuup_hs_your), square = true)
                Note(dayName(LocalDate.parse(past.last().day)))
            }
        }
        TapCard(null) {
            CardHead(uiString(R.string.tuup_hs_what))
            Spacer(Modifier.height(5.dp))
            Text(uiString(textOf(r.sign).what), style = NoopType.subhead, color = Palette.textSecondary)
        }
    }

/** A dot for each night in the color it had, over the usual of the newest one. Days without a reading keep their place. */
@Composable
private fun NightsChart(past: List<Reading>, now: Reading) {
    val t = rememberReveal(900)
    val band = Palette.chargeColor.copy(alpha = 0.16f)
    val line = Palette.textTertiary
    val card = Palette.surfaceRaised
    val colors = past.map { levelColor(it.level) }
    Canvas(Modifier.fillMaxWidth().padding(top = 12.dp).height(132.dp).clearAndSetSemantics {}) {
        val all = past.map { it.value } + listOfNotNull(now.low, now.high)
        val span = (all.max() - all.min()).coerceAtLeast(0.4)
        val lo = all.min() - span * 0.15
        val hi = all.max() + span * 0.15
        fun y(v: Double) = (size.height * (1 - (v - lo) / (hi - lo))).toFloat()
        val first = LocalDate.parse(past.first().day).toEpochDay()
        val days = (LocalDate.parse(past.last().day).toEpochDay() - first).coerceAtLeast(1)
        val edge = 8.dp.toPx()
        val pts = past.map { Offset(edge + (size.width - edge * 2) * (LocalDate.parse(it.day).toEpochDay() - first) / days, y(it.value)) }
        if (now.usual != null) {
            val top = now.high?.let { y(it) } ?: 0f
            val bottom = now.low?.let { y(it) } ?: size.height
            drawRoundRect(band, Offset(0f, top), Size(size.width, bottom - top), CornerRadius(8.dp.toPx()))
        }
        drawPath(smoothPath(pts), line, alpha = t, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        pts.forEachIndexed { i, p ->
            val r = (if (i == pts.lastIndex) 6.dp else 3.5.dp).toPx()
            drawCircle(card, r + 1.5.dp.toPx(), p, alpha = t)
            drawCircle(colors[i], r, p, alpha = t)
        }
    }
}
