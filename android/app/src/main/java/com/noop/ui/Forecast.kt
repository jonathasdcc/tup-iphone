package com.noop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.R
import com.noop.analytics.Baselines
import com.noop.analytics.RecoveryForecast
import com.noop.analytics.RecoveryForecaster
import com.noop.data.DailyMetric
import com.noop.ui.AppViewModel
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

// Tomorrow's Recovery: the forecast, what moves it, and the last days it starts from.

/** The days with a Recovery the forecast starts from: recent ones only, and none while the
 *  last night measured has no Recovery yet, so an import never stands in for a score still calibrating. */
internal fun forecastBase(days: List<DailyMetric>): List<DailyMetric> {
    val from = Baselines.cutoffKey(days.lastOrNull()?.day ?: return emptyList(), RecoveryForecaster.baselineWindow)
    if (days.lastOrNull { it.avgHrv != null }?.let { it.recovery == null } == true) return emptyList()
    return days.filter { it.recovery != null && it.day >= from }
}

/** The forecast for sleeping [hours] tonight, or null under 5 recent nights with a Recovery. */
internal fun tomorrow(days: List<DailyMetric>, hours: Double, effort: Boolean = true): RecoveryForecast? = RecoveryForecaster.forecast(
    recentCharge = forecastBase(days).mapNotNull { it.recovery },
    recentEffort = days.mapNotNull { it.strain },
    todayEffort = days.lastOrNull()?.takeIf { effort }?.let(LiveEffort::of),
    plannedSleepHours = hours,
)

@Composable
internal fun ForecastScreen(vm: AppViewModel, onBack: () -> Unit) {
    val days by vm.recentDays.collectAsStateWithLifecycle()
    val baselines by vm.chargeBaselines.collectAsStateWithLifecycle()
    var hours by remember { mutableStateOf(7) }
    val now = remember(days, hours) { tomorrow(days, hours.toDouble()) }
    var guide by remember { mutableStateOf(false) }
    if (guide) FullPage({ guide = false }) { ScoringGuideScreen(onClose = { guide = false }) }
    SkyPage(uiString(R.string.tuup_aj_tomorrow), onBack) {
        if (now == null) {
            SetCard {
                Text(uiString(R.string.tuup_aj_tomorrow_wait), style = NoopType.headline, color = Palette.textPrimary)
                val have = forecastBase(days).size
                val nights = recoveryCalibrationNights(baselines, hasRecovery = have > 0)
                Text(if (nights != null) uiString(R.string.tuup_calibrating, nights, Baselines.minNightsRecovery) else uiString(R.string.tuup_aj_f_have, have), style = NoopType.subhead, color = Palette.textSecondary)
            }
        } else {
            SetCard {
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    GlowRing((now.charge / 100).toFloat(), now.charge, Palette.recoveryColor(now.charge), 156.dp, 15.dp)
                    Text(
                        uiString(R.string.tuup_aj_f_range, now.low.roundToInt(), now.high.roundToInt()),
                        style = NoopType.body, color = Palette.textPrimary, textAlign = TextAlign.Center,
                    )
                }
            }
            SetCard {
                Text(uiString(R.string.tuup_aj_f_if), style = NoopType.headline, color = Palette.textPrimary)
                SegmentedPillControl(listOf(6, 7, 8, 9), hours, { "$it h" }, { hours = it }, Modifier.fillMaxWidth(), adaptsToAvailableWidth = true)
                Text(uiString(R.string.tuup_aj_f_tap), style = NoopType.footnote, color = Palette.textSecondary)
            }
            val effort = (now.charge - (tomorrow(days, hours.toDouble(), effort = false)?.charge ?: now.charge)).roundToInt()
            val sleep = (now.charge - (tomorrow(days, now.needHours)?.charge ?: now.charge)).roundToInt()
            SetGroup(
                R.string.tuup_aj_f_weighs,
                {
                    SetRow(
                        uiString(R.string.tuup_aj_f_effort), if (effort < 0) uiString(R.string.tuup_aj_f_above) else if (effort > 0) uiString(R.string.tuup_aj_f_below) else uiString(R.string.tuup_aj_f_same),
                        value = points(effort), valueColor = pointsColor(effort),
                    )
                },
                { SetRow(uiString(R.string.tuup_aj_f_sleep), uiString(R.string.tuup_aj_f_sleep_n, hours, now.needHours.roundToInt()), value = points(sleep), valueColor = pointsColor(sleep)) },
            )
        }
        val week = remember(days) { forecastBase(days).takeLast(7) }
        if (week.size > 1) SetCard {
            Text(uiString(R.string.tuup_aj_f_week, week.size), style = NoopType.subhead, color = Palette.textSecondary)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                week.forEach { d ->
                    val score = d.recovery ?: return@forEach
                    val day = LocalDate.parse(d.day)
                    val short = day.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault()).trimEnd('.')
                    Column(
                        Modifier.weight(1f).clearAndSetSemantics { contentDescription = "${dayWord(day)}, ${score.roundToInt()}" },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("${score.roundToInt()}", style = NoopType.footnote, color = Palette.textPrimary)
                        Box(Modifier.width(24.dp).height(score.coerceAtLeast(4.0).dp).clip(RoundedCornerShape(7.dp)).background(Palette.recoveryColor(score)))
                        Text(short, style = NoopType.caption, color = Palette.textSecondary, maxLines = 1)
                    }
                }
            }
        }
        SetGroup(null, { SetRow(uiString(R.string.tuup_aj_f_how)) { guide = true } })
    }
}

private fun points(n: Int): String = when {
    n > 0 -> uiString(R.string.tuup_aj_f_up, n)
    n < 0 -> uiString(R.string.tuup_aj_f_down, -n)
    else -> uiString(R.string.tuup_aj_f_none)
}

private fun pointsColor(n: Int): Color = if (n > 0) Palette.chargeColor else if (n < 0) Palette.effortColor else Palette.textSecondary
