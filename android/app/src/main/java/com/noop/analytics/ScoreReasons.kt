package com.noop.analytics

import com.noop.data.DailyMetric
import com.noop.data.HrSample
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Why a score reads what it reads: every input of Recovery, Sleep and Effort with the points it brought,
 * always adding up to the number on screen. It explains the scorers and never changes them. When a score
 * cannot be rebuilt from its inputs (an imported one, say) there is no answer rather than an invented one.
 */
object ScoreReasons {

    /**
     * [shares] as whole numbers that add up to [total] exactly: each is rounded down and the units left
     * over go to the largest remainders.
     */
    fun wholeShares(shares: List<Double>, total: Int): List<Int> {
        if (shares.isEmpty()) return emptyList()
        val out = shares.map { floor(it).toInt() }.toMutableList()
        val byRemainder = shares.indices.sortedByDescending { shares[it] - floor(shares[it]) }
        val left = total - out.sum()
        repeat(abs(left)) { i ->
            val at = if (left > 0) byRemainder[i % byRemainder.size] else byRemainder[byRemainder.size - 1 - i % byRemainder.size]
            out[at] += if (left > 0) 1 else -1
        }
        return out
    }

    // MARK: - Recovery

    enum class RecoveryInput { HRV, RESTING, SLEEP, BREATH, SKIN }

    /** [points] and [weight] are null when the input was not measured, so it took no part in the score. */
    data class RecoveryPart(val input: RecoveryInput, val points: Int?, val value: Double?, val usual: Double?, val weight: Double?)

    /** [start] is the score of a night exactly at the person's usual; [parts] carry it to [total]. */
    data class Recovery(val start: Int, val parts: List<RecoveryPart>, val total: Int)

    /** A rebuilt score further than this from the stored one was not made from these inputs. */
    private const val TOLERANCE = 1.5

    /**
     * Recovery adds weighted z-scores and bends the sum through a curve. Each input gets its share of the
     * climb from the usual night to tonight: its part of the sum times the average slope of the curve on
     * the way. Shares therefore add up exactly, and stay small when good and bad inputs cancel out.
     */
    fun recovery(
        shown: Double, hrv: Double, resting: Double, breath: Double?, sleep: Double?, skin: Double?,
        hrvBase: BaselineState, restingBase: BaselineState?, breathBase: BaselineState?,
    ): Recovery? {
        val rebuilt = RecoveryScorer.recovery(
            hrv = hrv, rhr = resting, resp = breath, hrvBaseline = hrvBase, rhrBaseline = restingBase,
            respBaseline = breathBase, sleepPerf = sleep, skinTempDev = skin,
        ) ?: return null
        if (abs(rebuilt - shown) > TOLERANCE) return null

        class Term(val input: RecoveryInput, val z: Double, val weight: Double, val value: Double, val usual: Double)
        val terms = listOfNotNull(
            Term(RecoveryInput.HRV, RecoveryScorer.zScore(hrv, hrvBase.baseline, hrvBase.spread), RecoveryScorer.wHRV, hrv, hrvBase.baseline),
            restingBase?.takeIf { it.usable }?.let {
                Term(RecoveryInput.RESTING, RecoveryScorer.zScore(it.baseline, resting, it.spread), RecoveryScorer.wRHR, resting, it.baseline)
            },
            sleep?.let {
                Term(
                    RecoveryInput.SLEEP, (it - RecoveryScorer.sleepPerfCenter) / RecoveryScorer.sleepPerfScale, RecoveryScorer.wSleep,
                    it * 100, RecoveryScorer.sleepPerfCenter * 100,
                )
            },
            if (breath != null && breathBase != null) {
                Term(RecoveryInput.BREATH, RecoveryScorer.zScore(breathBase.baseline, breath, breathBase.spread), RecoveryScorer.wResp, breath, breathBase.baseline)
            } else null,
            skin?.let { Term(RecoveryInput.SKIN, -abs(it) / RecoveryScorer.skinTempDevScale, RecoveryScorer.wSkinTemp, it, 0.0) },
        )
        val weights = terms.sumOf { it.weight }
        val sum = terms.sumOf { it.z * it.weight } / weights
        val usualNight = RecoveryScorer.logisticScore(0.0)
        // At a sum of zero the average slope is the slope of the curve there: k * p * (1 - p), in points.
        val slope = if (abs(sum) > 1e-6) (RecoveryScorer.logisticScore(sum) - usualNight) / sum
        else RecoveryScorer.logisticK * usualNight * (1 - usualNight / 100)

        val start = usualNight.roundToInt()
        val total = shown.roundToInt()
        val points = wholeShares(terms.map { it.z * it.weight / weights * slope }, total - start)
        return Recovery(
            start,
            RecoveryInput.entries.map { input ->
                val i = terms.indexOfFirst { it.input == input }
                if (i < 0) RecoveryPart(input, null, null, null, null)
                else RecoveryPart(input, points[i], terms[i].value, terms[i].usual, terms[i].weight / weights)
            },
            total,
        )
    }

    // MARK: - Sleep

    enum class SleepInput { DURATION, EFFICIENCY, RESTORATIVE, REGULARITY }

    data class SleepPart(val input: SleepInput, val points: Int, val max: Int)

    /** The figures behind the four parts, for the lines under them. [regularity] is null with too few nights. */
    data class Sleep(
        val parts: List<SleepPart>, val total: Int,
        val asleepMin: Double, val needMin: Double, val efficiency: Double, val restorativeMin: Double, val restorativeGoalMin: Double,
        val deepShort: Boolean, val regularity: Double?,
    )

    /** Sleep is a plain sum of four parts out of 50, 20, 20 and 10, so each part's points are its own. */
    fun sleep(shown: Double, day: DailyMetric): Sleep? {
        val asleep = day.totalSleepMin?.takeIf { it > 0 } ?: return null
        // Some imports store a percentage where the scorer expects a fraction; there is no honest split of that.
        val efficiency = day.efficiency?.takeIf { it in 0.0..1.0 } ?: return null
        val rebuilt = RestScorer.restFromDaily(day) ?: return null
        if (abs(rebuilt - shown) > TOLERANCE) return null
        val deep = day.deepMin ?: 0.0
        val restorative = deep + (day.remMin ?: 0.0)
        val need = (day.sleepNeedMin ?: (RestScorer.defaultSleepNeedHours * 60)).coerceAtLeast(6.0)
        val deepFull = (deep / asleep / RestScorer.deepShareTarget).coerceIn(0.0, 1.0)
        val deepFactor = RestScorer.deepFloorFactor + (1 - RestScorer.deepFloorFactor) * deepFull
        val exact = listOf(
            RestScorer.wDuration * min(100.0, asleep / need * 100),
            RestScorer.wEfficiency * (efficiency * 100).coerceIn(0.0, 100.0),
            RestScorer.wRestorative * min(100.0, restorative / asleep / RestScorer.restorativeTargetShare * 100) * deepFactor,
            RestScorer.wConsistency * ((day.sleepRegularity ?: RestScorer.NEUTRAL_CONSISTENCY) * 100).coerceIn(0.0, 100.0),
        )
        val max = listOf(RestScorer.wDuration, RestScorer.wEfficiency, RestScorer.wRestorative, RestScorer.wConsistency).map { (it * 100).roundToInt() }
        val total = shown.roundToInt()
        val points = wholeShares(exact, total)
        return Sleep(
            SleepInput.entries.mapIndexed { i, input -> SleepPart(input, points[i], max[i]) }, total,
            asleep, need, efficiency, restorative, asleep * RestScorer.restorativeTargetShare, deepFull < 1.0, day.sleepRegularity,
        )
    }

    // MARK: - Effort

    /** A stretch the load can be credited to, a workout. The first one that holds a reading takes it. */
    data class Span(val startTs: Long, val endTs: Long)

    /**
     * The day's load, unscaled. [hours] is 24 pairs of (measured, estimated); [spans] follows the spans
     * asked for; [rest] is everything outside them; [zones] is below zone 1, then zones 1 to 5.
     */
    data class Load(
        val hours: List<Pair<Double, Double>>, val hourSpan: List<Int?>, val spans: List<Double>, val rest: Double,
        val zones: List<Double>, val zoneMinutes: List<Double>, val estimated: Double, val total: Double, val score: Double,
        /** The highest reading of the day, and when. */
        val peak: HrSample,
        /** That reading was a short peak, left out of the load. */
        val peakBrief: Boolean,
    )

    /** [scale] turns a share of the load into points: each part is its share of the score shown. */
    fun effort(
        shown: Double, hr: List<HrSample>, dayStart: Long, maxHR: Double?, restingHR: Double,
        method: StrainScorer.Method, sex: String, spans: List<Span>, zones: HrZoneSet,
    ): Load? {
        val rebuilt = StrainScorer.strain(hr, maxHR, restingHR, method, sex, bridgeGaps = true) ?: return null
        // Today's Effort never drops, so the number shown can be a little above what the readings give now.
        if (rebuilt <= 0.0 || abs(rebuilt - shown) > EFFORT_TOLERANCE) return null

        val reserve = (maxHR ?: StrainScorer.defaultMaxHR().toDouble()) - restingHR
        val b = if (sex.lowercase().startsWith("f")) StrainScorer.banisterBWomen else StrainScorer.banisterBMen
        val floor = StrainScorer.banisterBaselineRatePerMinute(b)
        fun rate(bpm: Double): Double = when (method) {
            StrainScorer.Method.EDWARDS -> StrainScorer.zoneWeight(bpm, restingHR, reserve).toDouble()
            StrainScorer.Method.BANISTER -> {
                val x = StrainScorer.pctHRR(bpm, restingHR, reserve) / 100
                max(0.0, x * StrainScorer.banisterScale * exp(b * x) - floor)
            }
        }

        val measured = hr.mapTo(HashSet(hr.size * 2)) { it.ts }
        val filled = StrainScorer.effortReadings(hr, restingHR, reserve)
        val minutes = StrainScorer.sampleDurationsMinutes(filled)
        val hours = Array(24) { DoubleArray(2) }
        val hourSpan = Array(24) { DoubleArray(spans.size) }
        val bySpan = DoubleArray(spans.size)
        val byZone = DoubleArray(6)
        val zoneMinutes = DoubleArray(6)
        var rest = 0.0
        var estimated = 0.0
        var total = 0.0
        for (i in filled.indices) {
            val s = filled[i]
            val load = rate(s.bpm.toDouble()) * minutes[i]
            val zone = zones.zoneNumber(s.bpm.toDouble())
            zoneMinutes[zone] += minutes[i]
            if (load <= 0.0) continue
            val guess = s.ts !in measured
            val hour = ((s.ts - dayStart) / 3_600).toInt().coerceIn(0, 23)
            hours[hour][if (guess) 1 else 0] += load
            byZone[zone] += load
            total += load
            if (guess) estimated += load
            val span = spans.indexOfFirst { s.ts >= it.startTs && s.ts < it.endTs }
            if (span < 0) rest += load else { bySpan[span] += load; hourSpan[hour][span] += load }
        }
        if (total <= 0.0) return null
        val peak = hr.maxBy { it.bpm }
        return Load(
            hours.map { it[0] to it[1] },
            // The hour belongs to a workout when most of its load came from one.
            hours.mapIndexed { h, v -> hourSpan[h].indices.maxByOrNull { hourSpan[h][it] }?.takeIf { hourSpan[h][it] * 2 > v[0] + v[1] } },
            bySpan.toList(), rest, byZone.toList(), zoneMinutes.toList(), estimated, total, rebuilt, peak, filled.any { it.ts == peak.ts && it.bpm < peak.bpm },
        )
    }

    /** On the 0 to 100 axis; about one point of the 0 to 21 one. */
    private const val EFFORT_TOLERANCE = 5.0

    /**
     * Parts of a [load] as points of the number on screen, in steps of [unit] (0.1 on the 0 to 21 scale),
     * adding up to [shown] as it is printed.
     */
    fun points(parts: List<Double>, load: Double, shown: Double, unit: Double): List<Double> {
        if (load <= 0.0) return parts.map { 0.0 }
        val steps = (shown / unit).roundToInt()
        return wholeShares(parts.map { it / load * shown / unit }, steps).map { it * unit }
    }
}
