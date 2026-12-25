package com.noop.analytics

import com.noop.data.GravitySample
import com.noop.data.HrBucket
import com.noop.data.SleepSession
import com.noop.data.WorkoutRow
import kotlin.math.roundToInt

/**
 * Figures read from a day's own minutes: strong minutes, time sitting still and the night's heart.
 * Heart rate comes in one-minute means, so a stray second never counts as a minute of effort.
 */
object DayMetrics {

    // MARK: - Strong minutes

    const val weeklyGoal = 150

    /** Minutes of moderate (zones 2 and 3) and vigorous (zones 4 and 5) effort; a vigorous one counts twice. */
    data class Strong(val moderate: Int, val vigorous: Int) {
        val points: Int get() = moderate + 2 * vigorous
    }

    fun strong(minutes: List<HrBucket>, zones: HrZoneSet): Strong = strong(zoneMinutes(minutes, zones))

    fun strong(byZone: List<Int>): Strong = Strong(byZone[1] + byZone[2], byZone[3] + byZone[4])

    /** Minutes in each heart zone, zone 1 first. Below zone 1 is not counted. */
    fun zoneMinutes(minutes: List<HrBucket>, zones: HrZoneSet): List<Int> {
        val out = IntArray(5)
        for (m in minutes) zones.zoneNumber(m.avgBpm).let { if (it > 0) out[it - 1]++ }
        return out.toList()
    }

    // MARK: - Training load

    /** The last seven days' mean effort against the last 28's. Between [easing] and [heavy] the body keeps up. */
    data class Load(val week: Double, val month: Double) {
        val pct: Int get() = (week / month * 100).roundToInt()
        val level: Int get() = if (pct < easing) -1 else if (pct < heavy) 0 else 1

        companion object {
            const val easing = 80
            const val heavy = 130
        }
    }

    const val loadDays = 14

    /** [effort] holds the finished days of the last 28, oldest first, null where there is none. */
    fun load(effort: List<Double?>): Load? {
        val known = effort.filterNotNull()
        val week = effort.takeLast(7).filterNotNull()
        if (known.size < loadDays || week.size < 4 || known.average() <= 0) return null
        return Load(week.average(), known.average())
    }

    // MARK: - Still time

    /** Mean wrist movement in a minute, in g: at a desk about 0.05 to 0.10, walking 0.20 and up. */
    const val stillBelowG = 0.10
    const val activeFromG = WorkoutDetector.motionThreshold

    /** A stretch of stillness survives this many lighter minutes; walking always ends it. */
    const val bridgeMinutes = 2
    const val minPeriodMinutes = 20
    const val movingHourMinutes = 10

    /** With heart rate in the day, minutes this far from any reading are the strap off the wrist. */
    const val wornReachMinutes = 5

    data class Period(val startSec: Long, val endSec: Long) {
        val minutes: Int get() = ((endSec - startSec) / 60).toInt()
    }

    /** [movingByHour] starts at [firstHour]; an hour with no reading at all is null. */
    data class Still(
        val still: Int, val light: Int, val active: Int,
        val firstHour: Int, val movingByHour: List<Int?>, val periods: List<Period>,
    ) {
        val longest: Period? get() = periods.maxByOrNull { it.minutes }
        val movingHours: Int get() = movingByHour.count { it != null && it >= movingHourMinutes }
        val knownHours: Int get() = movingByHour.count { it != null }
    }

    private const val NONE = 0
    private const val STILL = 1
    private const val LIGHT = 2
    private const val ACTIVE = 3

    fun still(gravity: List<GravitySample>, heart: List<HrBucket>, asleep: List<LongRange>, dayStart: Long, end: Long): Still? {
        val n = ((minOf(end, dayStart + 90_000L) - dayStart) / 60).toInt()
        if (n <= 0 || gravity.size < 2) return null
        val sum = DoubleArray(n)
        val count = IntArray(n)
        for (p in WorkoutDetector.activitySeries(gravity)) {
            val i = ((p.ts - dayStart) / 60).toInt()
            if (p.ts >= dayStart && i < n) { sum[i] += p.intensity; count[i]++ }
        }
        val worn = BooleanArray(n) { heart.size < 60 }
        if (heart.size >= 60) for (b in heart) {
            val i = ((b.bucket - dayStart) / 60).toInt()
            for (k in i - wornReachMinutes..i + wornReachMinutes) if (k in 0 until n) worn[k] = true
        }
        val state = IntArray(n) { i ->
            val t = dayStart + i * 60L
            if (count[i] == 0 || !worn[i] || asleep.any { t in it }) NONE
            else when (sum[i] / count[i]) {
                in 0.0..stillBelowG -> STILL
                in stillBelowG..activeFromG -> LIGHT
                else -> ACTIVE
            }
        }
        // Reaching for a glass does not end an hour in the chair.
        var i = 0
        while (i < n) {
            if (state[i] != LIGHT) { i++; continue }
            var j = i
            while (j < n && state[j] == LIGHT) j++
            if (j - i <= bridgeMinutes && i > 0 && j < n && state[i - 1] == STILL && state[j] == STILL) state.fill(STILL, i, j)
            i = j
        }
        if (state.all { it == NONE }) return null
        val periods = ArrayList<Period>()
        i = 0
        while (i < n) {
            if (state[i] != STILL) { i++; continue }
            var j = i
            while (j < n && state[j] == STILL) j++
            if (j - i >= minPeriodMinutes) periods += Period(dayStart + i * 60L, dayStart + j * 60L)
            i = j
        }
        val first = state.indexOfFirst { it != NONE } / 60
        val last = state.indexOfLast { it != NONE } / 60
        val hours = (first..last).map { h ->
            val part = (h * 60 until minOf(n, h * 60 + 60)).map { state[it] }
            if (part.all { it == NONE }) null else part.count { it == LIGHT || it == ACTIVE }
        }
        return Still(state.count { it == STILL }, state.count { it == LIGHT }, state.count { it == ACTIVE }, first, hours, periods)
    }

    // MARK: - The heart at night

    /** Local minutes after midnight between which the lowest point is "the middle of the night". */
    val middleOfNight = 120..300

    data class Night(
        val startSec: Long, val endSec: Long,
        val awakeBpm: Double, val asleepBpm: Double, val dropPct: Double,
        val lowBpm: Double, val lowSec: Long,
        val curve: List<Pair<Long, Double>>,
    )

    /**
     * The main sleep against the sixteen hours before it. Minutes of effort are left out of "awake", so a
     * hard workout does not make the night look calmer than it was.
     */
    fun night(heart: List<HrBucket>, startSec: Long, endSec: Long, asleep: List<LongRange>, zones: HrZoneSet): Night? {
        val byMinute = heart.associate { it.bucket / 60 to it.avgBpm }
        val awake = (startSec / 60 - 960 until startSec / 60).map { m ->
            byMinute[m]?.takeIf { v -> zones.zoneNumber(v) < 2 && asleep.none { m * 60 in it } }
        }
        val sleep = (startSec / 60 until endSec / 60).map { byMinute[it] }
        val r = SleepHeartRateContrast.evaluate(awake, sleep, minimumValidSamples = 60) ?: return null
        val curve = sleep.withIndex().groupBy { it.index / 10 }.mapNotNull { (k, part) ->
            val v = part.mapNotNull { it.value }
            if (v.size < 3) null else (startSec + k * 600L + 300L) to v.average()
        }
        val low = curve.minByOrNull { it.second } ?: return null
        return Night(startSec, endSec, r.wakeMeanBpm, r.sleepMeanBpm, r.sleepReductionPercent, low.second, low.first, curve)
    }

    // MARK: - Energy

    /**
     * Energy, 0 to 100: a night fills it, being awake, effort and tension spend it.
     *
     * Our own estimate, tuned so an ordinary day ends near 30: the night brings it to a mix of that
     * morning's Recovery and Sleep scores, sixteen waking hours cost about 26, a hard 45 minutes about 18.
     */
    object Energy {
        const val coldStart = 35.0
        const val floor = 5.0
        const val awakePerMin = 1.6 / 60
        /** Effort starts at this share of the way from resting to maximum heart rate. */
        const val effortFrom = 0.40
        const val effortBasePerMin = 0.10
        const val effortSlope = 0.90
        /** Tension: sitting still with the heart this far above the day's calm level (DaytimeStress uses the same margin). */
        const val tensionBpm = DaytimeStress.baselineRelativeHighMarginBPM
        const val tensionPerMin = 0.05
        const val napPerMin = 0.20

        /** One main night and the scores it earned, both 0..100. */
        data class Sleep(val startSec: Long, val endSec: Long, val recovery: Double?, val rest: Double?)

        data class Flow(
            val start: Double, val sleep: Double, val routine: Double, val effort: Double, val tension: Double, val pause: Double, val end: Double,
        )

        data class Day(
            val curve: List<Pair<Long, Double>>, val wake: Double?, val now: Double, val high: Double, val low: Double,
            val flow: Flow, /** Level expected at 23h, null once it is past. */ val late: Double?,
        )

        /**
         * Runs minute by minute from [from] and reports the days starting at [dayStarts]. [heart] is one-minute
         * means over the same stretch; a minute with none costs only the plain hour of being awake.
         */
        fun run(
            from: Long, to: Long, dayStarts: List<Long>, nights: List<Sleep>, naps: List<LongRange>,
            heart: List<HrBucket>, resting: Double, maxHr: Double,
        ): List<Day?> {
            val bpm = HashMap<Long, Double>(heart.size * 2)
            for (b in heart) bpm[b.bucket / 60] = b.avgBpm
            val calm = heart.groupBy { dayStarts.indexOfLast { s -> it.bucket >= s } }.mapValues { (_, rows) ->
                val v = rows.filter { r -> nights.none { r.bucket in it.startSec..it.endSec } }.map { it.avgBpm }.sorted()
                if (v.size < 60) null else TrendCompare.quantile(v, 0.25)
            }
            var level = coldStart
            val first = from / 60
            val size = ((to / 60) - first).toInt()
            if (size <= 0) return dayStarts.map { null }
            val levels = DoubleArray(size)
            val kind = IntArray(size)   // 1 sleep, 2 routine, 3 effort, 4 tension, 5 pause
            val extra = DoubleArray(size)
            var night: Sleep? = null
            var gain = 0.0
            for (i in 0 until size) {
                val t = (first + i) * 60
                val before = level
                val n = nights.firstOrNull { t >= it.startSec && t < it.endSec }
                if (n != null) {
                    if (n != night) {
                        val score = listOfNotNull(n.recovery?.let { it to 0.6 }, n.rest?.let { it to 0.4 })
                        val target = if (score.isEmpty()) 60.0 else score.sumOf { it.first * it.second } / score.sumOf { it.second }
                        val top = maxOf(target, minOf(level + 8, 100.0)).coerceIn(20.0, 100.0)
                        gain = (top - level) / ((n.endSec - t) / 60.0).coerceAtLeast(1.0)
                    }
                    level += gain
                    kind[i] = 1
                } else if (naps.any { t in it }) {
                    level += napPerMin
                    kind[i] = 5
                } else {
                    val v = bpm[t / 60]
                    val share = if (v == null) 0.0 else (v - resting) / (maxHr - resting).coerceAtLeast(40.0)
                    val ref = calm[dayStarts.indexOfLast { s -> t >= s }]
                    kind[i] = 2
                    if (share >= effortFrom) {
                        kind[i] = 3
                        extra[i] = effortBasePerMin + (share - effortFrom) * effortSlope
                    } else if (v != null && ref != null && v > ref + tensionBpm) {
                        kind[i] = 4
                        extra[i] = tensionPerMin
                    }
                    level -= awakePerMin + extra[i]
                }
                night = n
                level = level.coerceIn(floor, 100.0)
                // At the floor there is nothing left to spend, so only what really left the level is counted.
                if (kind[i] in 2..4) extra[i] = minOf(extra[i], (before - level).coerceAtLeast(0.0))
                levels[i] = level
            }
            return dayStarts.mapIndexed { d, start ->
                val a = (start / 60 - first).toInt().coerceAtLeast(0)
                val end = dayStarts.getOrNull(d + 1) ?: (start + 86_400L)
                val b = minOf(((end / 60) - first).toInt(), size)
                if (b - a < 30) return@mapIndexed null
                val mainNight = nights.lastOrNull { it.endSec > start && it.endSec <= first * 60 + b * 60L }
                val begin = if (a == 0) levels[0] else levels[a - 1]
                val spent = DoubleArray(6)
                for (i in a until b) {
                    val step = levels[i] - (if (i == 0) coldStart else levels[i - 1])
                    if (kind[i] in 3..4) { spent[kind[i]] += extra[i]; spent[2] += -step - extra[i] } else spent[kind[i]] += if (kind[i] == 2) -step else step
                }
                val part = (a until b).map { levels[it] }
                val curve = (a until b step 10).map { (first + it) * 60 to levels[it] } + ((first + b - 1) * 60 to levels[b - 1])
                val late = start + 23 * 3_600L
                val nowSec = (first + b) * 60
                Day(
                    curve = curve,
                    wake = mainNight?.let { n -> levels.getOrNull((n.endSec / 60 - first).toInt() - 1) },
                    now = levels[b - 1], high = part.max(), low = part.min(),
                    flow = Flow(begin, spent[1], spent[2], spent[3], spent[4], spent[5], levels[b - 1]),
                    late = if (nowSec >= late) null else (levels[b - 1] - (late - nowSec) / 60.0 * awakePerMin).coerceAtLeast(floor),
                )
            }
        }

        /** The flow in whole points that still add up: the largest rounding error goes to the largest piece. */
        fun whole(f: Flow): List<Int> {
            val parts = listOf(f.sleep, -f.routine, -f.effort, -f.tension, f.pause)
            val r = parts.map { it.roundToInt() }.toMutableList()
            val off = f.end.roundToInt() - f.start.roundToInt() - r.sum()
            if (off != 0) { val k = parts.indices.maxBy { kotlin.math.abs(parts[it]) }; r[k] += off }
            return listOf(f.start.roundToInt()) + r + f.end.roundToInt()
        }
    }

    // MARK: - Shared

    /** The longest sleep ending inside the day, and the rest as naps. */
    fun mainAndNaps(sessions: List<SleepSession>, dayStart: Long, dayEnd: Long): Pair<SleepSession?, List<SleepSession>> {
        val mine = sessions.filter { it.endTs in dayStart until dayEnd && it.endTs > it.effectiveStartTs }
        val main = mine.maxByOrNull { it.endTs - it.effectiveStartTs }?.takeIf { it.endTs - it.effectiveStartTs >= 3 * 3_600L }
        return main to mine.filter { it !== main }
    }

    private val strengthWords = listOf("strength", "weight", "powerlift", "bodybuild", "functional fitness", "crossfit", "força", "muscula", "calisthenics", "pilates")

    fun isStrength(sport: String): Boolean = sport.lowercase().let { s -> strengthWords.any { it in s } }

    /** Minutes of logged strength work a week over the last [days] days. */
    fun strengthPerWeek(workouts: List<WorkoutRow>, from: Long, days: Int): Double =
        workouts.filter { it.startTs >= from && isStrength(it.sport) }
            .sumOf { (it.durationS ?: (it.endTs - it.startTs).toDouble()) / 60.0 } / days * 7
}
