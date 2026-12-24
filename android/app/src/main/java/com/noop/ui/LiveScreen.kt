package com.noop.ui

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import com.noop.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.roundToInt
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import com.noop.analytics.HrZoneSet
import com.noop.analytics.SpotHrvReading
import com.noop.analytics.Sport
import com.noop.analytics.WorkoutSport
import com.noop.ble.LiveState
import com.noop.oura.OuraWearState
import com.noop.ble.WhoopModel

/**
 * Live — the real-time strap view + hardware-test surface. A big smoothed HR number,
 * a connection pill, a battery/last-event status grid, and connect/disconnect/buzz
 * controls. Ports LiveView.swift to Compose. Toggles the strap's real-time HR stream
 * on/off as the screen enters/leaves composition.
 */

// MARK: - Liquid hero tokens (the liquid Live restyle)
//
// The hero card the live HR vessel floats on, mirroring the liquid Today hero. A translucent near-black
// (mock rgba(13,14,20,.80)) so it floats over the day-of-sky; the vessel + the white count-up number read
// crisp on it. Radius 26 + a white@0.11 hairline give the frosted-glass edge. (Twins of the liquid Today
// LIQUID_HERO_FILL / LIQUID_HERO_RADIUS, redeclared here since those are file-private to TodayScreen.)
private val LIVE_HERO_RADIUS: Dp = Metrics.cardRadius

@Composable
fun LiveScreen(viewModel: AppViewModel, onManageDevices: () -> Unit = {}) {
    val live by viewModel.live.collectAsStateWithLifecycle()
    // #628: the Oura ring's live wear/charge state (null for WHOOP / before evidence). Preferred by the
    // "Worn" stat below, so removing the ring or putting it on the charger flips it instead of lingering.
    val ouraWear by viewModel.ouraWearState.collectAsStateWithLifecycle()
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

    // Live HR zone for the focal readout's colour world (presentation only — same shared HrZones model
    // the live-workout screen uses). 0 = below Zone 1 / no HR yet.
    val profile = remember { ProfileStore.from(context.applicationContext) }
    val zoneSet = remember(profile.hrMax, profile.hrZoneThresholds) { profile.hrZoneSet }
    val liveZone = bpm?.let { zoneSet.zoneNumber(it.toDouble()) } ?: 0

    // HR-zone coaching state, shown read-only here; the toggles live in Automations.
    val zoneCoaching by viewModel.zoneCoaching.collectAsStateWithLifecycle()
    val zone5Bpm = zoneSet.zones.firstOrNull { it.number == 5 }?.lower?.roundToInt() ?: 0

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
        
        // LIQUID SKY BACKDROP (the pilot pattern — LiquidScreenSky.kt): the time-of-day liquid sky settles
        // behind the header + hero and the cards float over the flat canvas below. Reuses the shared
        // LiquidScreenSky() slot verbatim; when the day-cycle background is off, the scaffold paints the
        // plain surface instead (matching the liquid Today's showDayCycleBackground gate).
        topBackground = screenBackdropSlot(showDayCycleBackground, skyBehindCards),
        // Sky-behind-cards fills the viewport so the transparent cards reveal the sky the whole way
        // down (Today / Trends / Sleep / metric-detail parity - same two prefs, same two behaviours).
        fullBleedBackground = screenBackdropFullBleed(showDayCycleBackground, skyBehindCards),
    ) {

        // Body console — the live pulse, first on the page, + live physiology (R-R thread, rolling RMSSD, frame/event).
        item {
        BodyConsole(live = live, bpm = bpm, activeConnection = activeConnection, zone = liveZone, zones = zoneSet, hrMax = profile.hrMax,
            activeIsOura = activeIsOura, ringPhase = ringPhase)
        }

        // The device being read, with its charge, wear and last sync.
        item {
        StrapCard(name = activeDeviceName ?: "WHOOP", live = live, activeConnection = activeConnection,
            ouraWear = ouraWear, activeIsWhoop = activeIsWhoop, ouraBatteryPct = ouraBatteryPct, onManageDevices = onManageDevices)
        }

        // Primary Connect affordance, surfaced ABOVE the fold whenever there's no link — the real
        // Connect control otherwise lives far below, past the Signal Trust grid, so an offline user
        // saw only inert copy up top. Gated purely on `!live.connected`, so it disappears the instant
        // the radio connects. Mirrors the macOS offlineConnectCallout.
        // WHOOP only (#2305): under a ring this card named the ring over a button that ran a WHOOP
        // connect — the #2303 reporter's Re-scan ran a full 5/MG handshake with the ring active.
        if (activeIsWhoop && !live.connected) {
            item {
            OfflineConnectCallout(
                scanning = live.scanning,
                onConnect = { requestConnect() },
            )
            }
        }
        // The ring's own above-the-fold affordance: its link phase and a reconnect, shown until `auth OK`
        // — the same "no link yet" slot the WHOOP callout fills.
        if (activeIsOura && ringPhase != com.noop.ble.OuraLiveSource.LinkPhase.AUTHENTICATED) {
            item {
            RingConnectCallout(phase = ringPhase, onReconnect = { viewModel.reconnectOuraRing() })
            }
        }

        // Why it's in this state and what to try (permission, strap busy, not found…).
        live.statusNote?.let { note ->
            item {
            Text(
                note,
                style = NoopType.footnote,
                color = Palette.textSecondary,
                modifier = Modifier.fillMaxWidth(),
            )
            }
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

        // Honest sync outcome for a cloud-free app. While offloading, say so plainly — the brief
        // "· syncing" pill suffix is easy to miss (#91/#93). Otherwise: a non-silent error if the
        // last offload stalled, else a relative "history synced N ago". (PR #85; sync-visibility v1.70)
        // The item is gated on this block actually having something to render — in the old eager Column an
        // empty branch produced NO child (no spacing gap); an unconditional lazy `item {}` would instead
        // insert a 0-height row that `spacedBy(20.dp)` flanks, so the guard preserves the exact spacing.
        if (live.backfilling || live.lastSyncError != null) {
        item {
        if (live.backfilling) {
            // INDETERMINATE on purpose: the strap never tells us how many records remain, so a percent
            // would be a lie. A small spinner + the live acked-chunk count is the honest "it's working"
            // signal. The chunk count only appears once the first chunk lands (0 reads as "starting"). (#93)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(13.dp),
                    strokeWidth = 2.dp,
                    color = Palette.accent,
                )
                Text(
                    uiString(R.string.tuup_syncing_now) + if (live.syncChunksThisSession > 0) " · ${live.syncChunksThisSession}" else "",
                    style = NoopType.footnote,
                    color = Palette.textSecondary,
                )
            }
        } else {
            val syncError = live.lastSyncError
            if (syncError != null) {
                Text(
                    syncError,
                    style = NoopType.footnote,
                    color = Palette.statusWarning,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        }
        }

        // Max HR + the top-zone entry threshold (read-only; manage coaching in Automations).
        item {
        MaxHrZoneCard(hrMax = profile.hrMax, zone5Bpm = zone5Bpm, coachingOn = zoneCoaching)
        }

        // (The Start-workout sheet + HRV-snapshot Dialog were hoisted to the body above — they're overlays
        // that float regardless of list position, so this is appearance/behaviour-identical and keeps the
        // composable-only `remember`/Dialog out of the LazyListScope lambda.)

        // Session console — record or inspect the current stream.
        item {
        SectionHeader(title = uiString(R.string.tuup_session))
        }

        // Manual workout — start/stop a session yourself; records HR + strain until you end it.
        // This block emits MULTIPLE siblings in its `else` branch (the actions Row, the last-workout note,
        // the HRV button), which in the old eager scaffold were spaced by the column's `spacedBy(20.dp)`.
        // Wrapping the whole block in one lazy item, they'd lose that inter-child spacing — so an explicit
        // `Column(spacedBy(20.dp))` inside the item reproduces the exact gaps (the if-branch's single card
        // is unaffected). Spacing to the neighbouring items is the LazyColumn's own `spacedBy(20.dp)`.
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
            // Start a workout or take a still HRV reading; both need the live link.
            Row(horizontalArrangement = Arrangement.spacedBy(Metrics.gap), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { showSportPicker = true },
                    modifier = Modifier.weight(1f),
                    enabled = activeConnection,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Palette.accent, contentColor = Palette.surfaceBase,
                    ),
                ) {
                    Text(
                        uiString(R.string.l10n_live_screen_start_workout_d0f3f2cd), style = NoopType.captionNumber,
                        maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
                    )
                }
                OutlinedButton(
                    onClick = { showHrvSnapshot = true },
                    modifier = Modifier.weight(1f),
                    enabled = activeConnection,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Palette.textPrimary),
                ) {
                    Text(
                        uiString(R.string.tuup_measure_hrv), style = NoopType.captionNumber,
                        maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
                    )
                }
            }
            lastWorkout?.let { row ->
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

        // Strap picker — choose the model before scanning so we look for exactly one device family.
        // Shown whenever we're not actively streaming, so a user with both a WHOOP 4 and a 5/MG can
        // switch between them (it used to hide once `bonded`, which stuck after the first pairing).
        // WHOOP only (#2305): `connected && bonded` is never true for a ring, so without the brand gate the
        // WHOOP picker was shown MORE readily under a ring than under a strap.
        if (activeIsWhoop && !(live.connected && live.bonded)) {
            // Two siblings (picker Row + optional 5/MG guidance) that the eager column spaced by 20dp —
            // an inner `Column(spacedBy(20.dp))` reproduces that gap inside the single lazy item.
            item {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Metrics.gap),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(uiString(R.string.l10n_live_screen_strap_02b88eeb), style = NoopType.footnote, color = Palette.textSecondary)
                SegmentedPillControl(
                    items = WhoopModel.entries.toList(),
                    selection = selectedModel,
                    label = { it.displayName },
                    onSelect = { viewModel.setSelectedModel(it) },
                )
            }
            // Proactive 5/MG guidance (#130): the strap bonds to one host at a time, so a scan finds
            // nothing while it's still paired in the official WHOOP app. Shown the moment 5/MG is picked.
            if (selectedModel == WhoopModel.WHOOP5_MG) {
                Text(
                    uiString(R.string.l10n_live_screen_whoop_5_0_mg_pairs_with_b93143f2),
                    style = NoopType.footnote,
                    color = Palette.textSecondary,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
            }
            }
            }
        }

        // Controls. Connect / Buzz / Disconnect are the WHOOP path (`viewModel.connect()` →
        // `ble.connect(selectedModel)`), so WHOOP only (#2305); a ring gets its own row; any other brand
        // keeps the "Manage devices" row alone.
        if (activeIsWhoop) {
        item {
        Row(horizontalArrangement = Arrangement.spacedBy(Metrics.gap), modifier = Modifier.fillMaxWidth()) {
            // Compact, single-line labels: with three weight(1f) buttons in a row, the default
            // body style + icon could wrap "Re-scan"/"Searching…" to two lines on narrow phones,
            // making one button taller than the others. captionNumber + maxLines=1 keeps the row
            // even. Connect disables while a scan is in flight so it can't be re-tapped mid-search.
            Button(
                onClick = { requestConnect() },
                modifier = Modifier.weight(1f),
                enabled = !live.scanning,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Palette.accent,
                    contentColor = Palette.surfaceBase,
                ),
            ) {
                Icon(
                    Icons.Filled.Bluetooth,
                    contentDescription = null,
                    modifier = Modifier
                        .size(18.dp)
                        .padding(end = 4.dp),
                )
                Text(
                    when {
                        live.scanning -> uiString(R.string.tuup_searching)
                        live.connected -> uiString(R.string.tuup_rescan)
                        else -> uiString(R.string.tuup_connect)
                    },
                    style = NoopType.captionNumber,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                )
            }

            OutlinedButton(
                // #921: the confirmed one-shot sequence (pattern + RUN_ALARM where the family gate
                // allows it, acked). A bare pattern write here matched the iOS silent no-buzz path.
                onClick = { viewModel.buzzStrapOnce() },
                modifier = Modifier.weight(1f),
                enabled = live.bonded,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Palette.accent),
            ) {
                Icon(
                    Icons.Filled.GraphicEq,
                    contentDescription = null,
                    modifier = Modifier
                        .size(18.dp)
                        .padding(end = 4.dp),
                )
                Text(
                    uiString(R.string.tuup_buzz),
                    style = NoopType.captionNumber,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                )
            }

            OutlinedButton(
                onClick = { viewModel.disconnect() },
                modifier = Modifier.weight(1f),
                enabled = live.connected,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Palette.statusCritical),
            ) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = null,
                    modifier = Modifier
                        .size(18.dp)
                        .padding(end = 4.dp),
                )
                Text(
                    uiString(R.string.tuup_disconnect),
                    style = NoopType.captionNumber,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                )
            }
        }
        }
        } else if (activeIsOura) {
        item {
        RingControls(phase = ringPhase, streaming = live.connected && live.streamingLiveHR,
            onReconnect = { viewModel.reconnectOuraRing() })
        }
        }

        // Manual "Sync now" — kick a historical offload on demand instead of waiting for the 15-min
        // periodic timer (#93). Needs a strap that can actually hand over history, and disabled
        // mid-session so a double-tap can't fight the in-flight offload — viewModel.syncNow() also
        // no-ops in that case, this is just the matching UI state.
        //
        // `bonded` alone was NOT that condition and this comment used to say it was: the live-HR path
        // sets it for a 5/MG that has never completed a handshake, so the button appeared, was pressed,
        // and beginBackfill declined it in silence. historyReady is the client's own precondition, so
        // the button can only vanish where the offload would have been refused anyway. While syncing, the button shows
        // an INDETERMINATE spinner (NEVER a percent — total pending records are unknowable from the
        // protocol); the "Syncing your strap history… N chunks pulled" line above carries the live count.
        if (live.bonded && live.historyReady) {
            item {
            OutlinedButton(
                onClick = { viewModel.syncNow() },
                modifier = Modifier.fillMaxWidth(),
                enabled = !live.backfilling,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Palette.accent),
            ) {
                if (live.backfilling) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .size(18.dp)
                            .padding(end = 4.dp),
                        strokeWidth = 2.dp,
                        color = Palette.accent,
                    )
                } else {
                    Icon(
                        Icons.Filled.Sync,
                        contentDescription = null,
                        modifier = Modifier
                            .size(18.dp)
                            .padding(end = 4.dp),
                    )
                }
                Text(
                    uiString(if (live.backfilling) R.string.tuup_syncing_now else R.string.tuup_sync_now),
                    style = NoopType.captionNumber,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                )
            }
            }
        }

        // Foolproof connection walkthrough — detects each blocker (WHOOP app, Bluetooth,
        // permission) and offers a one-tap fix. Hidden once the strap is bonded.
        if (!live.bonded) {
            item {
            ConnectionHelp(viewModel, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

// MARK: - Console header

/**
 * Read-only Max-HR + top-zone card. Max HR is the age-based value from Settings; the Zone 5 entry
 * (≥ 90% of max) is where HR-zone coaching buzzes. Managing coaching lives in Automations.
 * Reimplemented from @cbarrado's PR #350.
 */
@Composable
private fun MaxHrZoneCard(hrMax: Int, zone5Bpm: Int, coachingOn: Boolean) {
    NoopCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Metrics.gap)) {
            LiveFigure(uiString(R.string.tuup_max_pulse), "$hrMax", "bpm", Modifier.weight(1f))
            LiveFigure(uiString(R.string.tuup_top_zone), "$zone5Bpm", uiString(R.string.tuup_live_bpm_up), Modifier.weight(1f), Palette.hrZoneColor(5))
            LiveFigure(
                uiString(R.string.tuup_live_buzz_zone), uiString(if (coachingOn) R.string.tuup_yes else R.string.tuup_no), "", Modifier.weight(1f),
                if (coachingOn) Palette.accent else Palette.textSecondary,
            )
        }
    }
}

/** A name over its number, the unit small beside it. */
@Composable
private fun LiveFigure(name: String, value: String, unit: String, modifier: Modifier = Modifier, color: Color = Palette.textPrimary) {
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

/** The device the screen is reading. The charge is always the ACTIVE device's own (#2075). */
@Composable
private fun StrapCard(
    name: String, live: LiveState, activeConnection: Boolean, ouraWear: OuraWearState?,
    activeIsWhoop: Boolean, ouraBatteryPct: Int?, onManageDevices: () -> Unit,
) {
    val (label, tone) = when {
        live.encryptedBond && live.backfilling -> R.string.tuup_syncing_now to StrandTone.Accent
        live.encryptedBond && live.connected -> R.string.tuup_connected to StrandTone.Positive
        live.bonded && live.connected -> R.string.tuup_pulse_only to StrandTone.Warning
        ringStreaming(live) -> R.string.tuup_connected to StrandTone.Positive
        live.connected -> R.string.tuup_connecting to StrandTone.Warning
        live.scanning -> R.string.tuup_searching to StrandTone.Warning
        else -> R.string.tuup_disconnected to StrandTone.Neutral
    }
    val battery = LiveConsoleReadout.batteryPercent(activeIsWhoop, live.batteryPct, ouraBatteryPct)
    TapCard(onManageDevices, Modifier.semantics { contentDescription = uiString(R.string.l10n_live_screen_manage_devices_e5c277ff) }) {
        CardHead(name, Icons.Filled.Watch) {
            ConnectionDot(tone, pulsing = live.scanning || live.backfilling, size = 7.dp)
            Spacer(Modifier.width(6.dp))
            Note(uiString(label), color = tone.color)
            Chevron()
        }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(Metrics.gap)) {
            LiveFigure(uiString(R.string.tuup_battery), battery?.let { "$it%" } ?: "\u2013", "", Modifier.weight(1f), batteryTint(battery?.toDouble()))
            LiveFigure(uiString(R.string.tuup_worn), wornLabel(live, activeConnection, ouraWear), "", Modifier.weight(1f))
            LiveFigure(uiString(R.string.tuup_sync), lastSyncLabel(live), "", Modifier.weight(1f))
        }
    }
}

// MARK: - Offline connect callout

/**
 * The above-the-fold primary Connect affordance, shown only while disconnected. Promotes the formerly-
 * inert "Scan and connect…" caption into an accent NoopCard with a real, full-width Connect button (the
 * same scan action the controls row uses below), so the offline state has an obvious action up top
 * instead of burying it past the Signal Trust grid. Mirrors the macOS offlineConnectCallout.
 */
@Composable
private fun OfflineConnectCallout(scanning: Boolean, onConnect: () -> Unit) {
    NoopCard(tint = Palette.accent) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    Icons.Filled.Bluetooth,
                    contentDescription = null,
                    tint = Palette.accent,
                    modifier = Modifier.size(20.dp),
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(uiString(R.string.l10n_live_screen_start_a_live_stream_419bf5aa), style = NoopType.headline, color = Palette.textPrimary)
                    Text(
                        uiString(R.string.l10n_live_screen_scan_and_connect_to_start_a_3e27b47b),
                        style = NoopType.subhead,
                        color = Palette.textSecondary,
                    )
                }
            }
            Button(
                onClick = onConnect,
                modifier = Modifier.fillMaxWidth(),
                enabled = !scanning,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Palette.accent,
                    contentColor = Palette.surfaceBase,
                ),
            ) {
                Icon(
                    Icons.Filled.Bluetooth,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp).padding(end = 4.dp),
                )
                Text(
                    uiString(if (scanning) R.string.tuup_searching else R.string.tuup_connect),
                    style = NoopType.captionNumber,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                )
            }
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

/** The ring's above-the-fold card while it is not yet authenticated: the honest phase line and the only
 *  ring reconnect in the app. Same slot and shape as [OfflineConnectCallout], which is WHOOP-only. */
@Composable
private fun RingConnectCallout(phase: com.noop.ble.OuraLiveSource.LinkPhase, onReconnect: () -> Unit) {
    NoopCard(tint = Palette.accent) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    Icons.Filled.Bluetooth,
                    contentDescription = null,
                    tint = Palette.accent,
                    modifier = Modifier.size(20.dp),
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(ringStatusCopy(phase, streaming = false), style = NoopType.headline, color = Palette.textPrimary)
                    Text(
                        uiString(R.string.l10n_live_screen_reconnect_drops_the_current_link_if_afc27801),
                        style = NoopType.subhead,
                        color = Palette.textSecondary,
                    )
                }
            }
            RingReconnectButton(onReconnect)
        }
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

/** The "Worn" stat text. An Oura ring reports a precise live wear/charge state (live-HR presence + charger
 *  STATE + a removal watchdog), so prefer it — it flips to not-worn the moment the ring is off the finger
 *  or on the charger, unlike the WHOOP wrist boolean which lingers. WHOOP has no such signal ([ouraWear]
 *  stays null) so it keeps the wrist-event read. "—" off a live link; because an Oura ring streams WITHOUT
 *  bonding, a live stream counts as a link too (not just [activeConnection]). Mirrors iOS LiveView.wornNow
 *  (#628 / #218). */
private fun wornLabel(live: LiveState, activeConnection: Boolean, ouraWear: OuraWearState?): String {
    val liveLink = activeConnection || ringStreaming(live)
    return when {
        !liveLink -> "\u2013"
        ouraWear != null -> uiString(if (ouraWear == OuraWearState.WORN) R.string.tuup_yes else R.string.tuup_no)
        else -> uiString(if (live.worn) R.string.tuup_yes else R.string.tuup_no)
    }
}

private fun lastSyncLabel(live: LiveState): String =
    live.lastSyncAt?.let { agoLabel(it) } ?: uiString(R.string.tuup_never)

// MARK: - Body console (focal HR ring + live physiology)

@Composable
private fun BodyConsole(
    live: LiveState, bpm: Int?, activeConnection: Boolean, zone: Int, zones: HrZoneSet, hrMax: Int,
    activeIsOura: Boolean, ringPhase: com.noop.ble.OuraLiveSource.LinkPhase,
) {
    val hrv = liveHrv(live.rrRecent)
    NoopCard {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            HeartReadout(live = live, bpm = bpm, activeConnection = activeConnection, zone = zone, zones = zones,
                activeIsOura = activeIsOura, ringPhase = ringPhase)
            if (activeConnection || ringStreaming(live)) {
                RowLine()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Metrics.gap)) {
                    val measuring = uiString(R.string.tuup_live_measuring)
                    // Beat-to-beat variation only means something at rest, and only from clean beats.
                    val variation = if (zone >= 1) uiString(R.string.tuup_live_at_rest) else hrv?.toString() ?: measuring
                    LiveFigure(uiString(R.string.tuup_hrv), variation, "ms", Modifier.weight(1f), Palette.metricCyan)
                    LiveFigure(uiString(R.string.tuup_beat_gap), live.rr.lastOrNull()?.toString() ?: measuring, "ms", Modifier.weight(1f))
                    LiveFigure(uiString(R.string.tuup_of_max), if (bpm != null && hrMax > 0) "${bpm * 100 / hrMax}" else measuring, "%", Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
internal fun HeartReadout(
    live: LiveState, bpm: Int?, activeConnection: Boolean, zone: Int, zones: HrZoneSet,
    activeIsOura: Boolean, ringPhase: com.noop.ble.OuraLiveSource.LinkPhase,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val linked = activeConnection || live.connected
        if (bpm != null) {
            HeartDial(bpm, zone, zones)
        } else if (linked) {
            HeartDialWaiting()
        }
        // A ring reads its OWN phase (#2305, #2304); a strap only needs a line while it is away.
        val status = when {
            activeIsOura -> ringStatusCopy(ringPhase, streaming = live.connected && live.streamingLiveHR)
            bpm != null || linked -> null
            else -> uiString(R.string.tuup_disconnected)
        }
        if (status != null) Text(status, style = NoopType.footnote, color = Palette.textSecondary, textAlign = TextAlign.Center)
    }
}

private fun batteryTint(pct: Double?): Color = when {
    pct == null -> Palette.textTertiary
    pct <= 15 -> Palette.metricRose
    pct <= 30 -> Palette.statusWarning
    else -> Palette.chargeColor
}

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
