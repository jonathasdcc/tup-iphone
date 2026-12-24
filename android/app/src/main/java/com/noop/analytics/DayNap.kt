package com.noop.analytics

import com.noop.data.GravitySample
import com.noop.data.HrRow
import com.noop.data.HrSample

/**
 * Finds a nap in the day so far: a stretch where the wrist barely moves while the heart settles near its
 * resting rate. Reading minute by minute, instead of only the longest quiet stretch, keeps a nap apart from
 * the desk or the sofa around it. A strap off the wrist is still too, so without heart rate there is no nap.
 */
object DayNap {

    /** [sure] goes straight into the day; otherwise the person is asked. */
    data class Found(val nap: NapCandidate, val sure: Boolean)

    const val MIN_MINUTES = 20
    const val MAX_MINUTES = 180

    /** Naps are looked for from 9:00 on: before that a quiet stretch is the end of the night. */
    const val DAY_STARTS_HOUR = 9
    const val DAY_ENDS_HOUR = 21

    private const val STILL_G = 0.08
    private const val VERY_STILL_G = 0.04
    private const val SURE_ABOVE_RESTING = 8
    private const val MAYBE_ABOVE_RESTING = 12

    /** Turning over or a short waking does not end a nap. */
    private const val BREAK_MINUTES = 3

    /** Where today's search begins: 9:00, or an hour after waking up when that is later. */
    fun searchFrom(nowSec: Long, offsetSec: Long, wokeAt: Long?): Long {
        val midnight = Math.floorDiv(nowSec + offsetSec, 86_400L) * 86_400L - offsetSec
        return maxOf(midnight + DAY_STARTS_HOUR * 3_600L, wokeAt?.plus(3_600L) ?: 0L)
    }

    /** True when [start] is a time of day a nap can begin. */
    fun inDaytime(start: Long, offsetSec: Long): Boolean =
        Math.floorMod(start + offsetSec, 86_400L) / 3_600L in DAY_STARTS_HOUR until DAY_ENDS_HOUR

    /** A sleep that is short and begins by day. */
    fun isNap(start: Long, stagesJSON: String?, offsetSec: Long): Boolean =
        inDaytime(start, offsetSec) && (SleepStageTotals.minutes(stagesJSON)?.inBed ?: 0.0) < MAX_MINUTES

    /**
     * The latest finished nap in the window, or null. One still going on at the last reading waits for the
     * next sync, so it is never kept with half its length. [taken] are spans already told: sleep, workouts
     * and naps the person refused.
     */
    fun find(
        gravity: List<GravitySample>, hr: List<HrRow>, restingHr: Int?, taken: List<Pair<Long, Long>> = emptyList(),
    ): Found? {
        if (gravity.size < 2) return null
        val motion = WorkoutDetector.activitySeries(gravity)
        val smooth = WorkoutDetector.smoothedIntensity(motion, 120.0)
        val moves = HashMap<Long, Double>()
        val movesN = HashMap<Long, Int>()
        for (i in motion.indices) {
            val m = motion[i].ts / 60
            moves.merge(m, smooth[i], Double::plus)
            movesN.merge(m, 1, Int::plus)
        }
        val beats = HashMap<Long, Double>()
        val beatsN = HashMap<Long, Int>()
        for (r in hr) if (r.bpm in 25..220) {
            beats.merge(r.ts / 60, r.bpm.toDouble(), Double::plus)
            beatsN.merge(r.ts / 60, 1, Int::plus)
        }
        if (beats.isEmpty()) return null
        fun still(m: Long): Double? = movesN[m]?.let { moves.getValue(m) / it }
        /** Five minutes around [m], so one high reading does not split the nap. */
        fun heart(m: Long): Double? {
            var sum = 0.0
            var n = 0
            for (k in m - 2..m + 2) beatsN[k]?.let { sum += beats.getValue(k); n += it }
            return if (n == 0) null else sum / n
        }
        fun asleep(m: Long): Boolean {
            val g = still(m) ?: return false
            val h = heart(m) ?: return false
            return g <= STILL_G && (restingHr == null || h <= restingHr + MAYBE_ABOVE_RESTING)
        }

        val first = motion.first().ts / 60
        val last = motion.last().ts / 60
        val runs = ArrayList<Pair<Long, Long>>()
        var from = -1L
        var to = -1L
        for (m in first..last) if (asleep(m)) {
            if (from < 0 || m - to > BREAK_MINUTES + 1) {
                if (from >= 0) runs += from to to
                from = m
            }
            to = m
        }
        if (from >= 0) runs += from to to

        val sorted = gravity.sortedBy { it.ts }
        val pulse = hr.map { HrSample("", it.ts, it.bpm) }
        for ((a, b) in runs.asReversed()) {
            if (last - b <= BREAK_MINUTES + 1) continue
            val minutes = b - a + 1
            if (minutes !in MIN_MINUTES..MAX_MINUTES) continue
            val end = (b + 1) * 60
            // The rest before the nap is still too: it starts where the sleep does.
            val start = SleepOnset.find(a * 60, end, sorted, pulse, keep = 0)
            if (end - start < MIN_MINUTES * 60) continue
            val asleepFrom = start / 60
            if (taken.any { (s, e) -> start < e && s < end }) continue
            val inside = (asleepFrom..b).filter { beatsN[it] != null }
            if (inside.size < (b - asleepFrom + 1) / 2) continue
            val mean = inside.sumOf { beats.getValue(it) } / inside.sumOf { beatsN.getValue(it) }
            val quiet = (asleepFrom..b).mapNotNull(::still).average()
            val sure = restingHr != null && mean <= restingHr + SURE_ABOVE_RESTING && quiet <= VERY_STILL_G
            return Found(NapCandidate(start, end, mean.toInt(), if (sure) 0.9 else 0.5), sure)
        }
        return null
    }
}
