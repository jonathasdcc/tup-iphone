package com.noop.train

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Counts repetitions from wrist movement.
 *
 * It looks for the last stretch where the movement repeats itself, learns what one repetition of that set looks
 * like, and counts how many times that shape shows up in a row. Nothing about the exercise is assumed, so walking
 * to the bench or putting the weight down is left out because it does not look like the repetitions.
 *
 * Checked on 1,114 recorded sets of nine exercises from smartwatches on both wrists (MM-Fit): 74% exact, 96%
 * within one. With alternating arms it counts the arm that wears the strap.
 */
object RepCounter {
    data class Result(val reps: Int, val secondsEach: Double, val confidence: Double)

    private const val FS = MotionReader.RATE
    private const val C = MotionReader.CHANNELS
    private const val WINDOW = 7 * FS
    private const val HOP = FS / 2
    private const val SHORTEST = 17
    private const val LONGEST = 6 * FS
    private const val GYRO_SCALE = 200f
    private const val MIN_ENERGY = 0.03
    private const val MIN_REPEAT = 0.5
    private const val RUN_GAP = 4 * FS
    private const val PEAK_SPACING = 0.6
    private const val PEAK_HEIGHT = 0.45
    private const val SHAPE_WIDTH = 0.7
    private const val SHAPE_MATCH = 0.55
    private const val SHAPE_FLOOR = 0.8
    private const val MAX_JUMP = 2.0

    private class Hit(val start: Int, val repeat: Double, val lag: Int, val energy: Double)

    /** @param motion six numbers per reading, 25 readings a second, see [MotionReader]. */
    fun count(motion: FloatArray): Result? {
        val n = motion.size / C
        if (n < 3 * FS) return null
        val y = prepare(motion, n)
        val hits = ArrayList<Hit>()
        var s = 0
        do {
            repetition(y, s, min(WINDOW, n - s))?.let(hits::add)
            s += HOP
        } while (s + WINDOW <= n)
        if (hits.isEmpty()) return null
        val run = lastRun(hits)
        val lags = run.map { it.lag.toDouble() }
        var period = median(lags)
        val from = run.first().start
        val to = min(n, run.last().start + WINDOW)
        var peaks = firstPeaks(y, n, from, to, period) ?: return null
        repeat(2) {
            val better = matchShape(y, n, peaks, period) ?: return@repeat
            peaks = better
            if (peaks.size > 2) period = median(peaks.zipWithNext { a, b -> (b - a).toDouble() })
        }
        if (peaks.size < 2) return null
        return Result(peaks.size, period / FS, median(run.map { it.repeat }))
    }

    /** Evens out the units, takes out tremor and takes out the slow drift of the arm's position. */
    private fun prepare(m: FloatArray, n: Int): Array<DoubleArray> = Array(C) { c ->
        val x = DoubleArray(n) { (if (c < 3) m[it * C + c] else m[it * C + c] / GYRO_SCALE).toDouble() }
        val soft = smooth(x, 7)
        val slow = smooth(soft, 6 * FS + 1)
        DoubleArray(n) { soft[it] - slow[it] }
    }

    private fun smooth(x: DoubleArray, width: Int): DoubleArray {
        val sum = DoubleArray(x.size + 1)
        for (i in x.indices) sum[i + 1] = sum[i] + x[i]
        val h = width / 2
        return DoubleArray(x.size) {
            val a = max(it - h, 0)
            val b = min(it + h + 1, x.size)
            (sum[b] - sum[a]) / (b - a)
        }
    }

    /** How well this window matches itself shifted by some time, and the shortest shift that does it well. */
    private fun repetition(y: Array<DoubleArray>, start: Int, size: Int): Hit? {
        val energy = DoubleArray(size + 1)
        for (i in 0 until size) {
            var e = 0.0
            for (c in 0 until C) e += y[c][start + i] * y[c][start + i]
            energy[i + 1] = energy[i] + e
        }
        val rms = sqrt(energy[size] / size)
        if (rms < MIN_ENERGY) return null
        val top = min(LONGEST, size - 2 * FS)
        if (top <= SHORTEST + 1) return null
        val q = DoubleArray(top + 1)
        for (lag in SHORTEST - 1..top) {
            var r = 0.0
            for (c in 0 until C) {
                val v = y[c]
                for (i in start until start + size - lag) r += v[i] * v[i + lag]
            }
            q[lag] = r / (sqrt(energy[size - lag] * (energy[size] - energy[lag])) + 1e-9)
        }
        val tops = (SHORTEST until top).filter { q[it] >= q[it - 1] && q[it] >= q[it + 1] }
        val best = tops.maxOfOrNull { q[it] } ?: return null
        if (best < MIN_REPEAT) return null
        val lag = tops.first { q[it] >= 0.85 * best }
        return Hit(start, q[lag], lag, rms).takeIf { it.repeat >= MIN_REPEAT }
    }

    /** The set is the last stretch that is at least half as strong as the strongest one. */
    private fun lastRun(hits: List<Hit>): List<Hit> {
        val runs = ArrayList<MutableList<Hit>>()
        for (h in hits) {
            if (runs.isNotEmpty() && h.start - runs.last().last().start <= RUN_GAP) runs.last() += h else runs += mutableListOf(h)
        }
        val solid = runs.filter { it.size >= 2 }.ifEmpty { runs }
        fun strength(r: List<Hit>) = r.sumOf { it.repeat * min(it.energy, 1.0) }
        val most = solid.maxOf(::strength)
        return solid.last { strength(it) >= 0.5 * most }
    }

    /** Squeezes the six numbers into the direction that moves most and takes its regular peaks. */
    private fun firstPeaks(y: Array<DoubleArray>, n: Int, from: Int, to: Int, period: Double): List<Int>? {
        val d = mainDirection(y, from, to)
        val a = max(0, from - period.toInt())
        val b = min(n, to + period.toInt())
        val line = smooth(DoubleArray(b - a) { i -> (0 until C).sumOf { c -> y[c][a + i] * d[c] } }, max(3, (period * 0.25).toInt()) or 1)
        var best: List<Int>? = null
        var bestMess = Double.MAX_VALUE
        for (sign in intArrayOf(1, -1)) {
            val u = DoubleArray(line.size) { line[it] * sign }
            val all = (1 until u.size - 1).filter { u[it] >= u[it - 1] && u[it] > u[it + 1] && u[it] > 0 }
            val apart = spaced(all, u, PEAK_SPACING * period)
            if (apart.isEmpty()) continue
            val high = median(apart.take(max(3, (apart.size * 0.7).toInt())).map { u[it] })
            val kept = longestChain(apart.filter { u[it] >= PEAK_HEIGHT * high }.sorted(), MAX_JUMP * period) { it.size.toDouble() } ?: continue
            val gaps = kept.zipWithNext { p, q -> (q - p).toDouble() }
            val mess = (if (gaps.size > 1) spread(gaps) else 1.0) + spread(kept.map { u[it] })
            if (mess < bestMess) { bestMess = mess; best = kept.map { it + a } }
        }
        return best
    }

    private fun matchShape(y: Array<DoubleArray>, n: Int, peaks: List<Int>, period: Double): List<Int>? {
        val h = max(4, (period * SHAPE_WIDTH / 2).toInt())
        val size = 2 * h + 1
        var cycles = peaks.filter { it - h >= 0 && it + h < n }
        if (cycles.size >= 5) cycles = cycles.subList(1, cycles.size - 1)
        if (cycles.size < 2) return null
        val shape = Array(C) { c ->
            val t = DoubleArray(size) { i -> cycles.sumOf { k -> y[c][k - h + i] } / cycles.size }
            val mean = t.average()
            DoubleArray(size) { t[it] - mean }
        }
        val shapeNorm = sqrt(shape.sumOf { row -> row.sumOf { it * it } })
        val usual = median(cycles.map { norm(y, it - h, size) })
        val a = max(h, (peaks.first() - period * 30).toInt())
        val b = min(n - h - 1, (peaks.last() + period * 30).toInt())
        val match = DoubleArray(n)
        for (k in a until b) {
            var dot = 0.0
            // The shape has no average, so the window's own average drops out of the product.
            for (c in 0 until C) { val row = y[c]; val t = shape[c]; for (i in 0 until size) dot += row[k - h + i] * t[i] }
            match[k] = dot / (shapeNorm * max(norm(y, k - h, size), SHAPE_FLOOR * usual) + 1e-9)
        }
        val all = (a + 1 until b - 1).filter { match[it] >= SHAPE_MATCH && match[it] >= match[it - 1] && match[it] > match[it + 1] }
        return longestChain(spaced(all, match, PEAK_SPACING * period).sorted(), MAX_JUMP * period) { chain -> chain.sumOf { match[it] } }
    }

    private fun norm(y: Array<DoubleArray>, from: Int, size: Int): Double {
        var total = 0.0
        for (c in 0 until C) {
            var sum = 0.0
            var squares = 0.0
            for (i in from until from + size) { val v = y[c][i]; sum += v; squares += v * v }
            total += squares - sum * sum / size
        }
        return sqrt(max(total, 0.0))
    }

    /** Highest first, dropping whatever is too close to one already taken. */
    private fun spaced(all: List<Int>, height: DoubleArray, apart: Double): List<Int> {
        val kept = ArrayList<Int>()
        for (i in all.sortedByDescending { height[it] }) if (kept.all { abs(it - i) >= apart }) kept += i
        return kept
    }

    private fun longestChain(sorted: List<Int>, jump: Double, worth: (List<Int>) -> Double): List<Int>? {
        val chains = ArrayList<MutableList<Int>>()
        for (i in sorted) if (chains.isNotEmpty() && i - chains.last().last() <= jump) chains.last() += i else chains += mutableListOf(i)
        return chains.maxByOrNull(worth)
    }

    /** Power iteration on the 6 by 6 matrix of how the channels move together. */
    private fun mainDirection(y: Array<DoubleArray>, from: Int, to: Int): DoubleArray {
        val m = Array(C) { a -> DoubleArray(C) { b -> var s = 0.0; for (i in from until to) s += y[a][i] * y[b][i]; s } }
        var v = DoubleArray(C) { sqrt(m[it][it]) + 1e-6 * (it + 1) }
        repeat(60) {
            val w = DoubleArray(C) { a -> (0 until C).sumOf { b -> m[a][b] * v[b] } }
            val len = sqrt(w.sumOf { it * it })
            if (len < 1e-12) return v
            v = DoubleArray(C) { w[it] / len }
        }
        return v
    }

    private fun spread(x: List<Double>): Double {
        val mean = x.average()
        return sqrt(x.sumOf { (it - mean) * (it - mean) } / x.size) / mean
    }

    private fun median(x: List<Double>): Double {
        val s = x.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }
}
