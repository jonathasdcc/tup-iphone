package com.noop.analytics

import com.noop.train.MuscleGroup
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The 76 awards: what each one asks and how far along the person is. Pure rules; gathering the days, keeping
 * what was earned and drawing are the callers'.
 *
 * None of them asks for the hardest day possible or for less sleep. Whatever needs the whole day (Effort on
 * target, a light day) waits for the day to be over.
 */
object Awards {

    enum class Family { RECOVERY, SLEEP, HEART, STEPS, EFFORT, TRAINING, HABITS, TIME, SURPRISE }

    /** Easiest first. */
    enum class Tier { BRONZE, SILVER, GOLD, DIAMOND }

    /** What the figure of an award counts. */
    enum class Counts { NONE, DAYS, NIGHTS, MORNINGS, IN_A_ROW, MINUTES, STEPS, KM, WEEKS, WORKOUTS, KG, GROUPS }

    /** The names are the picture files and what is kept in the store: never rename one. */
    enum class Award(val family: Family, val tier: Tier, val target: Int, val counts: Counts = Counts.NONE) {
        REC1(Family.RECOVERY, Tier.BRONZE, 1),
        REC2(Family.RECOVERY, Tier.BRONZE, 10, Counts.DAYS),
        REC3(Family.RECOVERY, Tier.SILVER, 50, Counts.DAYS),
        REC4(Family.RECOVERY, Tier.DIAMOND, 100, Counts.DAYS),
        REC5(Family.RECOVERY, Tier.BRONZE, 3, Counts.IN_A_ROW),
        REC6(Family.RECOVERY, Tier.GOLD, 7, Counts.IN_A_ROW),
        REC7(Family.RECOVERY, Tier.SILVER, 90),
        REC8(Family.RECOVERY, Tier.SILVER, 1),
        SONO1(Family.SLEEP, Tier.BRONZE, 1),
        SONO2(Family.SLEEP, Tier.BRONZE, 1),
        SONO3(Family.SLEEP, Tier.BRONZE, 10, Counts.NIGHTS),
        SONO4(Family.SLEEP, Tier.SILVER, 50, Counts.NIGHTS),
        SONO5(Family.SLEEP, Tier.DIAMOND, 100, Counts.NIGHTS),
        SONO6(Family.SLEEP, Tier.GOLD, 7, Counts.IN_A_ROW),
        SONO7(Family.SLEEP, Tier.SILVER, 7, Counts.IN_A_ROW),
        SONO8(Family.SLEEP, Tier.SILVER, 90, Counts.MINUTES),
        COR1(Family.HEART, Tier.BRONZE, 1),
        COR2(Family.HEART, Tier.BRONZE, 1),
        COR3(Family.HEART, Tier.SILVER, 1),
        COR4(Family.HEART, Tier.SILVER, 5, Counts.IN_A_ROW),
        COR5(Family.HEART, Tier.GOLD, 1),
        COR6(Family.HEART, Tier.GOLD, 30, Counts.NIGHTS),
        COR7(Family.HEART, Tier.SILVER, 10, Counts.NIGHTS),
        COR8(Family.HEART, Tier.DIAMOND, 14, Counts.DAYS),
        PAS1(Family.STEPS, Tier.BRONZE, 10_000, Counts.STEPS),
        PAS2(Family.STEPS, Tier.SILVER, 15_000, Counts.STEPS),
        PAS3(Family.STEPS, Tier.SILVER, 7, Counts.IN_A_ROW),
        PAS4(Family.STEPS, Tier.BRONZE, 42, Counts.KM),
        PAS5(Family.STEPS, Tier.SILVER, 430, Counts.KM),
        PAS6(Family.STEPS, Tier.GOLD, 1_000_000, Counts.STEPS),
        PAS7(Family.STEPS, Tier.GOLD, 780, Counts.KM),
        PAS8(Family.STEPS, Tier.DIAMOND, 4_180, Counts.KM),
        ESF1(Family.EFFORT, Tier.BRONZE, 1),
        ESF2(Family.EFFORT, Tier.SILVER, 1),
        ESF3(Family.EFFORT, Tier.BRONZE, 1),
        ESF4(Family.EFFORT, Tier.GOLD, 20, Counts.DAYS),
        ESF5(Family.EFFORT, Tier.BRONZE, 150, Counts.MINUTES),
        ESF6(Family.EFFORT, Tier.DIAMOND, 4, Counts.WEEKS),
        ESF7(Family.EFFORT, Tier.GOLD, 1_000, Counts.MINUTES),
        ESF8(Family.EFFORT, Tier.SILVER, 1),
        TRE1(Family.TRAINING, Tier.BRONZE, 1),
        TRE2(Family.TRAINING, Tier.BRONZE, 10, Counts.WORKOUTS),
        TRE3(Family.TRAINING, Tier.GOLD, 100, Counts.WORKOUTS),
        TRE4(Family.TRAINING, Tier.SILVER, 6_000, Counts.KG),
        TRE5(Family.TRAINING, Tier.DIAMOND, 140_000, Counts.KG),
        TRE6(Family.TRAINING, Tier.SILVER, 1),
        TRE7(Family.TRAINING, Tier.GOLD, 10, Counts.GROUPS),
        TRE8(Family.TRAINING, Tier.SILVER, 4, Counts.WEEKS),
        HAB1(Family.HABITS, Tier.BRONZE, 1),
        HAB2(Family.HABITS, Tier.SILVER, 30, Counts.MORNINGS),
        HAB3(Family.HABITS, Tier.BRONZE, 7, Counts.IN_A_ROW),
        HAB4(Family.HABITS, Tier.GOLD, 30, Counts.IN_A_ROW),
        HAB5(Family.HABITS, Tier.SILVER, 14, Counts.IN_A_ROW),
        HAB6(Family.HABITS, Tier.SILVER, 7, Counts.IN_A_ROW),
        HAB7(Family.HABITS, Tier.BRONZE, 7, Counts.IN_A_ROW),
        HAB8(Family.HABITS, Tier.GOLD, 10, Counts.DAYS),
        CON1(Family.TIME, Tier.BRONZE, 7, Counts.DAYS),
        CON2(Family.TIME, Tier.BRONZE, 30, Counts.DAYS),
        CON3(Family.TIME, Tier.SILVER, 91, Counts.DAYS),
        CON4(Family.TIME, Tier.GOLD, 183, Counts.DAYS),
        CON5(Family.TIME, Tier.DIAMOND, 365, Counts.DAYS),
        CON6(Family.TIME, Tier.DIAMOND, 730, Counts.DAYS),
        CON7(Family.TIME, Tier.DIAMOND, 1_095, Counts.DAYS),
        CON8(Family.TIME, Tier.DIAMOND, 1_826, Counts.DAYS),
        CON9(Family.TIME, Tier.DIAMOND, 3_652, Counts.DAYS),
        CON10(Family.TIME, Tier.BRONZE, 14, Counts.NIGHTS),
        CON11(Family.TIME, Tier.SILVER, 60, Counts.NIGHTS),
        CON12(Family.TIME, Tier.GOLD, 30, Counts.NIGHTS),
        SUR1(Family.SURPRISE, Tier.GOLD, 1),
        SUR2(Family.SURPRISE, Tier.SILVER, 1),
        SUR3(Family.SURPRISE, Tier.BRONZE, 1),
        SUR4(Family.SURPRISE, Tier.GOLD, 1),
        SUR5(Family.SURPRISE, Tier.SILVER, 1),
        SUR6(Family.SURPRISE, Tier.GOLD, 1),
        SUR7(Family.SURPRISE, Tier.SILVER, 1),
        SUR8(Family.SURPRISE, Tier.GOLD, 1),
        ;

        val key: String = name.lowercase(java.util.Locale.ROOT)
    }

    /**
     * One day. Recovery, sleep and Effort may come from an import; the rest only from this strap.
     * [bedMin] counts from noon, so after midnight is later. [aim] is the Effort suggested for the day.
     */
    data class Day(
        val day: LocalDate,
        val worn: Boolean = false,
        val ownNight: Boolean = false,
        val recovery: Double? = null,
        val sleepMin: Double? = null,
        val needMin: Double = 480.0,
        val deepMin: Double? = null,
        val bedMin: Int? = null,
        val resting: Double? = null,
        val restingUsual: Double? = null,
        val hrv: Double? = null,
        val hrvUsual: Double? = null,
        val signsNormal: Boolean = false,
        val calmestEarly: Boolean = false,
        val steps: Int? = null,
        /** 0 to 21. */
        val effort: Double? = null,
        val aim: ClosedFloatingPointRange<Double>? = null,
        val strong: Int? = null,
        /** Yes or no by the place of the question in [MorningCheck.questions]. */
        val answers: Map<Int, Boolean> = emptyMap(),
        val calm: Boolean = false,
    ) {
        val green get() = recovery != null && recovery.roundToInt() >= 67
        val red get() = recovery != null && recovery.roundToInt() < 34
        val full get() = sleepMin != null && sleepMin > 0 && sleepMin.roundToInt() >= needMin.roundToInt()
    }

    /** [gym] is one done in the Training tab. */
    data class Workout(
        val day: LocalDate, val hour: Int, val gym: Boolean, val kg: Double = 0.0,
        val record: Boolean = false, val groups: Set<MuscleGroup> = emptySet(),
    )

    data class Facts(
        val today: LocalDate,
        val days: List<Day> = emptyList(),
        val workouts: List<Workout> = emptyList(),
        val heightCm: Double = 170.0,
        /** January firsts that began with the strap on. */
        val newYears: Set<LocalDate> = emptySet(),
        /** Years the body is younger than the person, by the day it was worked out. */
        val yearsYounger: Map<LocalDate, Double> = emptyMap(),
        val zone: ZoneId = ZoneId.systemDefault(),
    )

    /** [value] is where the person is now, never above the target; [on] is the day it was reached. */
    data class Progress(val award: Award, val value: Int, val on: LocalDate?)

    const val WALK_STRIDE = 0.415
    const val LIGHT_EFFORT = 10.0
    private const val MONTH_NIGHTS = 10
    private const val SAME_BEDTIME_MIN = 30
    private const val STRONG_WEEK = 150

    fun all(f: Facts): List<Progress> {
        val r = Rules(f)
        return Award.entries.map { a ->
            val (value, on) = r.read(a)
            Progress(a, if (on != null) a.target else value.coerceIn(0, a.target), on)
        }
    }

    private data class Found(val value: Int, val on: LocalDate?)

    private class Rules(private val f: Facts) {
        private val days = f.days.filter { it.day <= f.today }.sortedBy { it.day }
        private val over = days.filter { it.day < f.today }
        private val byDay = days.associateBy { it.day }
        private val workouts = f.workouts.filter { it.day <= f.today }.sortedWith(compareBy({ it.day }, { it.hour }))
        private val gym = workouts.filter { it.gym }

        fun read(a: Award): Found = when (a) {
            Award.REC1, Award.REC2, Award.REC3, Award.REC4 -> count(a) { it.green }
            Award.REC5, Award.REC6 -> row(a) { it.green }
            Award.REC7 -> best(a) { it.recovery?.roundToInt() }
            Award.REC8 -> count(a) { d -> d.green && (1L..2L).any { byDay[d.day.minusDays(it)]?.red == true } }

            Award.SONO1 -> count(a) { (it.sleepMin ?: 0.0) > 0 }
            Award.SONO2, Award.SONO3, Award.SONO4, Award.SONO5 -> count(a) { it.full }
            Award.SONO6 -> row(a) { it.full }
            Award.SONO7 -> sameBedtime(a.target)
            Award.SONO8 -> best(a) { it.deepMin?.roundToInt() }

            Award.COR1 -> count(a) { it.worn }
            Award.COR2 -> count(a) { it.resting != null && it.restingUsual != null && it.resting < it.restingUsual }
            Award.COR3 -> month({ it.resting }) { before, now -> before - now >= 2.0 }
            Award.COR4 -> row(a) { it.hrv != null && it.hrvUsual != null && it.hrv > it.hrvUsual }
            Award.COR5 -> month({ it.hrv }) { before, now -> now >= before * 1.05 }
            Award.COR6 -> ownLowest(a.target)
            Award.COR7 -> count(a) { it.calmestEarly }
            Award.COR8 -> count(a) { it.signsNormal }

            Award.PAS1, Award.PAS2 -> best(a) { it.steps }
            Award.PAS3 -> row(a) { (it.steps ?: 0) >= 8_000 }
            Award.PAS4, Award.PAS5, Award.PAS7, Award.PAS8 ->
                sum(a, days.map { it.day to (it.steps ?: 0) * f.heightCm * WALK_STRIDE / 100_000 })
            Award.PAS6 -> sum(a, days.map { it.day to (it.steps ?: 0).toDouble() })

            Award.ESF1 -> count(a) { (it.effort ?: 0.0) >= 10.0 }
            Award.ESF2 -> count(a) { (it.effort ?: 0.0) >= 14.0 }
            Award.ESF3, Award.ESF4 -> dates(a, over.filter(::onTarget).map { it.day })
            Award.ESF5 -> strongWeek(a.target)
            Award.ESF6 -> weeks(a, days.groupBy { monday(it.day) }.filterValues { w -> w.sumOf { it.strong ?: 0 } >= STRONG_WEEK }.keys)
            Award.ESF7 -> sum(a, days.map { it.day to (it.strong ?: 0).toDouble() })
            Award.ESF8 -> dates(a, over.filter { it.red && it.effort != null && it.effort < LIGHT_EFFORT }.map { it.day })

            Award.TRE1, Award.TRE2, Award.TRE3 -> dates(a, gym.map { it.day })
            Award.TRE4, Award.TRE5 -> sum(a, gym.map { it.day to it.kg })
            Award.TRE6 -> dates(a, gym.filter { it.record }.map { it.day })
            Award.TRE7 -> wholeBody(a.target)
            Award.TRE8 -> weeks(a, gym.groupBy { monday(it.day) }.filterValues { it.size >= 2 }.keys)

            Award.HAB1, Award.HAB2 -> count(a) { it.answers.isNotEmpty() }
            Award.HAB3, Award.HAB4 -> row(a) { it.answers[ALCOHOL] == false }
            Award.HAB5 -> row(a) { it.answers[COFFEE] == false }
            Award.HAB6 -> row(a) { it.answers[SCREEN] == false }
            Award.HAB7 -> row(a) { it.answers[LATE_MEAL] == false }
            Award.HAB8 -> count(a) { it.calm }

            Award.CON1, Award.CON2, Award.CON3, Award.CON4, Award.CON5, Award.CON6, Award.CON7, Award.CON8, Award.CON9 -> count(a) { it.worn }
            Award.CON10, Award.CON11 -> count(a) { it.ownNight }
            Award.CON12 -> fullMonth()

            Award.SUR1 -> dates(a, over.filter { it.full && it.green && onTarget(it) }.map { it.day })
            Award.SUR2 -> dates(a, f.newYears.sorted())
            Award.SUR3 -> dates(a, over.filter { d ->
                d.day.dayOfWeek == DayOfWeek.SUNDAY && d.full && d.effort != null && d.effort < LIGHT_EFFORT && workouts.none { it.day == d.day }
            }.map { it.day })
            Award.SUR4 -> dates(a, f.yearsYounger.filterValues { it >= 1.0 }.keys.sorted())
            Award.SUR5 -> count(a) { it.full && fullMoonNight(it.day, f.zone) }
            Award.SUR6 -> count(a) { it.green && it.day.dayOfMonth == 13 && it.day.dayOfWeek == DayOfWeek.FRIDAY }
            Award.SUR7 -> dates(a, workouts.filter { it.hour in 4..7 && byDay[it.day]?.full == true }.map { it.day })
            Award.SUR8 -> dates(a, over.filter { mirrored(it.steps ?: 0) }.map { it.day })
        }

        private fun onTarget(d: Day) = d.effort != null && d.aim != null && (d.effort * 10).roundToInt() / 10.0 in d.aim

        private fun dates(a: Award, on: List<LocalDate>) = Found(on.size, on.getOrNull(a.target - 1))

        private fun count(a: Award, good: (Day) -> Boolean) = dates(a, days.filter(good).map { it.day })

        private fun best(a: Award, of: (Day) -> Int?) =
            Found(days.maxOfOrNull { of(it) ?: 0 } ?: 0, days.firstOrNull { (of(it) ?: 0) >= a.target }?.day)

        private fun sum(a: Award, parts: List<Pair<LocalDate, Double>>): Found {
            var total = 0.0
            var on: LocalDate? = null
            for ((d, v) in parts) {
                total += v
                if (on == null && total >= a.target) on = d
            }
            return Found(minOf(floor(total), a.target.toDouble()).toInt(), on)
        }

        /** Days in a row. A row still counts while today has not ended. */
        private fun row(a: Award, good: (Day) -> Boolean) = run(days.filter(good).map { it.day }, a.target, 1, f.today.minusDays(1))

        private fun weeks(a: Award, good: Set<LocalDate>) = run(good.sorted(), a.target, 7, monday(f.today).minusDays(7))

        private fun run(good: List<LocalDate>, target: Int, step: Long, aliveFrom: LocalDate): Found {
            var length = 0
            var last: LocalDate? = null
            var on: LocalDate? = null
            for (d in good) {
                length = if (last == d.minusDays(step)) length + 1 else 1
                if (on == null && length >= target) on = d
                last = d
            }
            // A week is named by its Monday, but it was only complete once it had passed or today.
            val day = on?.let { minOf(it.plusDays(step - 1), f.today) }
            return Found(if (last != null && last >= aliveFrom) length else 0, day)
        }

        private fun sameBedtime(target: Int): Found {
            var now = 0
            var on: LocalDate? = null
            for (d in days) {
                if (d.bedMin == null) continue
                now = (target downTo 1).first { n ->
                    val part = (0L until n).map { byDay[d.day.minusDays(it)]?.bedMin }
                    val beds = part.filterNotNull().sorted()
                    beds.size == n && beds.all { abs(it - beds[n / 2]) <= SAME_BEDTIME_MIN }
                }
                if (on == null && now >= target) on = d.day
            }
            val last = days.lastOrNull { it.bedMin != null }?.day
            return Found(if (last != null && last >= f.today.minusDays(1)) now else 0, on)
        }

        /** A whole month against the one before it. */
        private fun month(of: (Day) -> Double?, better: (Double, Double) -> Boolean): Found {
            val means = days.groupBy { YearMonth.from(it.day) }.mapValues { (_, d) -> d.mapNotNull(of) }
                .filterValues { it.size >= MONTH_NIGHTS }.mapValues { it.value.average() }
            val won = means.keys.sorted().firstOrNull { m ->
                m < YearMonth.from(f.today) && means[m.minusMonths(1)]?.let { better(it, means.getValue(m)) } == true
            }
            return Found(0, won?.atEndOfMonth())
        }

        private fun ownLowest(after: Int): Found {
            var low = Double.MAX_VALUE
            var nights = 0
            for (d in days) {
                val v = d.resting ?: continue
                if (nights >= after && v < low) return Found(after, d.day)
                low = minOf(low, v)
                nights++
            }
            return Found(nights, null)
        }

        private fun strongWeek(target: Int): Found {
            fun ending(d: LocalDate) = (0L..6L).sumOf { byDay[d.minusDays(it)]?.strong ?: 0 }
            return Found(ending(f.today), days.firstOrNull { ending(it.day) >= target }?.day)
        }

        private fun wholeBody(target: Int): Found {
            fun ending(d: LocalDate) = gym.filter { it.day <= d && it.day > d.minusDays(7) }.flatMapTo(HashSet()) { it.groups }.count { it in MuscleGroup.WITH_GOAL }
            return Found(ending(f.today), gym.firstOrNull { ending(it.day) >= target }?.day)
        }

        private fun fullMonth(): Found {
            val nights = days.filter { it.ownNight }.mapTo(HashSet()) { it.day }
            val won = nights.map { YearMonth.from(it) }.distinct().sorted().firstOrNull { m -> (1..m.lengthOfMonth()).all { m.atDay(it) in nights } }
            // Tonight's night may still be on its way.
            val until = if (f.today in nights) f.today else f.today.minusDays(1)
            val month = YearMonth.from(f.today)
            val soFar = if (YearMonth.from(until) != month) 0 else until.dayOfMonth
            return Found(if ((1..soFar).all { month.atDay(it) in nights }) soFar else 0, won?.atEndOfMonth())
        }
    }

    private const val LATE_MEAL = 0
    private const val ALCOHOL = 1
    private const val COFFEE = 2
    private const val SCREEN = 3

    private fun monday(d: LocalDate): LocalDate = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** The same number from either end, from a thousand on. */
    internal fun mirrored(n: Int): Boolean = n >= 1_000 && n.toString().let { it == it.reversed() }

    // MARK: - The moon

    /** Whether the night that ended on [day] is the one closest to a full moon: noon to noon, local time. */
    internal fun fullMoonNight(day: LocalDate, zone: ZoneId): Boolean {
        val from = day.minusDays(1).atTime(12, 0).atZone(zone).toInstant()
        val to = day.atTime(12, 0).atZone(zone).toInstant()
        val near = ChronoUnit.DAYS.between(LocalDate.of(2000, 1, 6), day) / 29.530588861
        return (-1..1).any { fullMoon(floor(near) + it).let { m -> m >= from && m < to } }
    }

    /** Full moon number [n] after the new moon of 6 January 2000, to within minutes (Meeus, chapter 49, main terms). */
    private fun fullMoon(n: Double): Instant {
        val k = n + 0.5
        fun s(deg: Double) = sin(Math.toRadians(deg))
        val sun = 2.5534 + 29.10535670 * k
        val moon = 201.5643 + 385.81693528 * k
        val lat = 160.7108 + 390.67050284 * k
        val jd = 2_451_550.09766 + 29.530588861 * k - 0.40614 * s(moon) + 0.17302 * s(sun) + 0.01614 * s(2 * moon) +
            0.01043 * s(2 * lat) + 0.00734 * s(moon - sun) - 0.00515 * s(moon + sun) + 0.00209 * s(2 * sun)
        return Instant.ofEpochSecond(((jd - 2_440_587.5) * 86_400).toLong())
    }
}
