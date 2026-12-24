package com.noop.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.R
import com.noop.analytics.ActivityCost
import com.noop.analytics.DoseResponseEngine
import com.noop.analytics.DosedBehavior
import com.noop.analytics.ScoreConfidence
import kotlin.math.abs
import kotlin.math.roundToInt

// The pages behind What helps you, each one answering one question.

/** How much one more drink, or a later coffee, weighs the next day. */
@Composable
internal fun DosePart(vm: AppViewModel) {
    val days by vm.recentDays.collectAsStateWithLifecycle()
    val hub = remember { InsightsHubViewModel() }
    val state by hub.state.collectAsStateWithLifecycle()
    LaunchedEffect(days) { hub.load(vm, days) }
    if (!state.loaded) return
    state.doseCards.forEach { DoseCard(it) }
    if (state.doseCards.isEmpty()) SetNote(uiString(R.string.tuup_aj_o_none))
}

@Composable
private fun DoseCard(card: DoseCardData) {
    val drinks = card.behavior == DosedBehavior.ALCOHOL
    val r = card.response
    val each = r.perUnit.roundToInt()
    val variation = card.outcomeName == "HRV"
    var dose by remember(card.id) { mutableStateOf(2) }
    SetCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (drinks) uiString(R.string.tuup_aj_hn_alcohol) else uiString(R.string.tuup_aj_c_title), style = NoopType.headline, color = Palette.textPrimary, modifier = Modifier.weight(1f))
            Text(signed(each, variation), style = NoopType.headline, color = effect(each))
        }
        Text(
            if (drinks) uiString(R.string.tuup_aj_o_each)
            else if (variation) uiString(R.string.tuup_aj_o_later_hrv)
            else uiString(R.string.tuup_aj_o_later),
            style = NoopType.subhead, color = Palette.textSecondary,
        )
        SegmentedPillControl(
            (0..DoseResponseEngine.maxCurveDose).toList(), dose,
            { d ->
                if (drinks) if (d == DoseResponseEngine.maxCurveDose) "$d+" else "$d"
                else when (d) { 0 -> uiString(R.string.tuup_aj_o_am); 1 -> uiString(R.string.tuup_aj_o_noon); 2 -> uiString(R.string.tuup_aj_o_pm); else -> uiString(R.string.tuup_aj_o_eve) }
            },
            { dose = it }, Modifier.fillMaxWidth(), adaptsToAvailableWidth = true,
        )
        // The latest score already carries the usual first drink, so the choice is measured from there.
        card.latestOutcome?.let { latest ->
            val then = (latest + r.delta(1, dose)).coerceIn(0.0, card.outcomeCeiling).roundToInt()
            RowLine()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(uiString(R.string.tuup_aj_o_tomorrow), style = NoopType.body, color = Palette.textPrimary, modifier = Modifier.weight(1f))
                Text(if (variation) "$then ms" else "$then%", style = NoopType.headline, color = Palette.textPrimary)
            }
        }
        Text(
            if (r.priorDominated) uiString(R.string.tuup_aj_o_typical)
            else uiString(R.string.tuup_aj_o_yours),
            style = NoopType.footnote, color = Palette.textSecondary,
        )
    }
}

private fun signed(n: Int, ms: Boolean): String = (if (n > 0) "+$n" else if (n < 0) "\u2212${-n}" else "0") + if (ms) " ms" else ""

private fun effect(n: Int): Color = if (n > 0) Palette.chargeColor else if (n < 0) Palette.metricRose else Palette.textSecondary

/** What each kind of workout costs the next morning. */
@Composable
internal fun CostPart(costs: List<ActivityCost>) {
    SetNote(
        if (costs.isEmpty()) uiString(R.string.tuup_aj_w_none)
        else uiString(R.string.tuup_aj_w_note),
    )
    costs.forEach { c ->
        val points = -c.delta.roundToInt()
        SetCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TileIcon(sportIcon(c.sport), effect(points), size = 30.dp)
                Text(localLiteral(c.sport), style = NoopType.headline, color = Palette.textPrimary, modifier = Modifier.weight(1f))
                Text(signed(points, false), style = NoopType.headline, color = effect(points))
            }
            HabitBar(uiString(R.string.tuup_aj_h_with), c.meanNextMorning, 100.0, effect(points), InsightsOutcome.Recovery)
            HabitBar(uiString(R.string.tuup_aj_h_without), c.baselineMean, 100.0, Palette.textTertiary, InsightsOutcome.Recovery)
            val back = c.daysToBaseline
            Text(
                listOf(
                    if (back == null) uiString(R.string.tuup_aj_w_slow)
                    else if (back <= 1) uiString(R.string.tuup_aj_w_one)
                    else uiString(R.string.tuup_aj_w_back, back),
                    if (c.confidence == ScoreConfidence.SOLID) uiString(R.string.tuup_aj_w_sure, c.n) else uiString(R.string.tuup_aj_w_early, c.n),
                ).joinToString(" "),
                style = NoopType.footnote, color = Palette.textSecondary,
            )
        }
    }
}

/** How closely two measures move together. [r] runs from -1 to 1. */
internal data class Link(@StringRes val title: Int, @StringRes val about: Int, val r: Double, val days: Int)

@Composable
internal fun LinksPart(links: List<Link>) {
    SetNote(
        if (links.isEmpty()) uiString(R.string.tuup_aj_k_none)
        else uiString(R.string.tuup_aj_k_note),
    )
    links.forEach { l ->
        val m = abs(l.r)
        SetCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(uiString(l.title), style = NoopType.headline, color = Palette.textPrimary, modifier = Modifier.weight(1f))
                Note(if (m < 0.1) uiString(R.string.tuup_aj_k_no) else if (m < 0.3) uiString(R.string.tuup_aj_k_little) else if (m < 0.5) uiString(R.string.tuup_aj_k_some) else uiString(R.string.tuup_aj_k_much))
            }
            Box(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape).background(Palette.surfaceInset)) {
                Box(Modifier.fillMaxWidth(m.coerceIn(0.02, 1.0).toFloat()).height(10.dp).clip(CircleShape).background(Palette.chargeColor))
            }
            Text(uiString(l.about) + " " + uiString(R.string.tuup_aj_k_days, l.days), style = NoopType.footnote, color = Palette.textSecondary)
        }
    }
}
