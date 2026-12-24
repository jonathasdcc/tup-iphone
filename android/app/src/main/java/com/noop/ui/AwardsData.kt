package com.noop.ui

import com.noop.NoopApplication
import com.noop.analytics.Awards
import com.noop.analytics.Awards.Award
import com.noop.analytics.BeforeTheApp
import com.noop.analytics.DayMetrics
import com.noop.analytics.HealthSigns
import com.noop.analytics.MorningCheck
import com.noop.data.DailyMetric
import com.noop.data.MetricSeriesRow
import com.noop.data.SleepSession
import com.noop.train.DoneWorkout
import com.noop.train.Exercises
import com.noop.train.TrainMath
import com.noop.widget.StressWidgetProducer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// Gathers the days for com.noop.analytics.Awards and keeps what was earned. An award is written down on the
// day it was reached and never taken back, even if a later calculation would no longer give it.

/** How much of an earned award the person has seen. */
internal enum class AwardSeen { NEW, SHOWN, VISITED }

internal data class AwardItem(val award: Award, val value: Int, val on: LocalDate? = null, val seen: AwardSeen = AwardSeen.VISITED) {
    val earned get() = on != null
    val left get() = (award.target - value).coerceAtLeast(0)
    val fraction get() = if (earned) 1f else value.toFloat() / award.target
    val secret get() = !earned && award.family == Awards.Family.SURPRISE
}

internal data class AwardsRead(val all: List<AwardItem>, val training: Boolean) {
    /** Training awards exist only while its tab is on. */
    val items = if (training) all else all.filter { it.award.family != Awards.Family.TRAINING }
    val earned get() = items.count { it.earned }
    val fresh get() = items.filter { it.earned && it.seen == AwardSeen.NEW }
    val unvisited get() = items.any { it.earned && it.seen != AwardSeen.VISITED }

    /** The ones under way with the least missing. */
    val closest get() = items.filter { !it.earned && !it.secret && it.value > 0 && it.left > 0 && it.award.target > 1 }.sortedByDescending { it.fraction }.take(3)

    /** What comes after [a] in its own collection. */
    fun after(a: Award): AwardItem? = items.filter { it.award.family == a.family && !it.earned && !it.secret && it.award.target > 1 && it.award.counts == a.counts }
        .let { rest -> rest.firstOrNull { it.award > a } ?: rest.firstOrNull() }
}

/** Keeps the earned day already written; anything newly reached comes in as new. */
internal fun withKept(now: List<Awards.Progress>, kept: Map<Award, Pair<LocalDate, AwardSeen>>): List<AwardItem> = now.map { p ->
    val old = kept[p.award]
    when {
        old != null -> AwardItem(p.award, p.award.target, old.first, old.second)
        p.on != null -> AwardItem(p.award, p.award.target, p.on, AwardSeen.NEW)
        else -> AwardItem(p.award, p.value)
    }
}

/** Finished workouts, oldest first, each judged against the ones before it. */
internal fun gymWorkouts(all: List<DoneWorkout>, catalog: Exercises.Catalog, zone: ZoneId): List<Awards.Workout> {
    val done = all.filter { it.sets.isNotEmpty() }.sortedBy { it.start }
    var beaten = false
    return done.mapIndexed { i, w ->
        val record = !beaten && TrainMath.records(done.subList(0, i), w.sets, catalog).isNotEmpty()
        beaten = beaten || record
        Awards.Workout(
            w.day(zone), Instant.ofEpochSecond(w.start).atZone(zone).hour, gym = true, kg = TrainMath.volume(w, catalog),
            record = record, groups = TrainMath.credit(TrainMath.pairs(listOf(w), catalog)).filterValues { it.total > 0 }.keys,
        )
    }
}

internal object AwardsStore {
    private const val SOURCE = "tuup-award"
    private const val ALL = "0000-00-00"
    private const val END = "9999-99-99"

    /** A day this old no longer changes, so its minutes are not looked at again. */
    private const val SETTLED_DAYS = 7L

    /** Reading a day's stress takes a moment, so an old history is worked through a few days at a time. */
    private const val STRESS_AT_ONCE = 8
    private const val STRESS_HALF_HOURS = 16
    private const val CALM_SHARE = 0.85

    /** Nights the usual is learned from, with room for gaps. */
    private const val USUAL_WINDOW = 120

    private val _items = MutableStateFlow<List<AwardItem>?>(null)
    val items: StateFlow<List<AwardItem>?> = _items
    private val lock = Mutex()

    suspend fun refresh(vm: AppViewModel) = lock.withLock {
        withContext(Dispatchers.Default) {
            try {
                val today = logicalDayNow()
                val now = withKept(Awards.all(facts(vm, today)), kept(vm))
                keep(vm, now.filter { it.earned && it.seen == AwardSeen.NEW })
                _items.value = now
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                // Nothing is lost: the page keeps the last reading and the next opening tries again.
                android.util.Log.w("Awards", "read: $e")
            }
        }
    }

    suspend fun mark(vm: AppViewModel, awards: List<AwardItem>, seen: AwardSeen) = lock.withLock {
        val moved = awards.filter { it.earned && it.seen < seen }.map { it.copy(seen = seen) }
        if (moved.isEmpty()) return@withLock
        val by = moved.associateBy { it.award }
        _items.update { all -> all?.map { by[it.award] ?: it } }
        withContext(Dispatchers.IO) { keep(vm, moved) }
    }

    private suspend fun keep(vm: AppViewModel, items: List<AwardItem>) {
        if (items.isNotEmpty()) vm.repo.upsertMetricSeries(items.map { MetricSeriesRow(SOURCE, it.on.toString(), it.award.key, it.seen.ordinal.toDouble()) })
    }

    private suspend fun kept(vm: AppViewModel): Map<Award, Pair<LocalDate, AwardSeen>> {
        val keys = vm.repo.metricKeys(SOURCE).toSet()
        return Award.entries.filter { it.key in keys }.mapNotNull { a ->
            vm.repo.metricSeries(SOURCE, a.key, ALL, END).minByOrNull { it.day }?.let { r ->
                a to (LocalDate.parse(r.day) to (AwardSeen.entries.getOrNull(r.value.toInt()) ?: AwardSeen.VISITED))
            }
        }.toMap()
    }

    private suspend fun facts(vm: AppViewModel, today: LocalDate): Awards.Facts {
        val repo = vm.repo
        val id = vm.activeStrapId
        val app = vm.getApplication<NoopApplication>()
        val zone = ZoneId.systemDefault()
        val start = BeforeTheApp.start(repo, TrendsStore.zoneOffsetNow())
        fun shown(day: String) = day <= today.toString() && start?.hides(day) != true
        suspend fun series(k: String) = repo.resolvedSeries(k, "my-whoop", ALL, END, strapDeviceId = id).values.associate { it.first to it.second }

        val merged = repo.daysMerged(id).filter { shown(it.day) }.associateBy { it.day }
        val own = repo.computedDailyUnion(id, ALL, END).filter { shown(it.day) && it.deviceId.endsWith("-noop") }.associateBy { it.day }
        val need = series("sleep_need_min")
        val estimated = series("steps_est")
        val sessions = repo.allSleepSessionsUnion(id)
        val main = sessions.filter { it.endTs - it.effectiveStartTs >= 3 * 3_600L }
            .groupBy { Instant.ofEpochSecond(it.endTs).atZone(zone).toLocalDate() }.mapValues { (_, s) -> s.maxBy { it.endTs - it.effectiveStartTs } }
        val answers = repo.journal(JOURNAL_DEVICE_ID, ALL, END).filter { it.question in MorningCheck.questions }
            .groupBy({ it.day }, { MorningCheck.questions.indexOf(it.question) to it.answeredYes }).mapValues { it.value.toMap() }
        val minutes = minutes(vm, own.keys.map(LocalDate::parse).sorted(), main, sessions, today, zone)
        // Each night against the ones before it, the way the Health page does.
        val nights = (merged + own).values.sortedBy { it.day }
        val signs = HashMap<String, List<HealthSigns.Reading>>()
        nights.forEachIndexed { i, row -> if (row.day in own) signs[row.day] = HealthSigns.night(row, nights.subList((i - USUAL_WINDOW).coerceAtLeast(0), i + 1)) }

        val all = (merged.keys + answers.keys.filter(::shown) + own.keys).sorted()
        val days = all.map { key ->
            val day = LocalDate.parse(key)
            val m: DailyMetric? = merged[key]
            val o: DailyMetric? = own[key]
            val read = signs[key].orEmpty().associateBy { it.sign }
            val aim = optimalStrainRange(m?.recovery)
            Awards.Day(
                day,
                worn = o != null && (o.strain != null || (o.totalSleepMin ?: 0.0) > 0),
                ownNight = o != null && (o.totalSleepMin ?: 0.0) > 0,
                recovery = m?.recovery,
                sleepMin = m?.totalSleepMin,
                needMin = m?.sleepNeedMin ?: need[key]?.takeIf { it > 0 } ?: 480.0,
                deepMin = m?.deepMin,
                // Counted from noon, so going to bed after midnight is later, not earlier.
                bedMin = main[day]?.let { s -> Instant.ofEpochSecond(s.effectiveStartTs).atZone(zone).let { (it.hour * 60 + it.minute + 720) % 1_440 } },
                resting = o?.restingHr?.toDouble(),
                restingUsual = read[HealthSigns.Sign.RESTING]?.usual,
                hrv = o?.avgHrv,
                hrvUsual = read[HealthSigns.Sign.HRV]?.usual,
                signsNormal = read.size == HealthSigns.Sign.entries.size && read.values.all { it.level == HealthSigns.Level.NORMAL },
                calmestEarly = minutes.early[key] == 1.0,
                steps = (o?.steps?.takeIf { it > 0 } ?: estimated[key]?.toInt()),
                effort = m?.strain?.let { UnitFormatter.effortValue(it, EffortScale.WHOOP) },
                aim = aim?.let { it.low.toDouble()..it.high.toDouble() },
                strong = minutes.strong[key],
                answers = answers[key].orEmpty(),
                calm = minutes.calm[key] == 1.0,
            )
        }

        val hub = app.training
        if (!hub.store.data.value.ready) hub.store.load()
        val gym = gymWorkouts(hub.store.data.value.workouts, Exercises.load(app), zone)
        val from = own.keys.minOrNull()?.let { LocalDate.parse(it).atStartOfDay(zone).toEpochSecond() }
        // Other workouts only matter by their hour. What the app only guessed at is not one.
        val others = if (from == null) emptyList() else repo.workoutsUnion(id, from, System.currentTimeMillis() / 1000).filter { it.sport != "detected" }
            .map { w -> Instant.ofEpochSecond(w.startTs).atZone(zone).let { Awards.Workout(it.toLocalDate(), it.hour, gym = false) } }

        val profile = ProfileStore.from(app)
        val ownNights = own.values.filter { it.restingHr != null }.map { it.day }.sorted()
        val settledFrom = ownNights.getOrNull(BODY_AGE_NIGHTS - 1)
        val younger = if (settledFrom == null) emptyMap() else repo.metricSeries(TrendsStore.SOURCE, TrendsStore.KEY_BODY_AGE, settledFrom, today.toString())
            .associate { LocalDate.parse(it.day) to profile.age - it.value }
        return Awards.Facts(today, days, gym + others, profile.heightCm, newYears(vm, own.keys, today, zone), younger, zone)
    }

    /** The strap on a quarter of an hour before midnight and a quarter of an hour after it. */
    private suspend fun newYears(vm: AppViewModel, own: Set<String>, today: LocalDate, zone: ZoneId): Set<LocalDate> {
        val first = own.minOrNull()?.let(LocalDate::parse) ?: return emptySet()
        return (first.year + 1..today.year).map { LocalDate.of(it, 1, 1) }.filterTo(HashSet()) { d ->
            val midnight = d.atStartOfDay(zone).toEpochSecond()
            val heart = vm.repo.hrBucketsUnion(vm.activeStrapId, midnight - 900, midnight + 900, 60)
            heart.any { it.bucket < midnight } && heart.any { it.bucket >= midnight }
        }
    }

    private class Minutes(val strong: Map<String, Int>, val early: Map<String, Double>, val calm: Map<String, Double>)

    /** What needs the strap's own minutes. Each day is worked out once and kept. */
    private suspend fun minutes(
        vm: AppViewModel, days: List<LocalDate>, main: Map<LocalDate, SleepSession>, sessions: List<SleepSession>, today: LocalDate, zone: ZoneId,
    ): Minutes {
        val repo = vm.repo
        val id = vm.activeStrapId
        val zones = ProfileStore.from(vm.getApplication()).hrZoneSet
        val asleep = sessions.map { it.effectiveStartTs..it.endTs }
        suspend fun saved(key: String) = repo.metricSeries(TrendsStore.SOURCE, key, ALL, END).associate { it.day to it.value }.toMutableMap()
        val strongMark = saved("strong_mark")
        val moderate = saved("strong_moderate")
        val vigorous = saved("strong_vigorous")
        val early = saved("low_early")
        val earlyMark = saved("low_mark")
        val calm = saved("calm_day")
        val calmMark = saved("calm_mark")
        val strong = HashMap<String, Int>()
        var stressLeft = STRESS_AT_ONCE

        for (d in days.asReversed()) {
            val key = d.toString()
            val from = d.atStartOfDay(zone).toEpochSecond()
            val end = minOf(d.plusDays(1).atStartOfDay(zone).toEpochSecond(), System.currentTimeMillis() / 1000)
            val settled = d < today.minusDays(SETTLED_DAYS)

            val s = when {
                settled && key in strongMark -> moderate[key]?.takeIf { it >= 0 }?.let { DayMetrics.Strong(it.toInt(), vigorous[key]?.toInt() ?: 0) }
                d == today -> repo.hrBucketsUnion(id, from, end, 60).takeIf { it.isNotEmpty() }?.let { DayMetrics.strong(it, zones) }
                else -> TrendsStore.pastStrong(vm, id, d, from, end, zones)
            }
            if (s != null) strong[key] = s.points

            main[d]?.let { night ->
                if (settled && key in earlyMark) return@let
                val a = night.effectiveStartTs - 16 * 3_600L
                val mark = "${repo.hrUnionFingerprint(id, a, night.endTs)}|${night.effectiveStartTs}|${night.endTs}".hashCode().toDouble()
                if (earlyMark[key] == mark) return@let
                val low = DayMetrics.night(repo.hrBucketsUnion(id, a, night.endTs, 60), night.effectiveStartTs, night.endTs, asleep, zones)?.lowSec
                early[key] = if (low == null) -1.0 else if (low < (night.effectiveStartTs + night.endTs) / 2) 1.0 else 0.0
                repo.upsertMetricSeries(listOf(MetricSeriesRow(TrendsStore.SOURCE, key, "low_early", early.getValue(key)), MetricSeriesRow(TrendsStore.SOURCE, key, "low_mark", mark)))
            }

            if (d == today || settled && key in calmMark || stressLeft == 0) continue
            val mark = repo.hrUnionFingerprint(id, from, end - 1).hashCode().toDouble()
            if (calmMark[key] == mark) continue
            stressLeft--
            val levels = StressWidgetProducer.todayCurve(repo, id, NoopPrefs.stressPersonalBaseline(vm.getApplication()), nowSeconds = end - 1, zone = zone)
                ?.points?.mapNotNull { it.level } ?: continue
            calm[key] = if (levels.size >= STRESS_HALF_HOURS && levels.count { it < 1.0 } >= levels.size * CALM_SHARE) 1.0 else 0.0
            repo.upsertMetricSeries(listOf(MetricSeriesRow(TrendsStore.SOURCE, key, "calm_day", calm.getValue(key)), MetricSeriesRow(TrendsStore.SOURCE, key, "calm_mark", mark)))
        }
        return Minutes(strong, early, calm)
    }
}
