package com.noop.ui

import com.noop.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.analytics.SpotHrvReading
import com.noop.ble.LiveState
import com.noop.ble.WhoopModel

/**
 * Live — the heart rate now, its last minutes and what they say, with a workout or a still reading one tap
 * away. The figures behind it are on [LiveDetailsScreen], the strap's controls on its own page in Settings.
 * Keeps the strap's real-time stream on while it is open.
 */

@Composable
fun LiveScreen(viewModel: AppViewModel, onManageDevices: () -> Unit = {}, onOpenDetails: () -> Unit = {}, onOpenStrap: () -> Unit = {}) {
    val live by viewModel.live.collectAsStateWithLifecycle()
    // #2075: the console must read out the ACTIVE device, not whichever LiveState field is populated.
    val activeIsWhoop by viewModel.activeIsWhoop.collectAsStateWithLifecycle()
    val ouraBatteryPct by viewModel.ouraBatteryPct.collectAsStateWithLifecycle()
    // #2305: a ring gets its own status line + reconnect in the slots the WHOOP picker / Connect row used
    // to fill regardless of the active device.
    val activeIsOura by viewModel.activeIsOura.collectAsStateWithLifecycle()
    val ringPhase by viewModel.ouraLinkPhase.collectAsStateWithLifecycle()
    val bpm by viewModel.bpm.collectAsStateWithLifecycle()
    val selectedModel by viewModel.selectedModel.collectAsStateWithLifecycle()
    // Active band name (MW-6) — names the band whose live data the console shows; falls back to "WHOOP".
    val activeDeviceName by viewModel.activeDeviceName.collectAsStateWithLifecycle()
    val activeWorkout by viewModel.activeWorkout.collectAsStateWithLifecycle()
    val lastWorkout by viewModel.lastWorkout.collectAsStateWithLifecycle()

    // Exercise-distance preference (#1913). Stored workout data remains SI.
    val context = LocalContext.current
    val unitSystem = UnitPrefs.distanceSystem(context)
    // Effort display scale (#268) — routes the live + saved workout Effort read-outs. Display-only.
    val effortScale = UnitPrefs.effortScale(context)
    // Same day-cycle gate as the liquid Today (LiquidScreenSky.kt): the time-of-day sky settles behind the
    // top content when the user hasn't opted out; otherwise the scaffold paints the plain dark canvas.
    val showDayCycleBackground = remember { NoopPrefs.showDayCycleBackground(context) }
    val skyBehindCards = remember { NoopPrefs.skyBehindCards(context) }

    // The runtime Bluetooth permission gates scanning. If it isn't granted, the Connect button
    // REQUESTS it (rather than silently doing nothing), then connects once allowed. Shared with
    // Settings → Re-scan via rememberRequestScan so no entry point can forget the gate (issue #1).
    val requestConnect = rememberRequestScan { viewModel.connect() }

    // Keep the realtime HR stream on while this screen is visible (ref-counted in the ViewModel, so
    // navigating to Health Monitor — which also wants it — doesn't stop it). Refresh battery on bond.
    DisposableEffect(Unit) {
        viewModel.requestRealtimeHr()
        onDispose { viewModel.releaseRealtimeHr() }
    }
    LaunchedEffect(live.bonded) {
        if (live.bonded) viewModel.getBattery()
    }

    // Gated on the active device actually BEING a WHOOP (#2075). LiveState is one object every live
    // source writes into, so `connected && bonded` stays true for a bonded strap while an Oura ring is
    // the device on screen. That showed the WHOOP pill, the WHOOP charge and WHOOP-only controls under
    // the ring's name, and made the pill's own ring branch unreachable, because this one is tested first.
    val activeConnection = activeIsWhoop && live.connected && live.bonded

    val profile = remember { ProfileStore.from(context.applicationContext) }
    val zoneSet = remember(profile.hrMax, profile.hrZoneThresholds) { profile.hrZoneSet }
    val pulse by viewModel.pulse.collectAsStateWithLifecycle()
    val days by viewModel.recentDays.collectAsStateWithLifecycle()
    val resting = remember(days) { days.lastOrNull { it.restingHr != null }?.restingHr }
    val now by rememberSecond()
    val trace = pulse.filter { now - it.first < LIVE_WINDOW_SECONDS }
    val shownBpm = bpm?.takeIf { live.connected }
    val connecting = rememberConnecting(live)
    val waiting = uiString(
        when {
            live.connected -> R.string.tuup_live_hold_still
            connecting -> R.string.tuup_live_connecting
            else -> R.string.tuup_live_away
        },
    )

    // PERF (#707): the eager ScreenScaffold built (and accessibility-walked) every section up front; on a
    // live-ticking console that long column is what the Compose semantics copy hits each scroll frame.
    // Hoisting these two presentation-only sheet toggles out of the (now-lazy) content lambda — they were
    // shared across sibling sections — and rendering the sheets at body level (an overlay either way, so
    // appearance/behaviour-identical) lets the body migrate to LazyScreenScaffold below. Each former
    // top-level child becomes one `item { }` in the SAME order/spacing, so only on-screen sections compose
    // and semanticize. The live/bpm body reads are intentionally LEFT as-is (this screen's whole purpose is
    // the live readout); see the report note.
    var showSportPicker by remember { mutableStateOf(false) }
    var showHrvSnapshot by remember { mutableStateOf(false) }
    // Live workout mode (#238): the full-screen in-exercise overlay. Normally opened at workout START
    // (StartWorkoutSheet); this lets the Today "workout in progress" indicator re-open it for a session
    // already in flight by consuming the ViewModel's one-shot on appear (iOS parity:
    // LiveView.consumeActiveWorkoutRequest). Closing just hides it; the workout keeps recording.
    var showLiveWorkout by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // consumeActiveWorkoutRequest() returns true exactly once per raise, and only while a workout is
        // active, so a stale flag can never open an empty overlay.
        if (viewModel.consumeActiveWorkoutRequest()) showLiveWorkout = true
    }

    // GPS workout sport picker — the shared sheet (also used on the Workouts screen, #115). Rendered at
    // body level so it floats over Live as an overlay regardless of list position (unchanged behaviour).
    if (showSportPicker) {
        StartWorkoutSheet(vm = viewModel, onDismiss = { showSportPicker = false })
    }

    // Manual HRV snapshot (#127) — a still, seated 60s R-R reading. A plain full-screen Dialog so it floats
    // over Live; gated on a bonded connection (the reading needs the live R-R stream).
    if (showHrvSnapshot) {
        Dialog(
            onDismissRequest = { showHrvSnapshot = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            // Tell the reading where its R-R is coming from so the caveat is honest: a WHOOP 5/MG derives
            // R-R from the optical pulse signal (noisier) while a WHOOP 4 / chest strap is electrical R-R.
            // Driven off the picked strap model.
            val hrvSource = when (selectedModel) {
                WhoopModel.WHOOP5_MG -> SpotHrvReading.Source.OPTICAL_PPG
                WhoopModel.WHOOP4 -> SpotHrvReading.Source.CHEST_STRAP
            }
            HrvSnapshotScreen(
                viewModel = viewModel,
                source = hrvSource,
                onClose = { showHrvSnapshot = false },
            )
        }
    }

    // The full-screen live-workout overlay (#238). A plain full-screen Dialog so it floats over Live, the
    // same idiom WorkoutStartSection uses; opened by the Today indicator's one-shot above (or a future
    // in-screen re-open). Guarded on an active workout so it never shows an empty overlay. Dismiss hides it;
    // End (inside) stops the workout.
    if (showLiveWorkout && activeWorkout != null) {
        Dialog(
            onDismissRequest = { showLiveWorkout = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            LiveWorkoutScreen(vm = viewModel, onClose = { showLiveWorkout = false })
        }
    }

    LazyScreenScaffold(
        title = uiString(R.string.nav_live),
        rowSpacing = Metrics.gap,
        // LIQUID SKY BACKDROP (the pilot pattern — LiquidScreenSky.kt): the time-of-day liquid sky settles
        // behind the header + hero and the cards float over the flat canvas below. Reuses the shared
        // LiquidScreenSky() slot verbatim; when the day-cycle background is off, the scaffold paints the
        // plain surface instead (matching the liquid Today's showDayCycleBackground gate).
        topBackground = screenBackdropSlot(showDayCycleBackground, skyBehindCards),
        // Sky-behind-cards fills the viewport so the transparent cards reveal the sky the whole way
        // down (Today / Trends / Sleep / metric-detail parity - same two prefs, same two behaviours).
        fullBleedBackground = screenBackdropFullBleed(showDayCycleBackground, skyBehindCards),
    ) {

        // The four cards below are always here, each at the height it will keep: a strap that connects fills
        // them in. Whatever only shows at times (a warning, the last workout) goes under them, never between.
        item { LivePulseCard(shownBpm, waiting, zoneSet, trace, now, onOpenDetails) }
        item { LiveDuo(shownBpm, resting, trace, now) }

        // Manual workout — start/stop a session yourself; records HR + strain until you end it.
        item {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        val w = activeWorkout
        if (w != null) {
            var confirmingEnd by remember(w.startMs) { mutableStateOf(false) }
            var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
            LaunchedEffect(w.startMs) {
                while (true) { nowMs = System.currentTimeMillis(); delay(1000) }
            }
            val elapsedS = ActiveWorkoutClock.activeElapsedSeconds(
                startMs = w.startMs, pausedAtMs = w.pausedAtMs,
                pausedDurationMs = w.pausedDurationMs, nowMs = nowMs,
            )
            NoopCard(tint = Palette.effortColor) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(uiString(R.string.l10n_live_screen_w_sport_name_uppercase_e59bc678, w.sport.name.uppercase()), style = NoopType.overline, color = Palette.statusCritical)
                        // A frozen clock alone is ambiguous with a STALLED one, so say which it is. Reuses
                        // the string #1533 already localized rather than minting new copy for a tag.
                        if (w.pausedAtMs != null) {
                            Spacer(Modifier.width(Metrics.space8))
                            Text(uiString(R.string.workout_action_paused), style = NoopType.overline, color = Palette.textSecondary)
                        }
                        Spacer(Modifier.weight(1f))
                        Text(
                            // Shared clock: M:SS up to an hour, H:MM:SS past it (so a long session reads
                            // "1:30:00", not "90:00"), the same format the Today indicator uses.
                            elapsedClock(elapsedS),
                            style = NoopType.number(22f), color = Palette.textPrimary,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(Metrics.gap)) {
                        StatTile(modifier = Modifier.weight(1f), label = uiString(R.string.l10n_live_screen_hr_f187928f), value = bpm?.toString() ?: "—",
                            accent = if (bpm == null) Palette.textPrimary else Palette.metricRose)
                        StatTile(modifier = Modifier.weight(1f), label = uiString(R.string.l10n_live_screen_avg_cdc93143), value = if (w.avgHr > 0) "${w.avgHr}" else "—")
                        StatTile(modifier = Modifier.weight(1f), label = uiString(R.string.l10n_live_screen_peak_c83dbbd3), value = if (w.peakHr > 0) "${w.peakHr}" else "—")
                        StatTile(modifier = Modifier.weight(1f), label = uiString(R.string.l10n_live_screen_effort_8c974bc6), value = UnitFormatter.effortDisplay(w.liveStrain, effortScale),
                            accent = Palette.strainColor(w.liveStrain))
                    }
                    if (w.gpsEnabled) {
                        Row(horizontalArrangement = Arrangement.spacedBy(Metrics.gap)) {
                            StatTile(modifier = Modifier.weight(1f), label = uiString(R.string.l10n_live_screen_distance_42320809), value = liveDistance(w.distanceM, unitSystem))
                            StatTile(modifier = Modifier.weight(1f), label = uiString(R.string.l10n_live_screen_pace_7a9a6226), value = w.paceSecPerKm?.let { livePace(it, unitSystem) } ?: "—")
                        }
                    }
                    // The card used to offer End and nothing else, so the only IRREVERSIBLE control was the
                    // one reachable without opening the live overlay, while Pause — the reversible one —
                    // was not. One toggle: a paused session has exactly one sensible next action.
                    Row(horizontalArrangement = Arrangement.spacedBy(Metrics.gap), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { viewModel.toggleWorkoutPause() },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Text(
                                if (w.pausedAtMs != null) uiString(R.string.workout_action_resume)
                                else uiString(R.string.workout_action_pause),
                                style = NoopType.captionNumber,
                            )
                        }
                        Button(
                            onClick = { confirmingEnd = true },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Palette.statusCritical, contentColor = Palette.surfaceBase,
                            ),
                        ) { Text(uiString(R.string.l10n_live_screen_end_workout_3e8d6238), style = NoopType.captionNumber) }
                    }
                }
            }
            if (confirmingEnd) {
                EndWorkoutConfirmationDialog(
                    onConfirm = {
                        confirmingEnd = false
                        viewModel.endWorkout()
                    },
                    onDismiss = { confirmingEnd = false },
                )
            }
        } else {
            // Start a workout or take a still HRV reading; both need the live link. Without one, and once
            // the app stopped trying by itself, the same row offers the connection instead.
            if (activeIsWhoop && !live.connected && !connecting) {
                NoopButton(uiString(R.string.tuup_connect), fullWidth = true) { requestConnect() }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(Metrics.gap), modifier = Modifier.fillMaxWidth()) {
                    NoopButton(uiString(R.string.l10n_live_screen_start_workout_d0f3f2cd), enabled = activeConnection, modifier = Modifier.weight(1f)) { showSportPicker = true }
                    NoopButton(uiString(R.string.tuup_measure_hrv), kind = NoopButtonKind.Secondary, enabled = activeConnection, modifier = Modifier.weight(1f)) { showHrvSnapshot = true }
                }
            }
        }
        }
        }

        item {
            val (state, tone) = liveLink(live, connecting)
            LiveStrapRow(
                if (activeIsWhoop) uiString(R.string.tuup_strap) else activeDeviceName ?: uiString(R.string.tuup_strap), state, tone,
                LiveConsoleReadout.batteryPercent(activeIsWhoop, live.batteryPct, ouraBatteryPct).takeIf { live.connected || !activeIsWhoop },
                if (activeIsWhoop) onOpenStrap else onManageDevices,
            )
        }

        // A ring has its own phase line and reconnect (#2305).
        if (activeIsOura) {
            item { RingControls(phase = ringPhase, streaming = live.connected && live.streamingLiveHR, onReconnect = { viewModel.reconnectOuraRing() }) }
        }

        // Why there is no link and what to try (permission, Bluetooth off, not found).
        live.statusNote?.takeIf { !live.connected && !connecting }?.let { note ->
            item { Text(note, style = NoopType.footnote, color = Palette.textSecondary, modifier = Modifier.fillMaxWidth()) }
        }

        // Strap wiped its Bluetooth bond (firmware reset / official WHOOP app re-bond): show the forget+
        // re-pair steps in-app instead of looping a dead reconnect — parity with the macOS v1.73 banner.
        live.reconnectGuide?.let { guide ->
            item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Palette.surfaceRaised, RoundedCornerShape(12.dp))
                    .border(1.dp, Palette.statusWarning.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    uiString(R.string.l10n_live_screen_can_t_connect_your_strap_s_cf78be83),
                    style = NoopType.subhead,
                    color = Palette.textPrimary,
                )
                Text(guide, style = NoopType.footnote, color = Palette.textSecondary)
            }
            }
        }

        live.lastSyncError?.takeIf { !live.backfilling }?.let { error ->
            item { Text(error, style = NoopType.footnote, color = Palette.statusWarning, modifier = Modifier.fillMaxWidth()) }
        }

        if (activeWorkout == null) lastWorkout?.let { row ->
            item {
            Column(Modifier.fillMaxWidth()) {
                val mins = ((row.durationS ?: 0.0) / 60).toInt()
                val parts = listOfNotNull(
                    "$mins min",
                    row.distanceM?.let { liveDistance(it, unitSystem) },
                    row.avgHr?.let { "$it bpm" },
                    row.strain?.let { "${uiString(R.string.today_metric_effort)} ${UnitFormatter.effortDisplay(it, effortScale)}" },
                )
                Text(
                    uiString(R.string.live_workout_saved_summary, row.sport, parts.joinToString(" · ")),
                    style = NoopType.footnote, color = Palette.textSecondary,
                )
                row.routePolyline?.let { RouteCanvas(it, modifier = Modifier.padding(top = 8.dp)) }
            }
            }
        }
    }
}

/** A name over its number, the unit small beside it. */
@Composable
internal fun LiveFigure(name: String, value: String, unit: String, modifier: Modifier = Modifier, color: Color = Palette.textPrimary) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(name, style = NoopType.caption, color = Palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        // A word standing in for a number is as tall as one, so a row of figures stays level.
        if (value.firstOrNull()?.isLetter() == true) {
            Text(value, style = NoopType.number(18f), color = if (unit.isNotEmpty()) Palette.textSecondary else color, maxLines = 1, softWrap = false)
        } else {
            ValueUnit(value, unit, 18f, color)
        }
    }
}

// MARK: - Ring controls (#2305)

/**
 * One line per ring link phase, shared by the console centrepiece caption, the above-the-fold callout and
 * the controls row so the three never disagree about what the ring is doing. Twin of Swift `LiveRingCopy`.
 */
private fun ringStatusCopy(phase: com.noop.ble.OuraLiveSource.LinkPhase, streaming: Boolean): String = when (phase) {
    com.noop.ble.OuraLiveSource.LinkPhase.DISCONNECTED -> uiString(R.string.l10n_live_screen_ring_not_connected_c2418ea8)
    com.noop.ble.OuraLiveSource.LinkPhase.CONNECTING -> uiString(R.string.l10n_live_screen_connecting_to_the_ring_af2900ea)
    com.noop.ble.OuraLiveSource.LinkPhase.AUTHENTICATING -> uiString(R.string.l10n_live_screen_connected_authenticating_fa9da040)
    com.noop.ble.OuraLiveSource.LinkPhase.AUTHENTICATED ->
        if (streaming) uiString(R.string.l10n_live_screen_live_heart_rate_is_flowing_from_f7f6c4fe)
        else uiString(R.string.l10n_live_screen_connected_waiting_for_live_heart_rate_01d216bb)
}

/** Drops the current ring link, if any, and connects again — `OuraLiveSource.reconnect()` through the
 *  coordinator, so it can only reach the ring that is the live source. Enabled in every phase: a ring
 *  parked in AUTHENTICATING (#2303) is exactly the case this exists for. */
@Composable
private fun RingReconnectButton(onReconnect: () -> Unit) {
    Button(
        onClick = onReconnect,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Palette.accent,
            contentColor = Palette.surfaceBase,
        ),
    ) {
        Icon(
            Icons.Filled.Refresh,
            contentDescription = null,
            modifier = Modifier.size(18.dp).padding(end = 4.dp),
        )
        Text(
            uiString(R.string.l10n_live_screen_reconnect_ring_3111ab8f),
            style = NoopType.captionNumber,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
        )
    }
}

/** The ring's row in the controls slot: one primary action. No Buzz (the ring has no haptic) and no
 *  Disconnect (a stopped ring source would not reconnect for the night; Devices is where a ring is
 *  deactivated). */
@Composable
private fun RingControls(phase: com.noop.ble.OuraLiveSource.LinkPhase, streaming: Boolean, onReconnect: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Metrics.gap), modifier = Modifier.fillMaxWidth()) {
        Text(ringStatusCopy(phase, streaming), style = NoopType.footnote, color = Palette.textSecondary)
        RingReconnectButton(onReconnect)
    }
}

/** #56: a non-WHOOP live source (the Oura ring, and on Android any external HR source that drives
 *  [LiveState.streamingLiveHR]) that is connected and actively streaming live HR. It streams without a
 *  WHOOP encrypted bond, so `bonded`/`activeConnection` never trip — which left the console reading
 *  "stream not yet trusted" for a perfectly good stream. The status copy treats this as a trusted stream;
 *  the bond-only feature gates (buzz, alarm, HRV snapshot) keep keying off `activeConnection`. Twin of the
 *  iOS LiveView.ringStreaming. */
private fun ringStreaming(live: LiveState): Boolean = live.connected && live.streamingLiveHR

/**
 * Coarse relative-time label for the "History synced N ago" sync-status line. Pure + unit-tested
 * (RelativeAgoTest); [nowSec] is injectable for determinism. Buckets to just-now / min / h / d. (PR #85)
 */
internal fun agoLabel(epochSec: Long, nowSec: Long = System.currentTimeMillis() / 1000L): String {
    val d = (nowSec - epochSec).coerceAtLeast(0)
    return if (d < 60L) uiString(R.string.tuup_just_now) else uiString(R.string.tuup_ago, agoText(d))
}

/** English-only form, kept for logs and reports. */
internal fun relativeAgo(epochSec: Long, nowSec: Long = System.currentTimeMillis() / 1000L): String {
    val d = (nowSec - epochSec).coerceAtLeast(0)
    return when {
        d < 60L -> "just now"
        d < 3600L -> "${d / 60L} min ago"
        d < 86_400L -> "${d / 3600L} h ago"
        else -> "${d / 86_400L} d ago"
    }
}

/** Live workout distance from metres, 2-decimal precision, re-labelled to the active system (km / mi). */
private fun liveDistance(distanceM: Double, system: UnitSystem): String = when (system) {
    UnitSystem.METRIC -> java.lang.String.format(java.util.Locale.getDefault(), "%.2f km", distanceM / 1000.0)
    UnitSystem.IMPERIAL ->
        java.lang.String.format(java.util.Locale.getDefault(), "%.2f mi", UnitFormatter.kmToMiles(distanceM / 1000.0))
}

/** Live pace from seconds-per-km, re-labelled to minutes per km / per mile. A per-mile pace is per-km
 *  divided by miles-per-km (a mile is longer, so the time per unit is larger). */
private fun livePace(secPerKm: Double, system: UnitSystem): String {
    val sec = if (system == UnitSystem.IMPERIAL) secPerKm / UnitFormatter.MILES_PER_KILOMETER else secPerKm
    val unit = if (system == UnitSystem.IMPERIAL) "/mi" else "/km"
    return java.lang.String.format(java.util.Locale.US, "%d:%02d %s", (sec / 60).toInt(), (sec % 60).toInt(), unit)
}
