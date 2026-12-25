package com.noop.ui

import android.content.Context
import com.noop.analytics.BeforeTheApp
import com.noop.analytics.BodyAge
import com.noop.analytics.DayMetrics
import com.noop.analytics.EffectRanker
import com.noop.analytics.HealthSigns
import com.noop.analytics.HrZoneSet
import com.noop.analytics.MorningCheck
import com.noop.analytics.SleepContext
import com.noop.analytics.TrendCompare
import com.noop.analytics.VitalityEngine
import com.noop.data.DailyMetric
import com.noop.data.HrBucket
import com.noop.data.MetricSeriesRow
import com.noop.data.SleepSession
import com.noop.data.WhoopRepository
import com.noop.data.WorkoutRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

// Everything the Trends tab and the pages it opens draw, gathered in one place. Reads the store, hands the
// maths to com.noop.analytics and keeps the result, so opening a page from the tab shows it at once.

/** The six figures Trends compares, with what counts as a change worth mentioning. */
internal enum class Figure(val rule: TrendCompare.Rule) {
    RECOVERY(TrendCompare.Rule(true, 2.0)),
    SLEEP(TrendCompare.Rule(true, 10.0)),
    HRV(TrendCompare.Rule(true, 2.0)),
    RESTING(TrendCompare.Rule(false, 1.0)),
    STEPS(TrendCompare.Rule(true, 500.0)),
    REGULARITY(TrendCompare.Rule(true, 3.0)),
}

internal enum class TrendsPeriod { WEEK, MONTH }

/** One figure over the chosen period: its mean, the change against the period before, and what is usual. */
internal data class FigureRead(val figure: Figure, val now: Double?, val change: TrendCompare.Change?, val usual: TrendCompare.Usual?)

internal data class TrendsRead(val figures: List<FigureRead>) {
    private fun of(v: TrendCompare.Verdict) =
        figures.filter { it.change?.verdict == v }.sortedByDescending { it.change!!.weight }
    val better get() = of(TrendCompare.Verdict.BETTER)
    val same get() = of(TrendCompare.Verdict.SAME)
    val worse get() = of(TrendCompare.Verdict.WORSE)
    val compared get() = better.size + same.size + worse.size
}

internal const val USUAL_DAYS = 90L

/** Steps of a day still running would always look like a drop, so today is left out of them. */
internal fun trendsRead(series: Map<Figure, Map<String, Double>>, today: LocalDate, period: TrendsPeriod): TrendsRead {
    val month = YearMonth.from(today)
    val (nowDays, beforeDays) = when (period) {
        TrendsPeriod.WEEK -> today.minusDays(6)..today to today.minusDays(13)..today.minusDays(7)
        TrendsPeriod.MONTH -> month.atDay(1)..today to month.minusMonths(1).let { it.atDay(1)..it.atEndOfMonth() }
    }
    return TrendsRead(Figure.entries.map { f ->
        val all = series[f].orEmpty()
        fun within(r: ClosedRange<LocalDate>) = all.filterKeys {
            it >= r.start.toString() && it <= r.endInclusive.toString() && (f != Figure.STEPS || it != today.toString())
        }.toSortedMap().values.toList()
        val now = within(nowDays)
        val before = within(beforeDays)
        // Regularity already describes seven nights, so a week is read at its last night, not averaged again.
        val change = if (f == Figure.REGULARITY && period == TrendsPeriod.WEEK) {
            if (now.isEmpty() || before.isEmpty()) null else TrendCompare.change(before.last(), now.last(), f.rule)
        } else TrendCompare.compare(before, now, f.rule)
        FigureRead(f, change?.now ?: now.takeIf { it.isNotEmpty() }?.average(), change, usualFor(all, today, f))
    })
}

internal fun usualFor(all: Map<String, Double>, today: LocalDate, f: Figure): TrendCompare.Usual? {
    val from = today.minusDays(USUAL_DAYS).toString()
    return TrendCompare.usual(all.filterKeys { it >= from && it <= today.toString() && (f != Figure.STEPS || it != today.toString()) }.values.toList())
}

/** The six personal bests. */
internal enum class RecordKind(val higher: Boolean) { SLEEP(true), RECOVERY(true), RESTING(false), HRV(true), STEPS(true), EFFORT(true) }

internal data class PersonalRecord(val kind: RecordKind, val best: TrendCompare.Best, val thisMonth: Boolean)

/** A best is news only once there are two weeks behind it; before that every day would be one. */
internal const val RECORD_MIN_DAYS = 14

internal fun recordsOf(byKind: Map<RecordKind, Map<String, Double>>, today: LocalDate): List<PersonalRecord> {
    val month = YearMonth.from(today).toString()
    return RecordKind.entries.mapNotNull { k ->
        val days = byKind[k].orEmpty().filterKeys { it <= today.toString() }
        val best = TrendCompare.best(days, k.higher) ?: return@mapNotNull null
        PersonalRecord(k, best, days.size >= RECORD_MIN_DAYS && best.day.startsWith(month))
    }
}

/** Something this person does, and how many Recovery points go with it. [name] is a journal question when [auto] is null. */
internal data class Helper(val auto: AutoHabit?, val name: String, val delta: Double)

internal enum class AutoHabit { MORE_SLEEP, EARLY_BED, MORE_STEPS, HARD_DAY }

internal const val HELP_DAYS = 28

/** Habits the app can see by itself, split at the person's own middle day, and the ones answered each morning. */
internal fun helpers(
    recovery: Map<String, Double>, sleep: Map<String, Double>, bedtime: Map<String, Double>,
    steps: Map<String, Double>, effort: Map<String, Double>,
    habits: List<MorningCheck.Habit>,
): List<Helper> {
    fun split(auto: AutoHabit, values: Map<String, Double>, high: Boolean, nextDay: Boolean): Helper? {
        val sorted = values.values.sorted()
        if (sorted.size < HELP_DAYS || recovery.size < HELP_DAYS) return null
        val mid = sorted[sorted.size / 2]
        fun key(d: String) = if (nextDay) LocalDate.parse(d).plusDays(1).toString() else d
        val with = values.filterValues { if (high) it >= mid else it < mid }.keys.mapTo(HashSet(), ::key)
        val without = values.keys.mapTo(HashSet(), ::key) - with
        val e = EffectRanker.effect(with, without, recovery, auto.name, "recovery") ?: return null
        return if (e.significant) Helper(auto, auto.name, e.delta) else null
    }
    val own = listOfNotNull(
        split(AutoHabit.MORE_SLEEP, sleep, high = true, nextDay = false),
        split(AutoHabit.EARLY_BED, bedtime, high = false, nextDay = false),
        split(AutoHabit.MORE_STEPS, steps, high = true, nextDay = true),
        split(AutoHabit.HARD_DAY, effort, high = true, nextDay = true),
    )
    // Answers are shown on their own rule, five days on each side, so the first ones come within weeks.
    val journal = habits.mapNotNull { h -> h.delta?.let { Helper(null, h.question, it) } }
    return (own + journal).filter { kotlin.math.abs(it.delta) >= 1 }.sortedByDescending { kotlin.math.abs(it.delta) }.take(5)
}

internal data class NightPoint(val day: LocalDate, val dropPct: Double, val lowMinute: Int)

internal data class BodyAgeRead(val result: BodyAge.Result, val inputs: VitalityEngine.Inputs, val strong: Double?, val strength: Double?, val history: List<Pair<YearMonth, Double>>, val nights: Int) {
    /** Nights so far while the month holds too few of them, else null. */
    val settling: Int? get() = nights.takeIf { it < BODY_AGE_NIGHTS }
}

/** Nights a month needs before its body age is steady. */
internal const val BODY_AGE_NIGHTS = 21

/** What needs the strap's own minutes and takes a moment to read. */
internal data class TrendsMinutes(
    /** The last 28 days, oldest first; null where the strap has no heart rate. */
    val strong: List<Pair<LocalDate, DayMetrics.Strong?>>,
    /** Minutes in heart zones 1 to 5 over the same days. */
    val zones: List<Pair<LocalDate, List<Int>?>>,
    val zoneSet: HrZoneSet,
    val still: DayMetrics.Still?,
    val stillWeek: List<Pair<LocalDate, Int?>>,
    val night: DayMetrics.Night?,
    val nights: List<Pair<LocalDate, NightPoint?>>,
    val energy: List<Pair<LocalDate, DayMetrics.Energy.Day?>>,
    val bodyAge: BodyAgeRead?,
) {
    fun strongWeek(back: Int): List<DayMetrics.Strong?> = strong.dropLast(7 * back).takeLast(7).map { it.second }
    val energyToday get() = energy.lastOrNull()?.second

    /** Zone minutes added up over [count] days ending [back] days ago; null without any heart rate. */
    fun zoneSum(count: Int, back: Int = 0): List<Int>? =
        zones.dropLast(back).takeLast(count).mapNotNull { it.second }.takeIf { it.isNotEmpty() }?.let { days -> List(5) { z -> days.sumOf { it[z] } } }
}

/** Figures the app already kept, but only deep in Settings. */
internal data class BodyNumbers(
    /** Effort of the last 28 finished days, oldest first. */
    val effort: List<Pair<LocalDate, Double?>>,
    val load: DayMetrics.Load?,
    val calories: Map<String, Double>,
    val vo2: List<Double>,
    val signs: List<HealthSigns.Reading>,
)

internal data class TrendsData(
    val today: LocalDate,
    val figures: Map<Figure, Map<String, Double>>,
    val effort: Map<String, Double>,
    val records: List<PersonalRecord>,
    val helpDays: Int,
    val helpers: List<Helper>,
    val habits: List<MorningCheck.Habit>,
    val body: BodyNumbers,
    val minutes: TrendsMinutes? = null,
) {
    val isEmpty get() = figures.values.all { it.isEmpty() } && effort.isEmpty()
}

/** Seven-night regularity on every day that has one, as a percentage. */
internal fun regularityByDay(nights: List<SleepContext.Night>): Map<String, Double> =
    nights.mapNotNull { n ->
        val from = LocalDate.parse(n.day).minusDays(6).toString()
        SleepContext.regularity(nights.filter { it.day >= from && it.day <= n.day })?.let { n.day to it * 100 }
    }.toMap()

/** The month's body age, and the last six months on the same scale. */
internal fun bodyAgeRead(
    days: List<DailyMetric>, steps: Map<String, Double>, today: LocalDate, profile: ProfileStore,
    vo2max: Double?, strong: Double?, strength: Double?,
): BodyAgeRead? {
    fun median(a: List<Double>) = a.takeIf { it.isNotEmpty() }?.sorted()?.let { TrendCompare.quantile(it, 0.5) }
    fun inputs(end: LocalDate): VitalityEngine.Inputs {
        val from = end.minusDays(29).toString()
        val part = days.filter { it.day >= from && it.day <= end.toString() }
        val hours = part.mapNotNull { it.totalSleepMin }.filter { it > 0 }.map { it / 60 }
        val age = profile.age.toDouble()
        return VitalityEngine.Inputs(
            chronoAge = age,
            restingHR = median(part.mapNotNull { it.restingHr?.toDouble() }),
            sleepHours = hours.takeIf { it.isNotEmpty() }?.average(),
            sleepConsistency = VitalityEngine.sleepConsistency(hours),
            rmssd = median(part.mapNotNull { it.avgHrv }), rmssdNorm = VitalityEngine.rmssdNorm(age),
            steps = steps.filterKeys { it >= from && it <= end.toString() && it != today.toString() }.values.takeIf { it.isNotEmpty() }?.average(),
        )
    }
    val waist = profile.waistCm
    val now = inputs(today).let {
        if (vo2max != null && waist > 0) it.copy(vo2max = vo2max, expectedVO2max = BodyAge.expectedVo2max(it.chronoAge, profile.sex, waist)) else it
    }
    val full = BodyAge.compute(now, strong, strength) ?: return null
    // Past months have no zones, strength or VO2 max of their own: today's are held constant, so the line
    // only moves with what was really measured in each month.
    val base = BodyAge.compute(inputs(today), null, null)?.body ?: return null
    val month = YearMonth.from(today)
    val history = (5L downTo 0L).mapNotNull { back ->
        val m = month.minusMonths(back)
        if (back == 0L) return@mapNotNull m to full.body
        val from = m.atDay(1).toString()
        if (days.count { it.day >= from && it.day <= m.atEndOfMonth().toString() && it.restingHr != null } < 5) return@mapNotNull null
        BodyAge.compute(inputs(m.atEndOfMonth()), null, null)?.let { m to it.body + (full.body - base) }
    }
    val since = today.minusDays(29).toString()
    return BodyAgeRead(full, now, strong, strength, history, days.count { it.day >= since && it.day <= today.toString() && it.restingHr != null })
}

/** The day's energy for the week ending [today]; null on a day with neither a night nor enough heart rate. */
internal suspend fun energyWeek(
    context: Context, repo: WhoopRepository, strapId: String, today: LocalDate,
    days: List<DailyMetric>, rest: Map<String, Double>, sessions: List<SleepSession>, minutes: List<HrBucket>? = null,
): List<Pair<LocalDate, DayMetrics.Energy.Day?>> {
    val zone = ZoneId.systemDefault()
    fun startOf(d: LocalDate) = d.atStartOfDay(zone).toEpochSecond()
    val now = System.currentTimeMillis() / 1000
    val from = startOf(today.minusDays(7))
    val heart = minutes ?: repo.hrBucketsUnion(strapId, from, now, 60)
    val week = weekEnding(today)
    val span = listOf(today.minusDays(7)) + week
    val split = span.map { d -> d to DayMetrics.mainAndNaps(sessions, startOf(d), startOf(d.plusDays(1))) }
    val rowOf = days.associateBy { it.day }
    // The strap was off for the night: no sleep and no heart rate either. An ordinary night is assumed, since
    // the alternative is a person who never slept and reads 5 the whole next day.
    val assumed = split.mapNotNull { (d, s) ->
        val start = startOf(d)
        if (s.first != null || start + 8 * 3600 > now || heart.count { it.bucket in start until start + 6 * 3600 } >= 60) null
        else DayMetrics.Energy.Sleep(start, start + 7 * 3600, null, null)
    }
    val energy = DayMetrics.Energy.run(
        from, now, span.map(::startOf),
        split.mapNotNull { (d, s) -> s.first?.let { DayMetrics.Energy.Sleep(it.effectiveStartTs, it.endTs, rowOf[d.toString()]?.recovery, rest[d.toString()]) } } + assumed,
        split.flatMap { it.second.second }.map { it.effectiveStartTs..it.endTs },
        heart, resting = days.mapNotNull { it.restingHr?.toDouble() }.takeLast(14).takeIf { it.isNotEmpty() }?.average() ?: 60.0,
        maxHr = ProfileStore.from(context).hrZoneSet.maxHR,
    )
    // Without a scored night or any heart rate there is nothing to estimate from. Nor before the first
    // night: the level only means something once a night has set it, and a new strap read 5 all day.
    return week.indices.map { i ->
        val end = startOf(week[i].plusDays(1))
        week[i] to energy[i + 1]?.takeIf { split.take(i + 2).any { it.second.first != null } }?.takeIf { split[i + 1].second.first != null || heart.count { it.bucket >= startOf(week[i]) && it.bucket < end } >= 60 }
    }
}

internal object TrendsStore {
    /** Our own per-day results, so a past day is worked out once. */
    const val SOURCE = "tuup-day"
    const val KEY_BODY_AGE = "body_age"

    private val _state = MutableStateFlow<TrendsData?>(null)
    val state: StateFlow<TrendsData?> = _state
    private val lock = Mutex()

    suspend fun refresh(vm: AppViewModel) = lock.withLock {
        withContext(Dispatchers.Default) {
            val today = logicalDayNow()
            val base = figures(vm, today)
            _state.value = base.data.copy(minutes = _state.value?.takeIf { it.today == today }?.minutes)
            val minutes = try {
                minutes(vm, base, today)
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                // A read that fails leaves the pages empty; the rest of the tab still stands.
                android.util.Log.w("Trends", "minutes: $e")
                null
            }
            if (minutes != null) _state.value = base.data.copy(minutes = minutes)
        }
    }

    /** The newest age worked out here, as long as it is not old. */
    suspend fun latestBodyAge(vm: AppViewModel): Double? {
        val today = logicalDayNow()
        return vm.repo.metricSeries(SOURCE, KEY_BODY_AGE, today.minusDays(14).toString(), today.toString()).maxByOrNull { it.day }?.value
    }

    private class Base(val data: TrendsData, val days: List<DailyMetric>, val rest: Map<String, Double>, val sessions: List<SleepSession>)

    private suspend fun figures(vm: AppViewModel, today: LocalDate): Base {
        val key = today.toString()
        val id = vm.activeStrapId
        suspend fun series(k: String) = runCatching {
            vm.repo.resolvedSeries(k, "my-whoop", "0000-00-00", "9999-99-99", strapDeviceId = id).values.associate { it.first to it.second }
        }.getOrDefault(emptyMap())
        val days = vm.repo.daysMerged(id).filter { it.day <= key }
        fun pick(f: (DailyMetric) -> Double?) = days.mapNotNull { d -> f(d)?.let { d.day to it } }.toMap()
        val estimated = series("steps_est").filterKeys { it <= key }
        val steps = estimated + pick { it.steps?.takeIf { s -> s > 0 }?.toDouble() }
        val sessions = vm.repo.allSleepSessionsUnion(id)
        val nights = SleepContext.nights(sessions, zoneOffsetNow()).filter { it.day <= key }
        val figures = mapOf(
            Figure.RECOVERY to pick { it.recovery },
            Figure.SLEEP to pick { it.totalSleepMin?.takeIf { m -> m > 0 } },
            Figure.HRV to pick { it.avgHrv },
            Figure.RESTING to pick { it.restingHr?.toDouble() },
            Figure.STEPS to steps,
            Figure.REGULARITY to regularityByDay(nights),
        )
        val effort = pick { it.strain }
        val records = recordsOf(
            mapOf(
                RecordKind.SLEEP to figures.getValue(Figure.SLEEP), RecordKind.RECOVERY to figures.getValue(Figure.RECOVERY),
                RecordKind.RESTING to figures.getValue(Figure.RESTING), RecordKind.HRV to figures.getValue(Figure.HRV),
                RecordKind.STEPS to steps, RecordKind.EFFORT to effort,
            ), today,
        )
        // Bedtime counted from noon, so going to bed after midnight is later, not earlier.
        val bed = sessions.filter { it.endTs - it.effectiveStartTs >= 3 * 3_600L }.associate { s ->
            val t = java.time.Instant.ofEpochSecond(s.effectiveStartTs).atZone(ZoneId.systemDefault())
            java.time.Instant.ofEpochSecond(s.endTs).atZone(ZoneId.systemDefault()).toLocalDate().toString() to ((t.hour * 60 + t.minute + 720) % 1_440).toDouble()
        }
        val journal = mergeJournalEntries(
            vm.repo.journal("my-whoop", "0000-01-01", "9999-12-31"), vm.repo.journal(JOURNAL_DEVICE_ID, "0000-01-01", "9999-12-31"),
        )
        val recovery = figures.getValue(Figure.RECOVERY)
        val habits = MorningCheck.habits(journal, recovery, today)
        val span = (28L downTo 1L).map { today.minusDays(it) }.map { it to effort[it.toString()] }
        val body = BodyNumbers(
            span, DayMetrics.load(span.map { it.second }), runCatching { calorieReadings(vm) }.getOrDefault(emptyList()).filter { it.day <= key && it.value > 0 }.associate { it.day to it.value },
            vm.repo.metricSeriesComputedUnion(id, "vo2max_est", "0000-01-01", "9999-12-31").sortedBy { it.day }.map { it.value },
            HealthSigns.latest(days, key),
        )
        val data = TrendsData(
            today, figures, effort, records, recovery.size,
            helpers(recovery, figures.getValue(Figure.SLEEP), bed, steps - key, effort - key, habits), habits, body,
        )
        return Base(data, days, series("sleep_performance"), sessions)
    }

    private suspend fun minutes(vm: AppViewModel, base: Base, today: LocalDate): TrendsMinutes {
        val zone = ZoneId.systemDefault()
        val id = vm.activeStrapId
        val now = System.currentTimeMillis() / 1000
        fun startOf(d: LocalDate) = d.atStartOfDay(zone).toEpochSecond()
        fun endOf(d: LocalDate) = minOf(startOf(d.plusDays(1)), now)
        val profile = ProfileStore.from(vm.getApplication())
        val zones = profile.hrZoneSet
        val week = weekEnding(today)
        val sessions = base.sessions
        val asleep = sessions.map { it.effectiveStartTs..it.endTs }

        // One week and a day of one-minute heart rate serves the energy, the nights and the newest strong days.
        val from = startOf(today.minusDays(7))
        // The strap can hold days from before the app; they are not this person's record here.
        val start = BeforeTheApp.start(vm.repo, zoneOffsetNow())
        fun hidden(d: LocalDate) = start?.hides(d.toString()) == true
        val heart = vm.repo.hrBucketsUnion(id, from, now, 60)
        fun heartOf(d: LocalDate) = heart.filter { it.bucket >= startOf(d) && it.bucket < endOf(d) }

        val byZone = (27L downTo 0L).map { back ->
            val d = today.minusDays(back)
            d to if (hidden(d)) null else if (back < 7) heartOf(d).takeIf { it.isNotEmpty() }?.let { DayMetrics.zoneMinutes(it, zones) } else pastZones(vm, id, d, startOf(d), endOf(d), zones)
        }
        val strong = byZone.map { (d, z) -> d to z?.let(DayMetrics::strong) }

        val still = DayMetrics.still(vm.repo.gravitySamplesUnion(id, startOf(today), endOf(today)), heartOf(today), asleep, startOf(today), endOf(today))
        val stillWeek = week.map { d -> d to if (d == today) still?.still else if (hidden(d)) null else pastStill(vm, id, d, startOf(d), endOf(d), asleep) { heartOf(d) } }

        fun mainOf(d: LocalDate) = DayMetrics.mainAndNaps(sessions, startOf(d), startOf(d.plusDays(1))).first
        val nightByDay = week.map { d ->
            d to mainOf(d)?.let { DayMetrics.night(heart, it.effectiveStartTs, it.endTs, asleep, zones) }
        }
        fun minuteOf(sec: Long) = java.time.Instant.ofEpochSecond(sec).atZone(zone).let { it.hour * 60 + it.minute }

        val energy = energyWeek(vm.getApplication(), vm.repo, id, today, base.days, base.rest, sessions, heart)
            .map { (d, e) -> d to e.takeUnless { hidden(d) } }

        val workouts: List<WorkoutRow> = vm.repo.workoutsUnion(id, startOf(today.minusDays(90)), now)
        val strengthLogged = workouts.any { DayMetrics.isStrength(it.sport) }
        val strongDays = strong.mapNotNull { it.second }
        val body = bodyAgeRead(
            base.days, base.data.figures.getValue(Figure.STEPS), today, profile,
            vm.repo.latestMetricComputedUnion(id, "vo2max_est")?.value,
            if (strongDays.size < 14) null else strongDays.sumOf { it.points } * 7.0 / strongDays.size,
            if (strengthLogged) DayMetrics.strengthPerWeek(workouts, startOf(today.minusDays(27)), 28) else null,
        )
        body?.let { vm.repo.upsertMetricSeries(listOf(MetricSeriesRow(SOURCE, today.toString(), KEY_BODY_AGE, it.result.body))) }

        return TrendsMinutes(
            strong, byZone, zones, still, stillWeek, nightByDay.last().second,
            nightByDay.map { (d, n) -> d to n?.let { NightPoint(d, it.dropPct, minuteOf(it.lowSec)) } },
            energy,
            body,
        )
    }

    private suspend fun saved(vm: AppViewModel, day: String, key: String) =
        vm.repo.metricSeries(SOURCE, key, day, day).firstOrNull()?.value

    internal suspend fun pastStrong(vm: AppViewModel, id: String, d: LocalDate, start: Long, end: Long, zones: HrZoneSet): DayMetrics.Strong? =
        pastZones(vm, id, d, start, end, zones)?.let(DayMetrics::strong)

    /** A past day is kept until the strap brings more of it or the zones change. */
    private suspend fun pastZones(vm: AppViewModel, id: String, d: LocalDate, start: Long, end: Long, zones: HrZoneSet): List<Int>? {
        val day = d.toString()
        val mark = "2|${vm.repo.hrUnionFingerprint(id, start, end - 1)}|${zones.zones.map { it.lower }}".hashCode().toDouble()
        if (saved(vm, day, "strong_mark") == mark) {
            if ((saved(vm, day, "strong_moderate") ?: -1.0) < 0) return null
            return (1..5).map { (saved(vm, day, "zone_$it") ?: 0.0).toInt() }
        }
        val rows: List<HrBucket> = vm.repo.hrBucketsUnion(id, start, end - 1, 60)
        val byZone = if (rows.isEmpty()) null else DayMetrics.zoneMinutes(rows, zones)
        val s = byZone?.let(DayMetrics::strong)
        vm.repo.upsertMetricSeries(
            (1..5).map { MetricSeriesRow(SOURCE, day, "zone_$it", (byZone?.get(it - 1) ?: 0).toDouble()) } + listOf(
                MetricSeriesRow(SOURCE, day, "strong_moderate", s?.moderate?.toDouble() ?: -1.0),
                MetricSeriesRow(SOURCE, day, "strong_vigorous", s?.vigorous?.toDouble() ?: 0.0),
                MetricSeriesRow(SOURCE, day, "strong_mark", mark),
            ),
        )
        return byZone
    }

    private suspend fun pastStill(
        vm: AppViewModel, id: String, d: LocalDate, start: Long, end: Long, asleep: List<LongRange>, heart: () -> List<HrBucket>,
    ): Int? {
        val day = d.toString()
        val prints = listOf(id, "my-whoop").distinct().map { vm.repo.gravityFingerprintWindow(it, start, end - 1) }
        val mark = "1|$prints|${vm.repo.hrUnionFingerprint(id, start, end - 1)}|${asleep.filter { it.last > start && it.first < end }}".hashCode().toDouble()
        if (saved(vm, day, "still_mark") == mark) return saved(vm, day, "still_min")?.takeIf { it >= 0 }?.toInt()
        val v = DayMetrics.still(vm.repo.gravitySamplesUnion(id, start, end - 1), heart(), asleep, start, end)?.still
        vm.repo.upsertMetricSeries(listOf(
            MetricSeriesRow(SOURCE, day, "still_min", v?.toDouble() ?: -1.0), MetricSeriesRow(SOURCE, day, "still_mark", mark),
        ))
        return v
    }

    internal fun zoneOffsetNow(): Long = java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 1000L
}
