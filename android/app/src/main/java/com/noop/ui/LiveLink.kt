package com.noop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.noop.R
import com.noop.ble.LiveState
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

// What the Live screen knows: its minutes of pulse, whether the strap is on its way, and the page of details.

/** [rate] at second [now] added to [pulse]: one reading a second, and nothing older than the chart shows. */
internal fun addPulse(pulse: List<Pair<Long, Int>>, now: Long, rate: Int): List<Pair<Long, Int>> =
    pulse.filter { it.first < now && now - it.first <= LIVE_WINDOW_SECONDS } + (now to rate)

/** Stored readings under the live ones. Where both have a second, the live one stays. */
internal fun mergePulse(stored: List<Pair<Long, Int>>, live: List<Pair<Long, Int>>, now: Long): List<Pair<Long, Int>> =
    (stored + live).toMap().toSortedMap().filterKeys { now - it in 0..LIVE_WINDOW_SECONDS }.toList()

/** The current second, moving only while the app is on screen. */
@Composable
internal fun rememberSecond(): State<Long> {
    val owner = LocalLifecycleOwner.current
    return produceState(System.currentTimeMillis() / 1000, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = System.currentTimeMillis() / 1000
                delay(1000 - System.currentTimeMillis() % 1000)
            }
        }
    }
}

/** How long the app is given to reach the strap by itself before the screen offers a button. */
private const val PATIENCE_MS = 20_000L

/** Whether the strap is still expected to answer without anyone touching anything. */
@Composable
internal fun rememberConnecting(live: LiveState): Boolean {
    val context = LocalContext.current
    var patient by remember { mutableStateOf(!NoopPrefs.strapReleasedByUser(context)) }
    val owner = LocalLifecycleOwner.current
    // Counted afresh every time the app comes back, since the strap is let go while it is away.
    LaunchedEffect(live.connected, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            patient = !NoopPrefs.strapReleasedByUser(context)
            delay(PATIENCE_MS)
            patient = false
        }
    }
    return !live.connected && (live.scanning || patient)
}

/** The link in a word and its colour. */
@Composable
internal fun liveLink(live: LiveState, connecting: Boolean): Pair<String, Color> = when {
    live.connected && live.backfilling -> uiString(R.string.tuup_syncing_now) to Palette.textSecondary
    live.connected && (live.encryptedBond || live.streamingLiveHR) -> uiString(R.string.tuup_connected) to Palette.chargeColor
    live.connected && live.bonded -> uiString(R.string.tuup_pulse_only) to Palette.statusWarning
    live.connected || connecting -> uiString(R.string.tuup_connecting) to Palette.statusWarning
    else -> uiString(R.string.tuup_disconnected) to Palette.textSecondary
}

/** The figures behind the big number: how the beats vary, and the limits they are read against. */
@Composable
internal fun LiveDetailsScreen(viewModel: AppViewModel, onOpenAlerts: () -> Unit, onBack: () -> Unit) {
    val live by viewModel.live.collectAsStateWithLifecycle()
    val bpm by viewModel.bpm.collectAsStateWithLifecycle()
    val coaching by viewModel.zoneCoaching.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val profile = remember { ProfileStore.from(context.applicationContext) }
    val zones = remember(profile.hrMax, profile.hrZoneThresholds) { profile.hrZoneSet }
    DisposableEffect(Unit) {
        viewModel.requestRealtimeHr()
        onDispose { viewModel.releaseRealtimeHr() }
    }
    val shown = bpm?.takeIf { live.connected }
    val measuring = uiString(R.string.tuup_live_measuring)
    // Beat-to-beat variation only means something at rest, and only from clean beats.
    val variation = when {
        !live.connected -> "\u2013"
        shown != null && zones.zoneNumber(shown.toDouble()) >= 1 -> uiString(R.string.tuup_live_at_rest)
        else -> liveHrv(live.rrRecent)?.toString() ?: measuring
    }
    val top = zones.zones.firstOrNull { it.number == 5 }?.lower?.roundToInt() ?: 0
    ScreenScaffold(title = uiString(R.string.tuup_live_details), leading = { BackButton(onBack) }) {
        NoopCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Metrics.gap)) {
                LiveFigure(uiString(R.string.tuup_hrv), variation, "ms", Modifier.weight(1f), Palette.metricCyan)
                LiveFigure(uiString(R.string.tuup_beat_gap), live.rr.lastOrNull()?.toString() ?: if (live.connected) measuring else "\u2013", "ms", Modifier.weight(1f))
                LiveFigure(uiString(R.string.tuup_of_max), shown?.let { "${it * 100 / profile.hrMax.coerceAtLeast(1)}" } ?: if (live.connected) measuring else "\u2013", "%", Modifier.weight(1f))
            }
        }
        SetGroup(
            null,
            { SetRow(uiString(R.string.tuup_max_pulse), value = "${profile.hrMax} bpm", chevron = false) },
            { SetRow(uiString(R.string.tuup_top_zone), value = "$top ${uiString(R.string.tuup_live_bpm_up)}", chevron = false) },
            { SetRow(uiString(R.string.tuup_live_buzz_zone), value = uiString(if (coaching) R.string.tuup_yes else R.string.tuup_no)) { onOpenAlerts() } },
        )
    }
}
