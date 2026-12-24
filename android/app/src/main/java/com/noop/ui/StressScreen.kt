package com.noop.ui

import com.noop.R
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Air
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.noop.analytics.DaytimeStress
import com.noop.analytics.HrvFreqDomain
import com.noop.analytics.StressIndex
import com.noop.data.DailyMetric
import com.noop.data.RrInterval
import com.noop.widget.StressPoint
import com.noop.widget.StressTrace
import com.noop.widget.StressWidgetProducer
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// MARK: - Stress Monitor (ported from Strand/Screens/StressView.swift)
//
// A Whoop-style "Stress Monitor": one 0–3 number, a band (LOW/MEDIUM/HIGH), and a
// single plain-English line on *why*. The score is a transparent proxy for autonomic
// load, DERIVED from how today's resting HR / HRV sit against a personal 30-day
// baseline (a stored "stress" series, if present, takes priority):
//
//   zRHR = (todayRHR − meanRHR) / sdRHR        // positive when RHR is UP
//   zHRV = (meanHRV − todayHRV) / sdHRV        // positive when HRV is DOWN
//   raw  = zRHR + zHRV                          // combined autonomic load
//   stress = 3 / (1 + e^(−raw))                // 0 calm · 1.5 baseline · 3 high
//
// Bands: 0–1 LOW · 1–2 MEDIUM · 2–3 HIGH. Everything is computed live from
// `recentDays` (+ the stored series) so the math is fully inspectable — see the
// "How this is computed" card at the bottom.
//
// Source priority for today's value:
//   1. A persisted daily `stress` value from the metricSeries store ("my-whoop").
//   2. Otherwise the z-score derivation above.
// Both the hero number and the full trend line share ONE baseline so the line is
// internally comparable.

@Composable
fun StressScreen(vm: AppViewModel, onBreathe: () -> Unit = {}, onBack: (() -> Unit)? = null) {
    val days by vm.recentDays.collectAsStateWithLifecycle()

    // #698: the liquid day-of-sky backdrop is gated on the same "Day-cycle background" setting as Today,
    // so turning it off falls back to the flat theme canvas on every liquid screen alike.
    val context = LocalContext.current
    val showDayCycleBackground = remember { NoopPrefs.showDayCycleBackground(context) }
    val skyBehindCards = remember { NoopPrefs.skyBehindCards(context) }

    // Stored daily "stress" values (0–3), keyed by day. Loaded once per device; the
    // metricSeries store is the Android analogue of the macOS `repo.series(key:source:)`.
    // We pull a wide range so the whole history is covered.
    var stored by remember { mutableStateOf<Map<String, Double>>(emptyMap()) }
    var storedLoaded by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(vm.activeStrapId) {
        stored = runCatching { com.noop.widget.StressDaily.read(vm.repo, vm.activeStrapId) }.getOrDefault(emptyMap())
        storedLoaded = true
        runCatching {
            com.noop.widget.StressDaily.keep(vm.repo, vm.activeStrapId, NoopPrefs.stressPersonalBaseline(context))
            stored = com.noop.widget.StressDaily.read(vm.repo, vm.activeStrapId)
        }
    }

    // Today's intraday stress read (hourly timeline + sustained-high flag), from the day's
    // banked HR + R-R via the SAME 0–3 proxy the daily score uses. Null until the read
    // completes; DaytimeStress.Result.EMPTY when the day has no usable intraday HR.
    var daytime by remember { mutableStateOf<DaytimeStress.Result?>(null) }
    var daytimeUsesPersonalBaseline by remember { mutableStateOf(false) }
    // ADDITIVE, on-demand advanced readouts, computed live from the SAME day's R-R the daytime
    // timeline already reads. These do NOT feed the 0..3 score or the timeline; they are two extra,
    // clearly-labelled HRV lenses surfaced in their own card. Each stays null when its engine's
    // span/beat gate is not met. Faithful twin of the iOS StressView readouts.
    var stressIndex by remember { mutableStateOf<StressIndex.Components?>(null) }
    var freqHrv by remember { mutableStateOf<HrvFreqDomain.Bands?>(null) }
    // #2144: on the SAME interval the Today card and the widget score on, and gated the same way.
    // This used to read once, on open, which is why the screen happened to be the fresher of the two
    // when the report was filed: it had simply been opened later. Refreshing only the card would have
    // moved the disagreement rather than ended it, since a screen left open would then be the stale
    // one. Both surfaces now age at the same rate, which is the actual ask in the report.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.LaunchedEffect(vm.activeStrapId, lifecycleOwner) {
        // Guarded on the same fingerprint the widget producer memoises against, for the same reason.
        // `loadDaytimeStress` is the expensive read on this screen, three windowed row fetches plus the
        // two HRV engines, and repeating it was free when it happened once on open. On a timer it is
        // not: with the strap disconnected, or simply quiet, nothing about today's heart rate has moved
        // and re-reading produces a result identical to the one already on screen. An indexed count and
        // max answers that for the price of neither.
        var lastHrFingerprint: Pair<Int, Long>? = null
        lifecycleOwner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                val nowSeconds = logicalNowSeconds()
                val window = stressLocalDayWindowContaining(nowSeconds, ZoneId.systemDefault())
                val fingerprint = runCatching {
                    vm.repo.hrFingerprintWindow(vm.activeStrapId, window.fromEpochSecond, nowSeconds)
                }.getOrNull()
                // A failed fingerprint reads as "cannot tell", which loads rather than skips: being
                // wrong about this costs one pass, being wrong the other way freezes the screen.
                if (fingerprint == null || fingerprint != lastHrFingerprint) {
                    lastHrFingerprint = fingerprint
                    // TWO phases, so the chart is not held behind work it does not use (#2181). The
                    // scoring pass publishes first and the line can draw; the two optional HRV lenses,
                    // which live in their own card and include a Lomb-Scargle periodogram over the whole
                    // day of beats, fill in after. Both phases run on Dispatchers.Default rather than on
                    // the LaunchedEffect's main thread, which is what made this a frozen screen instead
                    // of a slow one.
                    val personal = NoopPrefs.stressPersonalBaseline(context)
                    val core = runCatching { loadDaytimeCore(vm, personal) }.getOrNull()
                    daytime = core?.daytime ?: DaytimeStress.Result.EMPTY
                    daytimeUsesPersonalBaseline = core?.usesPersonalBaseline == true
                    val beats = core?.rr.orEmpty()
                    val lenses = if (beats.isEmpty()) null else runCatching {
                        withContext(Dispatchers.Default) {
                            StressIndex.components(beats) to HrvFreqDomain.freqDomain(beats)
                        }
                    }.getOrNull()
                    stressIndex = lenses?.first
                    freqHrv = lenses?.second
                }
                delay(StressWidgetProducer.RESCORE_INTERVAL_MS)
            }
        }
    }

    // Rebuild the model only when the inputs (days, stored) actually change — the
    // derivation is O(n) over the full history, so we memoize on the inputs.
    val model = remember(days, stored) { StressModel.build(days, stored) }

    LazyScreenScaffold(
        title = uiString(R.string.l10n_stress_screen_stress_bad33342),
        subtitle = uiString(R.string.tuup_le_stress_what),
        rowSpacing = Metrics.gap,
        leading = onBack?.let { back -> { BackButton(back) } },
        // LIQUID SKY BACKDROP (the pilot pattern — LiquidScreenSky.kt): the time-of-day liquid sky settles
        // into the theme canvas behind the header + hero vessel, full-bleed (full-width, up behind the
        // status bar via the scaffold's topBackground plumbing), and the cards float OVER it on the flat
        // surface below. The Android equivalent of the iOS `ScreenScaffold(topBackground: liquidScaffoldSky())`.
        // Gated on the "Day-cycle background" setting like Today; off passes null (the flat-canvas path).
        topBackground = screenBackdropSlot(showDayCycleBackground, skyBehindCards),
        // Sky-behind-cards fills the viewport so the transparent cards reveal the sky the whole way
        // down (Today / Trends / Sleep / metric-detail parity - same two prefs, same two behaviours).
        fullBleedBackground = screenBackdropFullBleed(showDayCycleBackground, skyBehindCards),
    ) {
        when {
            model != null -> StressContent(
                model, daytime, daytimeUsesPersonalBaseline, stressIndex, freqHrv, onBreathe,
            )
            !storedLoaded || daytime == null -> item { StressLoading() }
            daytime?.scored.orEmpty().isNotEmpty() -> StressContent(
                null, daytime, daytimeUsesPersonalBaseline, stressIndex, freqHrv, onBreathe,
            )
            else -> item { StressEmpty() }
        }
    }
}

/**
 * The scoring pass and the beats it read, which is everything the chart needs (#2181).
 *
 * The two optional HRV lenses are deliberately NOT in here. They live in their own card, the chart does
 * not use them, and one of them is a Lomb-Scargle periodogram over the whole day of beats. Carrying the
 * beats out lets the caller compute them afterwards without reading a second time.
 */
private data class DaytimeCore(
    val daytime: DaytimeStress.Result,
    val rr: List<RrInterval>,
    val usesPersonalBaseline: Boolean,
)

/**
 * Read TODAY's banked HR + R-R and build the intraday stress timeline. Local-day window
 * [midnight, now]; [DaytimeStress] buckets it into waking hours and reuses the daily score's math, so
 * this is the same proxy at a finer grain (never a new score).
 *
 * WITHOUT the two additive HRV lenses, and OFF the main thread (#2181). Until then this ran straight
 * from a LaunchedEffect body, so it sat on Dispatchers.Main: Room's suspend DAOs move the queries off
 * it, but the merge, the scoring pass and both lenses ran on the UI thread. That does not merely delay
 * the chart, it holds the frame, which is why the screen sat blank rather than showing an empty chart
 * filling in. FullDayChartScreen already wraps its equivalent work in Dispatchers.Default.
 *
 * The lenses moved out because the chart never used them and was waiting for them anyway.
 * `HrvFreqDomain` is a Lomb-Scargle periodogram, chosen so uneven beat spacing is not resampled away,
 * and it costs what that choice costs: about 79 probed frequencies across VLF/LF/HF, each walking the
 * whole beat series with a sine and a cosine per beat. The caller computes them from the `rr` carried
 * out here, so they cost no second read and hold up nothing.
 */
private suspend fun loadDaytimeCore(
    vm: AppViewModel,
    personalBaseline: Boolean,
): DaytimeCore = withContext(Dispatchers.Default) {
    val nowSeconds = logicalNowSeconds()
    val zone = ZoneId.systemDefault()
    val todayWindow = stressLocalDayWindowContaining(nowSeconds, zone)
    val from = todayWindow.fromEpochSecond
    val tzOffsetSeconds = zone.rules.getOffset(Instant.ofEpochSecond(nowSeconds)).totalSeconds.toLong()
    val hr = vm.repo.hrSamplesUnion(vm.activeStrapId, from, nowSeconds, limit = 200_000)
    if (hr.size < DaytimeStress.minHourHrSamples) {
        return@withContext DaytimeCore(DaytimeStress.Result.EMPTY, emptyList(), false)
    }
    val rr = vm.repo.rrIntervalsUnion(vm.activeStrapId, from, nowSeconds, limit = 200_000)
    // Wrist accelerometer for the motion gate: an ambulatory hour is EXERTION, not stress, so it is
    // masked rather than scored (DaytimeStress). Same repo read as R-R; empty on hardware or imports
    // with no gravity, which is exactly the "no masking, prior behaviour" degradation.
    val gravity = vm.repo.gravitySamplesUnion(vm.activeStrapId, from, nowSeconds, limit = 200_000)
    // Score against the PERSONAL cross-day baseline only when the user opted in (#463) AND enough worn
    // history exists (DaytimeBaselines.scoringMode is the degradation gate); else the day's own calm
    // hours (DayRelative, the default). The trailing-history reads happen only past the HR-count guard
    // above and only while the toggle is ON, so the default read is byte-identical to before. Twin of
    // the shared iOS DaytimeStressMode resolver.
    val mode = selectedDaytimeStressMode(
        vm.repo, vm.activeStrapId, todayWindow.day, zone, personalBaseline,
    )
    // includeTimeline: the SLIDING read, so the screen's line moves in half-hours instead of stepping
    // through whole clock hours (#2144). The scored unit is still a full hour; this only decides how
    // often that hour is re-read, so a thin ten minutes now costs the windows that overlap it rather
    // than a whole hour of chart. The Today card and the widget have always asked for this; the screen
    // people actually study was the one still stepping.
    //
    // It is not free, which is why it was opt-in: a second bucketing pass and one RMSSD per extra
    // window, on a screen already doing three windowed reads. Since #2144 that cost only lands when
    // today's heart rate has actually moved, which is what makes it affordable here.
    val daytime = DaytimeStress.analyze(hr, rr, gravity, tzOffsetSeconds, mode, includeTimeline = true)
    // ADDITIVE advanced readouts from the SAME `rr`. Each engine self-gates and returns null when
    // its requirement is not met, in which case its row is simply hidden in the UI.
    DaytimeCore(
        daytime,
        rr,
        usesPersonalBaseline = mode is DaytimeStress.ScoringMode.BaselineRelative,
    )
}

// MARK: - Loaded content

/**
 * The page answers in order: where you are and where it starts to weigh, why, when in the day, how the
 * night went, your other days, and last the details for whoever wants them. The cards are in StressPage.kt.
 */
private fun androidx.compose.foundation.lazy.LazyListScope.StressContent(
    // Null until there are earlier nights to compare with. Today is shown either way, from its own hours.
    model: StressModel?,
    daytime: DaytimeStress.Result?,
    daytimeUsesPersonalBaseline: Boolean,
    stressIndex: StressIndex.Components?,
    freqHrv: HrvFreqDomain.Bands?,
    onBreathe: () -> Unit,
) {
    // The same mean of the day's curve as the card on Today, so the two never disagree.
    val own = stressCurveMean(daytime?.timeline.orEmpty().map { it.level }) ?: daytime?.dayMean
    val score = own ?: model?.score
    val today = logicalDayNow().toString()
    val hasHours = daytime?.scored.orEmpty().isNotEmpty()
    // A stored figure for today is this same mean, from a little earlier.
    val fromDay = own != null || (model != null && model.usingStored && model.day == today)

    if (score != null) item {
        StressNowCard(
            score, fromDay, if (fromDay || model == null) null else model.explanation,
            daytime?.timeline?.lastOrNull { it.level != null }, modifier = Modifier.staggeredAppear(0),
        )
    }
    if (daytime?.sustainedHigh == true) item { SustainedBreatheCard(daytime, onBreathe) }

    // #2535: THREE states, not two. Null is a read still running, and it says so; an empty result is a
    // fact about the day and stays silent.
    if (daytime == null) item { StressDaytimeLoading(modifier = Modifier.staggeredAppear(1)) }
    else if (hasHours && score != null) {
        item { StressWhyCard(score, daytime, modifier = Modifier.staggeredAppear(1)) }
        item { StressDaytimeSection(daytime, modifier = Modifier.staggeredAppear(2)) }
    }

    if (model != null && (model.rhrToday != null || model.hrvToday != null)) item {
        StressNightCard(model, inScore = !fromDay, modifier = Modifier.staggeredAppear(3))
    }
    if (model != null) item { StressTrendSection(model, own, today, modifier = Modifier.staggeredAppear(4)) }
    item { StressDetailsCard(stressIndex, freqHrv, daytimeUsesPersonalBaseline, modifier = Modifier.staggeredAppear(5)) }
}

// MARK: - 3 · Daytime timeline (intraday, same 0–3 proxy)

/**
 * How far behind the clock the newest scored hour has to be before the timeline says so (#2144).
 *
 * An hour is scored once its bucket holds [DaytimeStress.minHourHrSamples] heart-rate samples, and
 * that is the ONLY test: there is no completeness rule, so the hour in progress scores as soon as it
 * has banked enough, which on a strap streaming at roughly 1 Hz is a few minutes in. What actually
 * decides how far back the curve ends is therefore sample DENSITY, not the clock, and a strap that
 * banks history in chunks rather than streaming leaves recent hours under the bar for a while.
 *
 * So a healthy curve can end anywhere from minutes to an hour or two back depending on how the day's
 * data arrived, and a threshold here has to clear all of that to avoid crying wolf. Two and a half
 * hours is past what any of it explains, which is about where a reader starts wondering whether
 * syncing has died rather than reading the chart.
 */
private const val staleTimelineSeconds: Long = 150L * 60L

@Composable
private fun StressDaytimeSection(
    day: DaytimeStress.Result,
    modifier: Modifier = Modifier,
) {
    NoopCard(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CardHead(uiString(R.string.tuup_st_in_day)) {
                // The peak of what is DRAWN, not of the whole hours (#2144). A sliding window can exceed
                // both hourly neighbours, and this figure has to describe the picture it sits above.
                val peak = day.timeline.filter { it.level != null }.maxByOrNull { it.level!! }
                val peakLevel = peak?.level
                if (peak != null && peakLevel != null) Text(
                    uiString(R.string.stress_peak_summary, oneDecimal(peakLevel), hourLabel(peak.hour)),
                    style = NoopType.captionNumber, color = StressRamp.color(peakLevel),
                )
            }
            // The SLIDING series, not the bare hours (#2144). Everything that COUNTS hours keeps reading `hours`.
            val line = remember(day) { day.timeline.map { StressPoint(it.startTs, it.level) } }
            DaytimeStressLine(day.timeline, line)

            // Hour ruler under the line (first / midday / last covered hour), aligned with the chart area.
            val lo = day.timeline.firstOrNull()?.hour
            val hi = day.timeline.lastOrNull()?.hour
            if (lo != null && hi != null) {
                Row(modifier = Modifier.fillMaxWidth().padding(start = stressYAxisWidth)) {
                    Text(hourLabel(lo), style = NoopType.footnote, color = Palette.textSecondary)
                    Spacer(Modifier.weight(1f))
                    Text(hourLabel((lo + hi) / 2), style = NoopType.footnote, color = Palette.textSecondary)
                    Spacer(Modifier.weight(1f))
                    Text(hourLabel(hi), style = NoopType.footnote, color = Palette.textSecondary)
                }
            }
            if (StressTrace.hasGap(line)) Legend(uiString(R.string.tuup_estimate), Palette.metricCyan, start = 0.dp)
            // Where the curve actually stops, and only when it is far enough behind the clock to look
            // broken (#2144). Quiet on an ordinary day.
            val lastScored = day.timeline.lastOrNull { it.level != null }?.startTs
            if (lastScored != null && System.currentTimeMillis() / 1000L - lastScored >= staleTimelineSeconds) {
                Text(
                    uiString(R.string.tuup_st_until, pointTimeLabel(lastScored)),
                    style = NoopType.footnote, color = Palette.textSecondary,
                )
            }
        }
    }
}

// MARK: - Today host: the intraday curve as a compact card (#2040 follow-up)

/**
 * The stress curve as a card for the Today screen, mirroring the home-screen widget.
 *
 * READ-ONLY on purpose. The Stress tab's own timeline is the interactive one, with scrubbing, a
 * crosshair and per-hour tooltips; hosting that here would put two live charts on two screens fighting
 * over the same gestures. This is the same rule the Sleep tab's hosted "Stages" card follows, where the
 * Today host mirrors only the display.
 *
 * Geometry comes from [StressTrace], the same pure helper the widget draws through, so the card and the
 * widget cannot disagree about where an hour sits, where the line breaks or which hours are high. Only
 * the drawing differs, because Glance has to render to a Bitmap and Compose does not.
 */
@Composable
internal fun StressTodayCard(
    points: List<StressPoint>,
    activityMaskedHours: Int,
    modifier: Modifier = Modifier,
) {
    val stats = remember(points) { StressTrace.stats(points) }
    val ticks = remember(points) { StressTrace.timeTicks(points) }
    val textTertiary = Palette.textTertiary
    // #2106: the movement marks read as data, not chrome, so they take the same tone the WIDGET
    // already uses for them rather than the tertiary one the axis labels use.
    val markTone = Palette.textSecondary
    val calm = StressRamp.CALM
    val steady = StressRamp.STEADY
    val tense = StressRamp.TENSE
    val estimate = Palette.metricCyan

    NoopCard(tint = Palette.stressColor, modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // The SAME title the Customise list offers, so what you added and what appears are
                // recognisably one thing. "Stress" alone collided with the pinned Your Cards tile,
                // which shows a number rather than this curve.
                Overline(uiString(R.string.hosted_card_stress_title), modifier = Modifier.weight(1f))
                if (stats != null) {
                    Text(
                        uiString(R.string.trends_complete_04771532, StressTrace.formatLevel(stats.peak.level ?: 0.0), pointTimeLabel(stats.peak.ts)),
                        style = NoopType.footnote,
                        color = Palette.textSecondary,
                    )
                }
            }

            if (stats == null) {
                // Two states, two answers, which is the distinction the WIDGET already draws and this card
                // did not. Outside the 06:00-24:00 scored window nothing is coming until morning, and at
                // 1am the local day has just rolled over with no waking hour in it at all: saying
                // "Calibrating" there claims the app is working on something it will not touch for hours.
                // Inside the window it is the honest word, the day simply not having produced a scorable
                // hour yet. Both strings already exist and are translated, so this borrows rather than
                // adds. Honest blank either way, never a flat line at zero.
                val outsideScoredWindow =
                    !DaytimeStress.isWakingHourOfDay(java.time.LocalTime.now().hour)
                Text(
                    uiString(
                        if (outsideScoredWindow) {
                            R.string.l10n_stress_glance_widget_resumes_in_the_morning_a640b49f
                        } else {
                            R.string.l10n_today_screen_calibrating_37c2c9bd
                        }
                    ),
                    style = NoopType.footnote,
                    color = textTertiary,
                )
            } else {
                Row(modifier = Modifier.fillMaxWidth()) {
                    // The FIXED 0-3 scale down the left, as the screen and the widget both draw it. An
                    // axis that moved with the day would make two days impossible to compare.
                    Column(
                        // Marked decorative: read aloud, "3 2 1 0" is four bare numbers with nothing to
                        // say what they measure. The peak and average beside the chart carry the reading,
                        // and the axis is only meaningful to someone who can see what it annotates.
                        // Glance could not do this for the widget; Compose can.
                        modifier = Modifier
                            .height(Metrics.chartHeight)
                            .clearAndSetSemantics { },
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        StressTrace.levelTicks().forEach {
                            Text(it.toString(), style = NoopType.footnote, color = textTertiary)
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    // The chart and its hour labels share ONE column, so the labels line up with the
                    // ink they name. As siblings of the whole row they started at the card's edge
                    // instead, shifted left of the chart by the width of the level scale (#2106).
                    // The 10.dp is the gap the labels had as a direct child of the card's column,
                    // carried over so moving them only changes WHERE they start, not how they sit.
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(Metrics.chartHeight),
                        ) {
                            val w = size.width
                            val h = size.height
                            if (w <= 0f || h <= 0f) return@Canvas
                            val strokeW = 2.dp.toPx()
                            // Reserve the bottom strip for the movement marks, and build the geometry AT the
                            // reduced height rather than scaling it afterwards. A calm hour sits at the very
                            // bottom of a fixed domain, so without the strip its line and the marks share a
                            // row and read as one thing. (The widget carves the same band out of its bitmap;
                            // computing against `chartH` here is the same idea without the second mapping
                            // that had to be got right there.)
                            val hasMarks = points.any { it.moving }
                            val markBand = if (hasMarks) (strokeW * 2.5f).coerceAtMost(h / 6f) else 0f
                            val chartH = (h - markBand).coerceAtLeast(1f)
                            // Amber at the top through green to blue at the bottom: because the domain is
                            // fixed, vertical position IS the level, so one shader colours every run by the
                            // score it actually carries.
                            val gradient = Brush.verticalGradient(listOf(tense, steady, calm),
                                                                  startY = 0f, endY = chartH)

                            StressTrace.gaps(points, w, chartH).forEach { (a, b) ->
                                drawEstimate(Offset(a.x, a.y), Offset(b.x, b.y), estimate, strokeW, chartH)
                            }
                            StressTrace.segments(points, w, chartH).forEach { run ->
                                if (run.isEmpty()) return@forEach
                                if (run.size == 1) {
                                    // Brushed, not a flat colour: the dot has to carry the level the same way
                                    // the line does, or a lone HIGH hour would draw the calm-day green.
                                    drawCircle(brush = gradient, radius = strokeW,
                                               center = Offset(run[0].x.coerceAtLeast(strokeW), run[0].y))
                                    return@forEach
                                }
                                val line = Path().apply {
                                    moveTo(run[0].x, run[0].y)
                                    run.drop(1).forEach { lineTo(it.x, it.y) }
                                }
                                // Closed PER RUN, so the fill cannot spread under an hour that was never
                                // scored and undo the gap the broken line exists to draw.
                                val fill = Path().apply {
                                    addPath(line)
                                    lineTo(run.last().x, chartH)
                                    lineTo(run[0].x, chartH)
                                    close()
                                }
                                drawPath(fill, brush = gradient, alpha = StrandAlpha.chartFillSoft)
                                drawPath(line, brush = gradient,
                                         style = Stroke(width = strokeW, cap = StrokeCap.Round,
                                                        join = StrokeJoin.Round))
                            }
                            // Hours in the HIGH band, dotted above the line exactly as the screen marks them.
                            StressTrace.highPoints(points, w, chartH).forEach {
                                drawCircle(color = tense, radius = strokeW,
                                           center = Offset(it.x, (it.y - strokeW * 2f).coerceAtLeast(strokeW)))
                            }
                            // The stretches the motion gate masked: exertion raises heart rate on its own, so
                            // the hour is marked rather than scored.
                            // #2106: one bar per CONTIGUOUS masked stretch, not a dot per hour, and in a
                            // colour that is not the one the axis labels use. Reported as "many gaps" by a
                            // wearer who read the old evenly spaced tertiary dots as tick marks and asked
                            // whether he needed to enable continuous HRV to fill them. A scale does not
                            // start and stop with the data, so a bar sitting under the stretch it explains
                            // cannot be read as one. The span already covers the masked hours edge to edge,
                            // so the floor below is only for a degenerate series with no width to spread
                            // across, not the ordinary lone-hour case. It is the WIDGET's floor, and wider
                            // than the dot this replaced, so even that case is no less visible than before.
                            val markY = h - markBand / 2f
                            val markH = (markBand * 0.5f).coerceAtLeast(1f)
                            val minMarkW = strokeW * 3f
                            StressTrace.movingSpans(points, w).forEach { span ->
                                val x1 = maxOf(span.endInclusive, minOf(span.start + minMarkW, w))
                                val x0 = minOf(span.start, maxOf(x1 - minMarkW, 0f))
                                drawRoundRect(
                                    color = markTone,
                                    topLeft = Offset(x0, markY - markH / 2f),
                                    size = Size(x1 - x0, markH),
                                    cornerRadius = CornerRadius(markH / 2f, markH / 2f),
                                )
                            }
                        }
                        // Evenly spread, which is only honest because the ticks now span the same series
                        // the chart does. While they named the last SCORED hour, the right-hand label sat
                        // at the right-hand edge and claimed the day ended there (#2106).
                        if (ticks.size >= 2) {
                            Row(modifier = Modifier.fillMaxWidth()) {
                                ticks.forEachIndexed { i, ts ->
                                    Text(pointTimeLabel(ts), style = NoopType.footnote, color = textTertiary)
                                    if (i < ticks.size - 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                if (StressTrace.hasGap(points)) Legend(uiString(R.string.tuup_estimate), estimate, start = 0.dp)
                Text(
                    uiString(R.string.l10n_stress_screen_avg_complete_9c906427, StressTrace.formatLevel(stats.mean)),
                    style = NoopType.footnote,
                    color = textTertiary,
                )
                if (activityMaskedHours > 0) {
                    Text(
                        pluralStringResource(
                            R.plurals.stress_hours_excluded_moving,
                            activityMaskedHours,
                            activityMaskedHours,
                        ),
                        style = NoopType.footnote,
                        color = textTertiary,
                    )
                }
            }
        }
    }
}

/**
 * A point's clock time, in the device's own short format.
 *
 * NOT [hourLabel]: that renders an hour-of-day and nothing finer, which was correct while every point
 * sat on the hour. The timeline now reads its window every half hour, so a peak at 09:30 would have
 * been labelled "9 am" and an axis tick at 06:30 "6 am" — wrong by up to half an hour, and silently,
 * since the number beside it would still be the right one. The widget formats the timestamp for the
 * same reason.
 */
internal fun pointTimeLabel(ts: Long): String =
    java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT)
        .format(java.util.Date(ts * 1_000L))

// MARK: - Daytime autonomic-load line (gradient, same scale as the gauge)
//
// Interactive Canvas line over the scored waking hours. Tap or drag to scrub across hours
// and see the stress level at a specific time in a tooltip pill. The Y-axis shows the 0–3
// scale with hairline grid lines. Unscored hours break the line (honest gap, no interpolation).

// Width reserved for the Y-axis labels. Matches the start padding on the X-axis ruler row.
private val stressYAxisWidth = 22.dp

@Composable
private fun DaytimeStressLine(hours: List<DaytimeStress.HourPoint>, points: List<StressPoint>) {
    if (hours.size < 2) return
    // Every moment the finger can read: scored, or estimated where the strap was silent.
    val drawn = remember(points) { StressTrace.bridged(points) }
    val from = points.first().ts
    val span = (points.last().ts - from).coerceAtLeast(1L)
    val estimate = Palette.metricCyan

    var scrubFrac by remember { mutableStateOf<Float?>(null) }

    // Capture Compose colors at composition time — DrawScope lambdas run on the render thread.
    val hairline = Palette.hairline
    val textTertiary = Palette.textSecondary
    val textPrimary = Palette.textPrimary
    val yAxisPx = with(LocalDensity.current) { stressYAxisWidth.toPx() }

    // PERF (#scroll-jank — drawing-bound): this chart is scrubbable, so a finger drag re-records the
    // whole Canvas at ~60fps. Previously every frame rebuilt the gradient line + fill Paths and the
    // axis Paint from scratch, even though only the crosshair moves. Split the chart into two layers:
    //   • a STATIC base — the axis grid/labels and the gradient line+fill — drawn via `drawWithCache`,
    //     which rebuilds the Paths + label Paint ONLY when `levels`/size change (NOT per scrub frame);
    //   • a thin DYNAMIC overlay Canvas — just the crosshair, dot and tooltip — that reads `scrubFrac`.
    // The geometry (yAxisPx, 8dp top/bot pad, yFor, stepX) is byte-identical to the old single Canvas,
    // and the two layers share the same Box bounds, so the rendered pixels are unchanged. Hoisted Paints.
    val axisText = with(LocalDensity.current) { NoopType.footnote.fontSize.toPx() }
    val tipText = with(LocalDensity.current) { NoopType.caption.fontSize.toPx() }
    val high = StressRamp.TENSE
    val pill = Palette.surfaceInset
    val labelPaint = remember(textTertiary, axisText) {
        android.graphics.Paint().apply {
            isAntiAlias = true
            textSize = axisText
            textAlign = android.graphics.Paint.Align.RIGHT
            color = textTertiary.toArgb()
        }
    }
    val tooltipPaint = remember(textPrimary, tipText) {
        android.graphics.Paint().apply {
            isAntiAlias = true
            textSize = tipText
            color = textPrimary.toArgb()
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            textAlign = android.graphics.Paint.Align.CENTER
        }
    }

    fun DrawScope.yFor(level: Double, topPad: Float, usable: Float): Float =
        topPad + (1f - (level / 3.0).coerceIn(0.0, 1.0).toFloat()) * usable

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(140.dp)
            .semantics { contentDescription = daytimeLineDescription(hours) }
            .pointerInput(hours) {
                // Single gesture handler: first touch shows the crosshair; dragging scrubs
                // across hours; lifting the finger clears it.
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val chartW = (size.width - yAxisPx).coerceAtLeast(1f)
                    scrubFrac = ((down.position.x - yAxisPx) / chartW).coerceIn(0f, 1f)
                    var ptr = down
                    while (ptr.pressed) {
                        val event = awaitPointerEvent()
                        ptr = event.changes.firstOrNull() ?: break
                        if (ptr.pressed) {
                            ptr.consume()
                            scrubFrac = ((ptr.position.x - yAxisPx) / chartW).coerceIn(0f, 1f)
                        }
                    }
                    scrubFrac = null
                }
            },
    ) {
        // STATIC base layer — axis + gradient line/fill. `drawWithCache` rebuilds the cached Paths only
        // when the chart's size or `levels` change (the cache block reads neither `scrubFrac`), so a
        // scrub drag never re-walks the run-builder or re-allocates Paths. Same draw order as before.
        Box(
            modifier = Modifier
                .matchParentSize()
                .drawWithCache {
                    val w = size.width
                    val h = size.height
                    val topPad = 8.dp.toPx()
                    val botPad = 8.dp.toPx()
                    val usable = (h - topPad - botPad).coerceAtLeast(1f)

                    // The ramp runs DOWN the chart, not across the day (#2431).
                    //
                    // This was `Brush.horizontalGradient`, the same blue/green/amber ramp the hero
                    // PipBar and the totals bar use. Those are horizontal BARS, where length carries the
                    // value, so a ramp along x is right for them. Here the value is on y, so along x it
                    // coloured by time of day instead: a calm 9pm hour drew amber and a tense 7am one
                    // drew blue. The colour said nothing about the score while looking exactly as though
                    // it did, and it contradicted the 0-1 LOW / 1-2 MEDIUM / 2-3 HIGH legend this screen
                    // prints under the chart. The iOS side moved to a vertical ramp in #2053; this one
                    // never followed.
                    //
                    // `yForC` already maps the 0-3 level onto y, so a vertical ramp over the same band
                    // makes vertical position the level. Amber at the top, blue at the bottom, matching
                    // the gauge higher up this file.
                    //
                    // The bounds are `yForC`'s own, not the whole canvas and not `h - botPad`: the
                    // canvas would sit a pad out from the level it claims at both ends, and `h - botPad`
                    // parts company with `yForC` once `usable` hits its 1px floor on a very short chart.
                    //
                    // The stops are mirrored about the midpoint (`1f - at`), which both flips the ramp
                    // and keeps the fractions. A bare colour list would be spaced EVENLY, tracking
                    // `StressRamp.color` only while the stops sit at 0/0.5/1. That matters because the
                    // lone-hour dot below is coloured by `StressRamp.color(level)` while the line is
                    // coloured by position: mirroring makes the two sample the same ramp at the same
                    // place for any spacing, so reweighting the stops later cannot quietly put the dot
                    // and the line back into disagreement.
                    val levelStops = StressRamp.stops
                        .map { (at, color) -> (1f - at) to color }
                        .reversed()
                        .toTypedArray()
                    val gradient = Brush.verticalGradient(
                        *levelStops,
                        startY = topPad,
                        endY = topPad + usable,
                    )
                    val chartLeft = yAxisPx
                    val chartW = (w - chartLeft).coerceAtLeast(1f)
                    fun xForC(ts: Long): Float = chartLeft + chartW * ((ts - from).toFloat() / span)
                    fun yForC(level: Double): Float =
                        topPad + (1f - (level / 3.0).coerceIn(0.0, 1.0).toFloat()) * usable

                    // Pre-build the gradient line + fill Paths for each contiguous run. The silences between
                    // runs are joined with the dashed estimate, in its own color.
                    data class Run(val fill: Path?, val line: Path?, val dot: Offset?, val dotColor: Color?)
                    val runs = ArrayList<Run>()
                    val joins = ArrayList<Pair<Offset, Offset>>()
                    val measured = drawn.filterNot { it.estimated }
                    var i = 0
                    while (i < measured.size) {
                        var j = i + 1
                        while (j < measured.size && measured[j].ts - measured[j - 1].ts <= StressTrace.COVER_SECONDS) j++
                        val pts = measured.subList(i, j).map { Offset(xForC(it.ts), yForC(it.level)) }
                        if (pts.size >= 2) {
                            val fill = Path().apply {
                                moveTo(pts.first().x, h - botPad)
                                pts.forEach { lineTo(it.x, it.y) }
                                lineTo(pts.last().x, h - botPad)
                                close()
                            }
                            val line = Path().apply {
                                moveTo(pts.first().x, pts.first().y)
                                for (k in 1 until pts.size) lineTo(pts[k].x, pts[k].y)
                            }
                            runs.add(Run(fill, line, null, null))
                        } else {
                            runs.add(Run(null, null, pts.first(), StressRamp.color(measured[i].level)))
                        }
                        if (j < measured.size) joins.add(pts.last() to Offset(xForC(measured[j].ts), yForC(measured[j].level)))
                        i = j
                    }
                    val strokeW = 3.dp.toPx()
                    val dotR = 2.5.dp.toPx()

                    onDrawBehind {
                        if (w <= 0f || h <= 0f) return@onDrawBehind
                        // Y-axis: hairline grid lines + scale labels 0 / 1 / 2 / 3.
                        listOf(0.0, 1.0, 2.0, 3.0).forEach { lvl ->
                            val y = yForC(lvl)
                            if (lvl == DaytimeStress.highBandFloor) drawLine(
                                high.copy(alpha = 0.7f), Offset(chartLeft, y), Offset(w, y), 1.5.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
                            ) else drawLine(color = hairline, start = Offset(chartLeft, y), end = Offset(w, y), strokeWidth = 1.dp.toPx())
                            drawContext.canvas.nativeCanvas.drawText(lvl.toInt().toString(), chartLeft - 8.dp.toPx(), y + axisText * 0.36f, labelPaint)
                        }
                        joins.forEach { (a, b) -> drawEstimate(a, b, estimate, 2.dp.toPx(), h - botPad) }
                        // Gradient line + fill — contiguous runs.
                        runs.forEach { r ->
                            if (r.fill != null) drawPath(r.fill, brush = gradient, alpha = StrandAlpha.chartFillSoft + 0.10f)
                            if (r.line != null) drawPath(r.line, brush = gradient, style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
                            if (r.dot != null && r.dotColor != null) drawCircle(color = r.dotColor, radius = dotR, center = r.dot)
                        }
                    }
                },
        )

        // DYNAMIC overlay — crosshair + dot + tooltip pill, drawn only while the finger is down. A thin
        // Canvas that re-records on each scrub frame; the heavy static Paths above are untouched.
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas
            val frac = scrubFrac ?: return@Canvas

            val topPad = 8.dp.toPx()
            val botPad = 8.dp.toPx()
            val usable = (h - topPad - botPad).coerceAtLeast(1f)
            val chartLeft = yAxisPx
            val chartW = (w - chartLeft).coerceAtLeast(1f)
            val at = from + (frac * span).toLong()
            val pt = drawn.minByOrNull { kotlin.math.abs(it.ts - at) } ?: return@Canvas
            val scrubX = chartLeft + chartW * ((pt.ts - from).toFloat() / span)

            // Dashed vertical crosshair at the selected hour.
            drawLine(
                color = textTertiary,
                start = Offset(scrubX, topPad),
                end = Offset(scrubX, h - botPad),
                strokeWidth = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f)),
            )

            run {
                val lvl = pt.level
                val dotY = yFor(lvl, topPad, usable)
                // Ring dot at the scrubbed point.
                drawCircle(color = if (pt.estimated) estimate else StressRamp.color(lvl), radius = 5.dp.toPx(), center = Offset(scrubX, dotY))
                drawCircle(color = Palette.tipCore, radius = 2.5.dp.toPx(), center = Offset(scrubX, dotY))

                // Tooltip pill: the time and the level.
                val label = (if (pt.estimated) "\u2248 " else "") +
                    "${pointTimeLabel(pt.ts)} · ${oneDecimal(lvl)}"
                val textW = tooltipPaint.measureText(label)
                val pillPad = 10.dp.toPx()
                val pillW = textW + pillPad * 2
                val pillH = tipText * 1.9f
                val pillX = (scrubX - pillW / 2f).coerceIn(chartLeft, w - pillW)
                val pillY = (dotY - pillH - 10.dp.toPx()).coerceAtLeast(topPad)
                drawRoundRect(
                    color = pill,
                    topLeft = Offset(pillX, pillY),
                    size = Size(pillW, pillH),
                    cornerRadius = CornerRadius(pillH / 2),
                )
                drawContext.canvas.nativeCanvas.drawText(label, pillX + pillW / 2f, pillY + pillH * 0.68f, tooltipPaint)
            }
        }
    }
}

private fun daytimeLineDescription(hours: List<DaytimeStress.HourPoint>): String {
    val scored = hours.mapNotNull { p -> p.level?.let { p.hour to it } }
    if (scored.isEmpty()) return "No intraday stress data yet today."
    val parts = scored.map { "${it.first}:00 ${String.format(java.util.Locale.getDefault(), "%.1f", it.second)}" }
    return "Hourly stress today: " + parts.joinToString(", ")
}

/**
 * A passive, in-app nudge to run a Breathe session after a sustained high-stress run. No
 * notification — just a card with a CTA that opens the existing trainer.
 */
@Composable
private fun SustainedBreatheCard(day: DaytimeStress.Result, onBreathe: () -> Unit) {
    NoopCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Overline("Sustained high stress", modifier = Modifier.weight(1f))
                StatePill("${day.sustainedRun}h elevated", tone = StrandTone.Warning, showsDot = true)
            }
            Text(
                uiString(R.string.l10n_stress_screen_your_last_day_sustainedrun_hours_have_194825dd, day.sustainedRun),
                style = NoopType.subhead,
                color = Palette.textSecondary,
            )
            NoopButton(
                text = uiString(R.string.l10n_stress_screen_start_a_breathe_session_9619e5c0),
                leadingIcon = Icons.Filled.Air,
                kind = NoopButtonKind.Primary,
                fullWidth = true,
                onClick = onBreathe,
            )
        }
    }
}

/** "14h" style hour-of-day label, the same as on Today's charts. */
private fun hourLabel(hour: Int): String = "${((hour % 24) + 24) % 24}h"

// MARK: - Empty / loading states

/**
 * The intraday timeline while its read is still running (#2535).
 *
 * Deliberately NOT the same as [StressEmpty]: that one says there is no stress history at all, which is a
 * conclusion. This one says the answer is still being computed, which is what a caller waiting on the
 * thirty-day fold actually needs to see.
 *
 * Keeps the header and the tint [StressDaytimeSection] uses, so the section does not appear out of nowhere
 * when the read lands. The height is approximate, not equal: the real card carries a chart and is taller.
 * Twin of the Swift `daytimeLoading`.
 */
@Composable
private fun StressDaytimeLoading(modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(Metrics.gap)) {
        NoopCard(tint = Palette.stressColor) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    uiString(R.string.l10n_stress_screen_reading_today_s_heart_rate_7491835a),
                    style = NoopType.subhead,
                    color = Palette.textTertiary,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun StressLoading() {
    NoopCard {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                uiString(R.string.l10n_stress_screen_reading_your_heart_rate_variability_and_c0249246),
                style = NoopType.subhead,
                color = Palette.textTertiary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun StressEmpty() {
    DataPendingNote(
        title = uiString(R.string.tuup_stress_empty_title),
        body = uiString(R.string.tuup_stress_empty_body),
    )
}

// MARK: - Stress band

internal enum class StressBand(val title: String, val tone: StrandTone) {
    Low("LOW", StrandTone.Positive),
    Medium("MEDIUM", StrandTone.Warning),
    High("HIGH", StrandTone.Critical);

    companion object {
        /** From the number as shown, one decimal: 0.96 reads "1.0", and "1.0" may not be low here and medium there. */
        fun forScore(score: Double): StressBand = when (kotlin.math.round(score * 10).toInt()) {
            in Int.MIN_VALUE..9 -> Low
            in 10..19 -> Medium
            else -> High
        }
    }
}

// MARK: - Stress ramp (the WHOOP Stress sweep: blue → green → amber)
//
// The Stress screen's one ramp, matching the iOS StressRamp exactly. WHOOP has NO gold:
// calm reads as the link blue, a balanced day as positive green, and a high-stress day as
// warning amber. The PipBar tint, the day autonomic-load line, the Calm/Moderate/High totals
// bar and the trend all sample this SAME ramp, so the colour language is identical across the
// screen. Never the gold or red→green recovery ramp.

internal object StressRamp {
    val CALM = Palette.statusPositive
    val STEADY = Palette.statusWarning
    val TENSE = Palette.effortColor

    /** The 3-stop ramp, evenly spaced (green → amber → orange). */
    val stops: List<Pair<Float, Color>> = listOf(
        0.00f to CALM,
        0.50f to STEADY,
        1.00f to TENSE,
    )

    /** The colour of a 0–3 score's band, the same rule as the card on Today. */
    fun color(score: Double): Color = if (score < 1) CALM else if (score < 2) STEADY else TENSE
}

// MARK: - Trend range (the W/M/3M/6M/1Y/ALL window, mirroring ExploreRange)

internal enum class StressRange(val label: String, val days: Int?) {
    Week("W", 7),
    Month("M", 30),
    Quarter("3M", 90),
    Half("6M", 180),
    Year("1Y", 365),
    All("ALL", null),
}

// MARK: - Stress model (transparent: stored value OR z-score derivation)

// #753: `internal` (was file-private) so Today's pinned Stress card can build the SAME model the detail
// screen shows and read `model.score`, instead of taking the stress series' last banked row. The pinned card
// and the detail page then derive today's score identically (stored row preferred, else live RHR/HRV
// baseline) and refresh on the same data, so the pinned card never lags the detail page (e.g. a stale "2").
// The constructor stays private; only the companion `build` factory is exposed.
internal class StressModel private constructor(
    val day: String,              // the day the score belongs to
    val score: Double,            // 0–3 (today)
    val band: StressBand,
    val explanation: String,
    val rhrToday: Int?,
    val hrvToday: Double?,
    val rhrDelta: Double?,        // today − baseline mean (bpm)
    val hrvDelta: Double?,        // today − baseline mean (ms)
    val fullTrend: List<TrendPoint>, // entire daily proxy history, oldest → newest
    val calmTimeValue: String,
    val calmTimeCaption: String,
    val usingStored: Boolean,     // true when today's value came from the stored series
) {
    data class TrendPoint(val day: String, val value: Double)

    /** The full daily proxy trend, sliced to the selected trailing window (count-based,
     *  matching the day budget). Falls back to ALL when the trailing slice has < 2 points.
     *
     *  #1600: returns the POINTS, not bare values. The chart needs the day beside each value to name
     *  it on the scrub read-out, and deriving the labels from a second call that re-applied this
     *  windowing — including the `size >= 2` fallback — would risk the two lists disagreeing. Charts
     *  drop mismatched selection labels SILENTLY, so that divergence would present as the read-out
     *  simply not working. One list, mapped twice at the call site, cannot desynchronise. */
    fun windowedTrend(range: StressRange): List<TrendPoint> {
        val days = range.days ?: return fullTrend
        val slice = fullTrend.takeLast(days)
        return if (slice.size >= 2) slice else fullTrend
    }

    companion object {
        /** Build from oldest→newest daily metrics plus any stored "stress" series.
         *  Returns null only when there is no usable signal at all. */
        fun build(days: List<DailyMetric>, stored: Map<String, Double>): StressModel? {
            // Carry (#543): today's own row is often vitals-less until the overnight is analyzed —
            // especially right after an app update relaunches and re-runs the pass — so score the NEWEST
            // day that actually carries usable signal (RHR/HRV, or a stored/imported stress value) instead
            // of calibrating, the same last-night carry every other Today vital uses. The predicate mirrors
            // the storedToday||derived gate below, so an imported stress-only latest day is still honored
            // (not skipped). Falls back to the last row when no day has any signal (cold start).
            val idx = days.indexOfLast {
                it.restingHr != null || it.avgHrv != null || stored.containsKey(it.day)
            }.let { if (it >= 0) it else days.size - 1 }
            if (idx < 0) return null   // no days at all
            val today = days[idx]

            // Baseline window: up to 30 days ending the day BEFORE the scored day, so it's measured
            // against its own recent past rather than itself.
            val baseline = if (idx > 0) days.subList(0, idx).takeLast(30) else emptyList()

            val rhrBase = baseline.mapNotNull { it.restingHr?.toDouble() }
            val hrvBase = baseline.mapNotNull { it.avgHrv }

            val meanRHR = mean(rhrBase)
            val sdRHR = std(rhrBase, meanRHR)
            val meanHRV = mean(hrvBase)
            val sdHRV = std(hrvBase, meanHRV)

            val rhrT = today.restingHr?.toDouble()
            val hrvT = today.avgHrv

            val derivedAvailable = (rhrT != null && meanRHR != null) || (hrvT != null && meanHRV != null)
            val storedToday = stored[today.day]
            if (storedToday == null && !derivedAvailable) return null

            val derivedToday: Double? = if (derivedAvailable) {
                squash(rawScore(rhrT, meanRHR, sdRHR, hrvT, meanHRV, sdHRV))
            } else {
                null
            }

            val s = storedToday ?: derivedToday ?: 1.5
            val usingStored = storedToday != null
            val band = StressBand.forScore(s)
            val rhrDelta = if (rhrT != null && meanRHR != null) rhrT - meanRHR else null
            val hrvDelta = if (hrvT != null && meanHRV != null) hrvT - meanHRV else null
            val explanation = explanation(band, rhrDelta, hrvDelta)

            // Full daily proxy history: stored value if present for the day, else the
            // z-score derivation against the SAME baseline so the line is comparable.
            val pts = ArrayList<TrendPoint>()
            for (d in days) {
                val v = stored[d.day]
                if (v != null) {
                    pts.add(TrendPoint(d.day, v.coerceIn(0.0, 3.0)))
                    continue
                }
                val dRHR = d.restingHr?.toDouble()
                val dHRV = d.avgHrv
                if ((dRHR == null || meanRHR == null) && (dHRV == null || meanHRV == null)) continue
                pts.add(TrendPoint(d.day, squash(rawScore(dRHR, meanRHR, sdRHR, dHRV, meanHRV, sdHRV))))
            }

            // "Calm time": share of the last 30 charted days that sat in the LOW band.
            val recent = pts.takeLast(30)
            val calmValue: String
            val calmCaption: String
            if (recent.isEmpty()) {
                calmValue = "—"
                calmCaption = "needs history"
            } else {
                val calm = recent.count { it.value < 1.0 }
                val pct = (calm.toDouble() / recent.size * 100).roundToInt()
                calmValue = "$pct%"
                calmCaption = "low-stress days · ${recent.size}d"
            }

            return StressModel(
                day = today.day,
                score = s,
                band = band,
                explanation = explanation,
                rhrToday = today.restingHr,
                hrvToday = hrvT,
                rhrDelta = rhrDelta,
                hrvDelta = hrvDelta,
                fullTrend = pts,
                calmTimeValue = calmValue,
                calmTimeCaption = calmCaption,
                usingStored = usingStored,
            )
        }

        // MARK: Stress math (pure helpers, ported from StressMath)

        private fun mean(xs: List<Double>): Double? =
            if (xs.isEmpty()) null else xs.sum() / xs.size

        /** Population standard deviation; 0 when there's no spread. */
        private fun std(xs: List<Double>, m: Double?): Double {
            if (m == null || xs.size <= 1) return 0.0
            val v = xs.sumOf { (it - m) * (it - m) } / xs.size
            return sqrt(v)
        }

        /** Combined autonomic z-score. RHR-up and HRV-down both push it positive. */
        private fun rawScore(
            rhrToday: Double?, meanRHR: Double?, sdRHR: Double,
            hrvToday: Double?, meanHRV: Double?, sdHRV: Double,
        ): Double {
            var sum = 0.0
            if (rhrToday != null && meanRHR != null && sdRHR > 0.0001) {
                sum += (rhrToday - meanRHR) / sdRHR        // up = stress
            }
            if (hrvToday != null && meanHRV != null && sdHRV > 0.0001) {
                sum += (meanHRV - hrvToday) / sdHRV        // down = stress
            }
            return sum
        }

        /** Logistic squash of the raw z-sum onto 0–3 (baseline 0 → 1.5). */
        private fun squash(raw: Double): Double =
            (3.0 / (1.0 + exp(-raw))).coerceIn(0.0, 3.0)

        private fun explanation(band: StressBand, rhrDelta: Double?, hrvDelta: Double?): String {
            val rhrUp = (rhrDelta ?: 0.0) > 1.0
            val hrvDn = (hrvDelta ?: 0.0) < -1.0
            val hrvUp = (hrvDelta ?: 0.0) > 1.0
            val rhrDn = (rhrDelta ?: 0.0) < -1.0
            return when (band) {
                StressBand.High -> when {
                    rhrUp && hrvDn -> "Resting HR is elevated and HRV is below your baseline, both classic signs of high activation. Prioritise rest, hydration and an easy day."
                    hrvDn -> "HRV has dropped well below your baseline, pointing to elevated stress or fatigue. Ease off and give your body time to recover."
                    rhrUp -> "Resting heart rate is running high versus your norm. Your body is under load today. Keep effort light."
                    else -> "Your autonomic markers are skewed toward stress today. Treat it as a recovery-focused day."
                }
                StressBand.Medium -> when {
                    rhrUp || hrvDn -> "Slightly off baseline (${if (rhrUp) "resting HR is a touch high" else "HRV is a little low"}), so you're moderately activated. Nothing alarming; just don't overreach."
                    else -> "You're sitting around your typical autonomic baseline: moderate stress, a normal, balanced day."
                }
                StressBand.Low -> when {
                    rhrDn && hrvUp -> "Resting heart rate is low and HRV is up. Your nervous system looks well-recovered and calm. A great day to push if you want to."
                    hrvUp -> "HRV is above baseline, a sign of a relaxed, well-recovered nervous system. Stress is low."
                    else -> "Resting heart rate and HRV are sitting at or below baseline: low physiological stress. You're in a calm, recovered state."
                }
            }
        }
    }
}
