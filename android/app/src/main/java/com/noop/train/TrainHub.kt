package com.noop.train

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.noop.NoopApplication
import com.noop.analytics.Calories
import com.noop.analytics.StrainScorer
import com.noop.ble.WhoopModel
import com.noop.data.HrSample
import com.noop.data.WhoopDatabase
import com.noop.data.WorkoutRow
import com.noop.ui.NoopPrefs
import com.noop.ui.ProfileStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the end screen shows beside the sets themselves. */
data class Finished(
    val workout: DoneWorkout,
    val heart: List<HrSample>,
    val averageHr: Int?,
    val peakHr: Int?,
    val effort: Double?,
    val calories: Double?,
    val records: List<NewRecord>,
)

/** The strap during a workout, as far as the screen needs to know. */
data class StrapView(
    val connected: Boolean = false,
    /** Movement is arriving, so the next set will be counted. */
    val counting: Boolean = false,
    val heart: Int? = null,
)

/**
 * Runs the strength workout. It lives with the app and not with a screen, so the workout goes on when the phone is
 * locked: the strap's double tap, the rest clock and the notification all come through here. Main thread only,
 * except where it says otherwise.
 */
class TrainHub(private val app: NoopApplication) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = app.getSharedPreferences("tup_train", Context.MODE_PRIVATE)
    val store = TrainStore(WhoopDatabase.get(app).liftDao())

    private val _session = MutableStateFlow<Session?>(null)
    val session: StateFlow<Session?> = _session.asStateFlow()
    private val _strap = MutableStateFlow(StrapView())
    val strap: StateFlow<StrapView> = _strap.asStateFlow()
    private val _finished = MutableStateFlow<Finished?>(null)
    val finished: StateFlow<Finished?> = _finished.asStateFlow()
    /** Taps felt while the test screen is open. */
    private val _testTaps = MutableStateFlow(0)
    val testTaps: StateFlow<Int> = _testTaps.asStateFlow()

    private val motion = MotionBuffer()
    private val heart = ArrayList<HrSample>()
    private var ticker: Job? = null
    private var testing = false
    private var loading: Job? = null
    private val settings get() = store.data.value.settings

    /** Reads everything the tab needs, and picks up a workout that was running when the app was closed. */
    fun prepare() {
        if (loading == null) {
            loading = scope.launch {
                withContext(Dispatchers.IO) { runCatching { store.load() }; runCatching { Exercises.load(app) } }
            }
        }
        restore()
    }

    fun restore() {
        if (_session.value != null) return
        val saved = Session.fromJson(prefs.getString(KEY_SESSION, null)) ?: return
        begin(saved)
        prepare()
    }

    // MARK: Running a workout

    fun start(plan: Plan) {
        if (_session.value != null) return
        val catalog = Exercises.catalog ?: return
        val now = System.currentTimeMillis()
        val items = plan.items.mapNotNull { p -> catalog[p.exercise]?.let { liveItem(it, p) } }
        heart.clear()
        begin(Session(TrainStore.newId(), plan.id.ifEmpty { null }, plan.name, now, items))
    }

    fun liveItem(e: Exercise, p: PlanItem): LiveItem {
        val from = TrainMath.suggest(store.data.value.workouts, e, p, settings.weightStep)
        return LiveItem(e.id, p.sets, p.low, p.high, p.rest, e.timed, from.weight, from.reps)
    }

    private fun begin(session: Session) {
        _finished.value = null
        put(session)
        motion.clear()
        app.linkKeeper.setTraining(true)
        app.ble.setWorkoutHeart(true)
        listen()
        ticker?.cancel()
        ticker = scope.launch { while (isActive) { tick(System.currentTimeMillis()); delay(1_000L) } }
        TrainService.start(app)
    }

    fun change(edit: (Session, Long) -> Session) {
        val s = _session.value ?: return
        put(edit(s, System.currentTimeMillis()))
    }

    private fun put(s: Session?) {
        if (s == _session.value) return
        _session.value = s
        prefs.edit().apply { if (s == null) remove(KEY_SESSION) else putString(KEY_SESSION, s.toJson()) }.apply()
    }

    /** A set is done, by tap or by button. The count arrives a moment later, once the last movement is in. */
    fun setDone() {
        val before = _session.value ?: return
        val item = before.item ?: return
        val now = System.currentTimeMillis()
        val after = before.setDone(now)
        put(after)
        if (!settings.countReps || item.timed) return
        val from = maxOf(before.done.lastOrNull()?.end ?: before.startedAt, now - MAX_SET_MS)
        scope.launch {
            delay(LAST_PACKET_MS)
            val counted = withContext(Dispatchers.Default) {
                motion.since(from)?.let { runCatching { RepCounter.count(it) }.getOrNull() }
            } ?: return@launch
            if (counted.reps < FEWEST_REPS) return@launch
            val s = _session.value ?: return@launch
            val at = s.done.indexOfLast { it.end == now }
            // Whoever already typed the number knows better.
            if (at >= 0 && s.done[at].assumed) put(s.counted(at, counted.reps))
        }
    }

    private fun tapped() {
        if (testing) {
            _testTaps.value += 1
            app.ble.buzz(1)
            return
        }
        val s = _session.value ?: return
        if (!settings.doubleTap || !s.acceptsTap(System.currentTimeMillis())) return
        app.ble.buzz(1)
        setDone()
    }

    private fun tick(now: Long) {
        val s = _session.value ?: return
        val live = app.ble.state.value
        val bpm = live.heartRate.takeIf { live.connected }
        if (bpm != null && bpm > 0 && heart.lastOrNull()?.ts != now / 1000L) {
            heart += HrSample(deviceId = app.activeDeviceId, ts = now / 1000L, bpm = bpm)
        }
        if (settings.countReps && now / 1000L % 3 == 0L) app.ble.keepWorkoutMotion()
        _strap.value = StrapView(live.connected, settings.countReps && now - motion.lastAt() < COUNTING_MS, bpm)
        if (s.phase == Phase.REST && now >= s.restEnd) {
            put(s.startSet(s.restEnd))
            if (settings.buzzStrap) app.ble.buzz(3)
            if (settings.buzzPhone) vibrate()
        }
        if (now - s.lastActivity > FORGOTTEN_MS) finish(forgotten = true)
    }

    fun discard() = end()

    /** Saves the workout. Without a single set there is nothing to save. */
    fun finish(forgotten: Boolean = false) {
        val s = _session.value ?: return
        if (s.done.isEmpty()) { end(); return }
        val endMs = if (forgotten) s.done.last().end else System.currentTimeMillis()
        val samples = heart.filter { it.ts <= endMs / 1000L }
        end()
        scope.launch {
            val done = finishedWorkout(s, endMs)
            val catalog = withContext(Dispatchers.IO) { Exercises.load(app) }
            val before = store.data.value.workouts
            store.saveWorkout(done, sportOf(done, catalog), catalog)
            val result = withContext(Dispatchers.IO) { runCatching { score(done, samples, catalog, before) }.getOrNull() }
            _finished.value = result ?: Finished(done, samples, null, null, null, null, TrainMath.records(before, done.sets, catalog))
            // The strap kept its history to itself during the workout.
            app.ble.syncNow()
        }
    }

    private fun end() {
        put(null)
        ticker?.cancel()
        ticker = null
        app.ble.stopWorkoutMotion()
        app.ble.setWorkoutHeart(false)
        if (!testing) app.ble.onDoubleTap = null
        app.ble.onMotionFrame = null
        motion.clear()
        _strap.value = StrapView()
        TrainService.stop(app)
        app.linkKeeper.setTraining(false)
    }

    fun clearFinished() { _finished.value = null }

    private suspend fun score(w: DoneWorkout, live: List<HrSample>, catalog: Exercises.Catalog, before: List<DoneWorkout>): Finished {
        val device = app.activeDeviceId
        val stored = app.repository.hrSamplesUnion(device, w.start, w.end)
        val hr = if (stored.size > live.size) stored else live
        val profile = ProfileStore.from(app)
        val resting = app.repository.days(device).lastOrNull { it.restingHr != null }?.restingHr?.toDouble() ?: StrainScorer.defaultRestingHR
        val enough = hr.size >= 2
        val effort = if (enough) StrainScorer.strain(
            hr, maxHR = profile.hrMax.toDouble(), restingHR = resting, method = NoopPrefs.effortMethod(app), sex = profile.sex,
        ) else null
        val calories = if (enough) {
            Calories.estimateBoutCalories(hr, profile.toUserProfile(), profile.hrMax.toDouble(), resting).first.takeIf { it > 0 }
        } else null
        val average = if (enough) hr.sumOf { it.bpm } / hr.size else null
        val peak = if (enough) hr.maxOf { it.bpm } else null
        app.repository.upsertWorkouts(
            listOf(
                WorkoutRow(
                    deviceId = device, startTs = w.start, endTs = w.end, sport = sportOf(w, catalog), source = "manual",
                    durationS = (w.end - w.start).toDouble(), energyKcal = calories, avgHr = average, maxHr = peak, strain = effort,
                ),
            ),
        )
        if (live.isNotEmpty()) runCatching { app.repository.insertHr(live) }
        if (NoopPrefs.historyHasHeartRate(app) && hr.size < (w.end - w.start) * FULL_COVERAGE) NoopPrefs.awaitStrapHistory(app, w.start)
        return Finished(w, hr, average, peak, effort, calories, TrainMath.records(before, w.sets, catalog))
    }

    /** Opens a finished workout again, from what is stored. */
    suspend fun review(w: DoneWorkout): Finished = withContext(Dispatchers.IO) {
        val catalog = Exercises.load(app)
        val device = app.activeDeviceId
        val hr = app.repository.hrSamplesUnion(device, w.start, w.end)
        val row = app.repository.workoutsUnion(device, w.start, w.start).firstOrNull { it.startTs == w.start }
        val before = store.data.value.workouts.filter { it.start < w.start }
        Finished(w, hr, row?.avgHr ?: hr.takeIf { it.size > 1 }?.let { all -> all.sumOf { it.bpm } / all.size }, row?.maxHr ?: hr.maxOfOrNull { it.bpm }, row?.strain, row?.energyKcal, TrainMath.records(before, w.sets, catalog))
    }

    /** The Effort of each finished workout that has one, by its start. */
    suspend fun efforts(): Map<Long, Double> = withContext(Dispatchers.IO) {
        val all = store.data.value.workouts
        if (all.isEmpty()) return@withContext emptyMap()
        val starts = all.mapTo(HashSet()) { it.start }
        app.repository.workoutsUnion(app.activeDeviceId, starts.min(), starts.max())
            .filter { it.startTs in starts }.mapNotNull { r -> r.strain?.let { r.startTs to it } }.toMap()
    }

    fun delete(w: DoneWorkout) {
        scope.launch {
            withContext(Dispatchers.IO) {
                app.repository.workoutsUnion(app.activeDeviceId, w.start, w.start)
                    .filter { it.startTs == w.start && it.source == "manual" }.forEach { app.repository.deleteWorkout(it) }
            }
            store.deleteWorkout(w.id)
        }
    }

    fun edit(block: suspend TrainStore.() -> Unit) { scope.launch { store.block() } }

    // MARK: The strap

    private fun listen() {
        app.ble.onDoubleTap = ::tapped
        app.ble.onMotionFrame = { frame -> MotionReader.read(frame)?.let { motion.add(it, System.currentTimeMillis()) } }
    }

    fun testTaps(on: Boolean) {
        testing = on
        _testTaps.value = 0
        app.ble.onDoubleTap = if (on || _session.value != null) ::tapped else null
    }

    /** Only the WHOOP 4.0 sends movement this way. */
    val canCount: Boolean get() = NoopPrefs.lastDevice(app)?.second.let { it == null || it == WhoopModel.WHOOP4 }

    private fun vibrate() {
        val v = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION") app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } ?: return
        val pattern = VibrationEffect.createWaveform(longArrayOf(0, 350, 150, 350), -1)
        runCatching {
            // As an alarm: with the screen off Android drops other vibrations of an app that is not in front.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                v.vibrate(pattern, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(pattern, android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ALARM).build())
            }
        }
    }

    companion object {
        private const val KEY_SESSION = "session"
        private const val MAX_SET_MS = 4 * 60_000L
        private const val LAST_PACKET_MS = 1_300L
        private const val COUNTING_MS = 8_000L
        private const val FEWEST_REPS = 3
        private const val FORGOTTEN_MS = 45 * 60_000L
        private const val FULL_COVERAGE = 0.9

        fun sportOf(w: DoneWorkout, catalog: Exercises.Catalog): String {
            val all = w.sets.mapNotNull { catalog[it.exercise] }
            return if (all.isNotEmpty() && all.all { it.calisthenics }) "Calisthenics" else "Strength"
        }

        internal fun finishedWorkout(s: Session, endMs: Long): DoneWorkout {
            val seen = HashMap<String, Int>()
            return DoneWorkout(
                s.id, s.planId, s.name, s.startedAt / 1000L, maxOf(endMs, s.startedAt + 1000L) / 1000L,
                s.done.mapIndexed { i, d ->
                    val id = s.items[d.item].exercise
                    val n = (seen[id] ?: 0) + 1
                    seen[id] = n
                    DoneSet(id, n, d.weight, d.reps, d.start / 1000L, d.end / 1000L, s.done.getOrNull(i + 1)?.let { ((it.start - d.end) / 1000L).toInt().coerceAtLeast(0) })
                },
            )
        }
    }
}
