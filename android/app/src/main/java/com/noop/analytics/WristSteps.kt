package com.noop.analytics

import com.noop.data.GravitySample
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Steps from a WHOOP 4.0's own stored history, with no phone involved.
 *
 * The strap keeps one gravity vector and one motion magnitude per second, too slow to see each footfall.
 * What walking does leave is a shape no other movement has: strong, STEADY motion while the wrist's
 * orientation barely changes. Handling objects moves the orientation as much as it moves the arm; a car
 * shakes weakly. [WristStepModel] learned that shape and answers steps per minute.
 *
 * Measured against wrist recordings of 99 people held out of training (one day each): the typical day was
 * off by 20-28 %. Without the motion magnitude (days synced before it was read, or v25 records) it was
 * 35-43 %. Fast running is undercounted by about 20 %, and cycling can count as walking.
 *
 * The strap's orientation filter is not documented, so the model was trained across several filter speeds
 * and is told, through [Wear], how this strap's two signals relate.
 */
object WristSteps {
    private const val MIN_SECONDS = 30
    /** A still or gravity-only day is judged against the whole day, so it needs most of a waking day. */
    private const val MIN_GRAVITY_MINUTES = 480
    private const val MIN_WEAR_SECONDS = 200
    private const val MIN_CHECK_MINUTES = 60
    private const val MIN_CORRELATION = 0.3
    private val PHONE_SCALE = 0.6..1.6
    /** Plausible hand-set scales. Anything above was saved for the old motion-volume estimate. */
    val MANUAL_SCALE = 0.3..3.0

    private class Minute(
        val index: Long, val gravity: DoubleArray, val spread: Double, val motion: DoubleArray?,
    ) {
        val gravityMean = gravity.average()
        val gravityStd = std(gravity, gravityMean)
        val motionMean = motion?.average() ?: Double.NaN
    }

    /** How this strap's signals behave: roughness of the motion field, and orientation change per motion. */
    private class Wear(val roughness: Double, val ratio: Double)

    /** Steps in the whole span, or null when there is not enough to say. */
    fun estimate(samples: List<GravitySample>): Double? =
        byMinute(samples).takeIf { it.isNotEmpty() }?.values?.sum()

    /** Steps for each epoch minute that could be judged. [samples] in time order. */
    fun byMinute(samples: List<GravitySample>): Map<Long, Double> {
        val minutes = minutes(samples)
        if (minutes.isEmpty()) return emptyMap()
        val out = LinkedHashMap<Long, Double>()
        val withMotion = minutes.filter { it.motion != null }
        val motionUsable = withMotion.isNotEmpty() && followsWrist(withMotion)
        if (motionUsable) scoreWithMotion(withMotion, wear(samples), out)
        if (minutes.size >= MIN_GRAVITY_MINUTES && (!motionUsable || withMotion.size < minutes.size)) {
            scoreGravityOnly(minutes, out)
        }
        return out
    }

    /**
     * The factor applied to the strap's own count. 1 unless the person set one, or the phone counted steps
     * on at least [StepsEstimateEngine.MIN_CALIBRATION_DAYS] of the same days.
     */
    fun scale(points: List<StepsEstimateEngine.CalibrationPoint>, manual: Double?): StepsEstimateEngine.Calibration {
        val fit = StepsEstimateEngine.calibrate(points, manual?.takeIf { it in MANUAL_SCALE })
            ?: return StepsEstimateEngine.Calibration(1.0, 0, 0.5, manual = false)
        return if (fit.manual) fit else fit.copy(coefficient = fit.coefficient.coerceIn(PHONE_SCALE))
    }

    private fun scoreWithMotion(minutes: List<Minute>, wear: Wear, out: MutableMap<Long, Double>) {
        val motion = minutes.map { it.motionMean }
        val gravity = minutes.map { it.gravityMean - wear.ratio }
        minutes.forEachIndexed { i, m ->
            val sorted = m.motion!!.sortedArray()
            out[m.index] = WITH_MOTION.predict(
                doubleArrayOf(
                    motion[i], std(m.motion, m.motionMean), percentile(sorted, 0.2),
                    gravity[i], m.gravityStd, m.spread,
                    around(minutes, motion, i, 1), around(minutes, gravity, i, 1), around(minutes, motion, i, 10),
                    wear.roughness, wear.ratio,
                ),
            )
        }
    }

    private fun scoreGravityOnly(minutes: List<Minute>, out: MutableMap<Long, Double>) {
        val level = percentile(minutes.map { it.gravityMean }.sorted().toDoubleArray(), 0.75)
        val gravity = minutes.map { it.gravityMean - level }
        minutes.forEachIndexed { i, m ->
            if (m.index !in out) {
                out[m.index] = GRAVITY_ONLY.predict(
                    doubleArrayOf(
                        gravity[i], m.gravityStd, m.spread - level,
                        around(minutes, gravity, i, 1), around(minutes, gravity, i, 10),
                    ),
                )
            }
        }
    }

    private fun minutes(samples: List<GravitySample>): List<Minute> {
        val out = ArrayList<Minute>()
        var from = 0
        while (from < samples.size) {
            val index = Math.floorDiv(samples[from].ts, 60L)
            var to = from
            while (to < samples.size && Math.floorDiv(samples[to].ts, 60L) == index) to++
            minute(samples, index, from, to)?.let(out::add)
            from = to
        }
        return out
    }

    private fun minute(s: List<GravitySample>, index: Long, from: Int, to: Int): Minute? {
        if (to - from < MIN_SECONDS) return null
        val deltas = (from until to).filter { it > 0 && s[it].ts - s[it - 1].ts == 1L }
            .map { ln(turn(s[it - 1], s[it]) + 0.003) }
        if (deltas.size < MIN_SECONDS) return null
        val rows = s.subList(from, to)
        val spread = listOf<(GravitySample) -> Double>({ it.x }, { it.y }, { it.z }).sumOf { axis ->
            val v = DoubleArray(rows.size) { axis(rows[it]) }
            std(v, v.average())
        }
        val motion = rows.mapNotNull { it.dynAccel }
        return Minute(
            index, deltas.toDoubleArray(), ln(spread + 0.003),
            motion.takeIf { it.size >= MIN_SECONDS }?.map { ln(it + 0.005) }?.toDoubleArray(),
        )
    }

    private fun wear(s: List<GravitySample>): Wear {
        val rough = ArrayList<Double>()
        val turns = ArrayList<Double>()
        val motions = ArrayList<Double>()
        for (i in 1 until s.size) {
            val now = s[i].dynAccel ?: continue
            if (s[i].ts - s[i - 1].ts != 1L) continue
            val before = s[i - 1].dynAccel
            if (before != null && now > 0.03 && before > 0.03) rough.add(abs(ln(now + 0.005) - ln(before + 0.005)))
            if (now > 0.03 && now < 0.15) { turns.add(turn(s[i - 1], s[i])); motions.add(now) }
        }
        val turnMedian = StepsEstimateEngine.median(turns)
        return Wear(
            roughness = if (rough.size >= MIN_WEAR_SECONDS) StepsEstimateEngine.median(rough) else 0.45,
            ratio = if (turns.size >= MIN_WEAR_SECONDS && turnMedian > 0) {
                ln(turnMedian / StepsEstimateEngine.median(motions))
            } else 0.0,
        )
    }

    /**
     * The motion magnitude's place in a 4.0 record was inferred, not documented, so it has to earn its use:
     * minute by minute it must rise and fall with the orientation signal we already trust. In the training
     * recordings the correlation never fell below 0.87 over a day, or 0.35 over three hours.
     */
    private fun followsWrist(minutes: List<Minute>): Boolean {
        if (minutes.size < MIN_CHECK_MINUTES) return true
        val a = minutes.map { it.motionMean }; val b = minutes.map { it.gravityMean }
        val ma = a.average(); val mb = b.average()
        var ab = 0.0; var aa = 0.0; var bb = 0.0
        for (i in a.indices) {
            ab += (a[i] - ma) * (b[i] - mb); aa += (a[i] - ma) * (a[i] - ma); bb += (b[i] - mb) * (b[i] - mb)
        }
        // A strap lying on a table is flat in both. There is nothing to contradict, and nothing to count.
        if (aa < 1e-6 || bb < 1e-6) return true
        return ab / sqrt(aa * bb) >= MIN_CORRELATION
    }

    /** Mean of [values] over the minutes within [reach] of minute [i], skipping any that are missing. */
    private fun around(minutes: List<Minute>, values: List<Double>, i: Int, reach: Int): Double {
        var sum = 0.0; var n = 0
        var j = i
        while (j >= 0 && minutes[i].index - minutes[j].index <= reach) { sum += values[j]; n++; j-- }
        j = i + 1
        while (j < minutes.size && minutes[j].index - minutes[i].index <= reach) { sum += values[j]; n++; j++ }
        return sum / n
    }

    private fun turn(a: GravitySample, b: GravitySample): Double {
        val x = a.x - b.x; val y = a.y - b.y; val z = a.z - b.z
        return sqrt(x * x + y * y + z * z)
    }

    private fun std(v: DoubleArray, mean: Double) = sqrt(v.sumOf { (it - mean) * (it - mean) } / v.size)

    private fun percentile(sorted: DoubleArray, q: Double): Double {
        val at = q * (sorted.size - 1); val low = at.toInt()
        val high = minOf(low + 1, sorted.size - 1)
        return sorted[low] + (at - low) * (sorted[high] - sorted[low])
    }

    private class Trees(private val base: Double, encoded: List<String>) {
        private val trees = encoded.map { tree ->
            tree.split(';').map { node -> node.split(',').map(String::toDouble).toDoubleArray() }.toTypedArray()
        }

        fun predict(x: DoubleArray): Double = (base + trees.sumOf { nodes ->
            var node = nodes[0]
            while (node.size == 4) node = nodes[(if (x[node[0].toInt()] <= node[1]) node[2] else node[3]).toInt()]
            node[0]
        }).coerceAtLeast(0.0)
    }

    private val WITH_MOTION by lazy { Trees(WristStepModel.WITH_MOTION_BASE, WristStepModel.WITH_MOTION) }
    private val GRAVITY_ONLY by lazy { Trees(WristStepModel.GRAVITY_ONLY_BASE, WristStepModel.GRAVITY_ONLY) }
}
