package com.noop.analytics

import com.noop.data.GravitySample
import com.noop.data.HrSample
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * What a night looks like on a strap whose history brings motion but no heart rate (WHOOP 4.0 layout v25).
 *
 * With the app closed such a strap gives a heart rate only when the phone visits it, so an hour without one
 * says "no visit", not "off the wrist". These rules tell the two apart, and use what little heart rate there
 * is to take the sofa and the lie-in off the ends of the night. On a strap that banks both together they
 * change nothing but the ends, and only where motion AND heart rate say awake.
 */
internal object NightWear {
    private const val MINUTE = 60L

    /** Fewer minutes than this outside the run cannot say how the strap behaves. */
    private const val MIN_OUTSIDE_MINUTES = 30
    private const val BANKED_TOGETHER = 0.5

    /**
     * Does this strap bank heart rate along with motion? Asked of the minutes OUTSIDE [p], where the answer
     * does not depend on the night in question. True when it cannot tell, which keeps the older rule.
     */
    fun hrComesWithMotion(p: SleepStager.Period, grav: List<GravitySample>, hr: List<HrSample>): Boolean {
        val withHr = HashSet<Long>()
        for (s in hr) withHr.add(s.ts / MINUTE)
        var minutes = 0
        var both = 0
        var last = Long.MIN_VALUE
        for (g in grav) {
            if (g.ts in p.start..p.end) continue
            val m = g.ts / MINUTE
            if (m == last) continue
            last = m
            minutes += 1
            if (m in withHr) both += 1
        }
        return minutes < MIN_OUTSIDE_MINUTES || both >= minutes * BANKED_TOGETHER
    }

    private const val HOLE_S = 3 * 3600L

    /**
     * Cuts a run where the strap recorded nothing at all for [HOLE_S] or more. Stillness on both sides of a
     * day with a flat battery used to join into one stretch too long to be a night, and the real night in it
     * went with it. Pieces are kept only where someone turned over in them.
     */
    fun splitAtHoles(runs: List<SleepStager.Period>, grav: List<GravitySample>): List<SleepStager.Period> {
        val holes = ArrayList<Pair<Long, Long>>()
        for (i in 1 until grav.size) if (grav[i].ts - grav[i - 1].ts >= HOLE_S) holes.add(grav[i - 1].ts to grav[i].ts)
        if (holes.isEmpty()) return runs
        return runs.flatMap { run ->
            val out = ArrayList<SleepStager.Period>()
            var from = run.start
            for ((last, next) in holes) {
                if (last < from || next > run.end) continue
                if (last > from) out.add(run.copy(start = from, end = last))
                from = next
            }
            if (out.isEmpty() && from == run.start) return@flatMap listOf(run)
            if (run.end > from) out.add(run.copy(start = from))
            // A piece that never turns over could as well be a strap on a table: then nothing changes.
            out.filter { turnsLikeASleeper(it, grav) }.ifEmpty { listOf(run) }
        }
    }

    private const val JOIN_MAX_S = 90 * MINUTE
    private const val JOIN_AWAKE_MAX_S = 15 * MINUTE

    /**
     * Gives a night back the short pieces before it that only a silence in the recording cut off. They used to
     * be thrown away for being short, and the night began when the recording came back. [asleep] is asked of the
     * earlier piece; a strap taken off in between, or a real stretch of moving about, keeps them apart. Only the
     * start moves, and only for pieces that begin at night: by day a silence says nothing.
     */
    fun joinAcrossSilence(
        runs: List<SleepStager.Period>, grav: List<GravitySample>, wristOff: List<Pair<Long, Long>>,
        tzOffsetSeconds: Long, asleep: (SleepStager.Period) -> Boolean,
    ): List<SleepStager.Period> {
        val silent = SleepStager.maxGapMin * MINUTE
        val silences = ArrayList<Pair<Long, Long>>()
        for (i in 1 until grav.size) if (grav[i].ts - grav[i - 1].ts > silent) silences.add(grav[i - 1].ts to grav[i].ts)
        if (silences.isEmpty()) return runs
        val whole = SleepStager.minSleepMin * MINUTE
        fun belongs(piece: SleepStager.Period, night: SleepStager.Period): Boolean {
            val gap = night.start - piece.end
            if (gap !in 0..JOIN_MAX_S || night.end - night.start <= whole || piece.end - piece.start > whole) return false
            val quiet = silences.sumOf { (a, b) -> maxOf(0L, minOf(b, night.start) - maxOf(a, piece.end)) }
            return quiet > silent && gap - quiet <= JOIN_AWAKE_MAX_S &&
                wristOff.none { (a, b) -> a < night.start && b > piece.end } &&
                SleepStager.isOvernightOnset(piece.start, tzOffsetSeconds) && asleep(piece)
        }
        val out = ArrayDeque<SleepStager.Period>()
        for (run in runs.asReversed()) {
            // Between two pieces of sleep there may be a run of moving; a joined night swallows it.
            val at = out.indexOfFirst { it.stage == "sleep" }
            val night = out.getOrNull(at)
            if (run.stage == "sleep" && night != null && belongs(run, night)) {
                repeat(at + 1) { out.removeFirst() }
                out.addFirst(night.copy(start = run.start))
            } else out.addFirst(run)
        }
        return out.toList()
    }

    private const val POSTURE_BIN_S = 5 * MINUTE
    private const val POSTURE_TURN_DEG = 12.0
    private const val HOURS_PER_TURN = 3.0
    private const val HR_HOURS_FRACTION = 0.5

    /**
     * Was the strap on a wrist through [p]? A sleeper turns over many times a night and a strap on a table
     * never does. A pulse seen in half of the hours is proof enough on its own.
     */
    fun worn(p: SleepStager.Period, grav: List<GravitySample>, hr: List<HrSample>): Boolean {
        val hours = (p.end - p.start) / 3600.0
        val hrHours = hr.asSequence().filter { it.ts in p.start..p.end }.map { (it.ts - p.start) / 3600 }.distinct().count()
        if (hrHours >= hours * HR_HOURS_FRACTION) return true
        return turnsLikeASleeper(p, grav)
    }

    private fun turnsLikeASleeper(p: SleepStager.Period, grav: List<GravitySample>): Boolean =
        postureTurns(p, grav) >= maxOf(1, ((p.end - p.start) / 3600.0 / HOURS_PER_TURN).toInt())

    internal fun postureTurns(p: SleepStager.Period, grav: List<GravitySample>): Int {
        val sums = java.util.TreeMap<Long, DoubleArray>()
        for (g in grav) {
            if (g.ts !in p.start..p.end) continue
            val a = sums.getOrPut((g.ts - p.start) / POSTURE_BIN_S) { DoubleArray(3) }
            a[0] += g.x; a[1] += g.y; a[2] += g.z
        }
        var turns = 0
        var held: DoubleArray? = null
        for (v in sums.values) {
            val h = held
            if (h == null) { held = v; continue }
            val norm = sqrt(h[0] * h[0] + h[1] * h[1] + h[2] * h[2]) * sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
            if (norm <= 0.0) continue
            val cos = ((h[0] * v[0] + h[1] * v[1] + h[2] * v[2]) / norm).coerceIn(-1.0, 1.0)
            if (Math.toDegrees(acos(cos)) >= POSTURE_TURN_DEG) { turns += 1; held = v }
        }
        return turns
    }

    private const val EDGE_BIN_S = 5 * MINUTE
    private const val EDGE_HR_REACH_S = 15 * MINUTE
    private const val EDGE_MAX_S = 4 * 3600L
    private const val EDGE_MIN_S = 15 * MINUTE
    private const val AWAKE_HR = 1.10
    private const val AWAKE_MOTION = 2.5
    private const val AWAKE_MOTION_FLOOR = 0.03

    /**
     * [p] without the still-but-awake stretches at its ends. A stretch goes only while BOTH hold: it moves
     * clearly more than the middle of the night, and the pulse nearest to it is clearly above the night's.
     * No pulse near by means no change: the edge is then a guess, and a guess must not move the clock.
     */
    fun trimmed(p: SleepStager.Period, grav: List<GravitySample>, deltas: List<Double>, hr: List<HrSample>): SleepStager.Period {
        val span = p.end - p.start
        val n = (span / EDGE_BIN_S).toInt()
        if (n < SleepStager.minSleepMin / 5 + 3) return p
        val total = IntArray(n)
        val moving = IntArray(n)
        for (i in grav.indices) {
            val t = grav[i].ts
            if (t < p.start || t >= p.start + n * EDGE_BIN_S) continue
            val b = ((t - p.start) / EDGE_BIN_S).toInt()
            total[b] += 1
            if (deltas[i] >= SleepStager.gravityStillThresholdG) moving[b] += 1
        }
        fun share(b: Int) = if (total[b] == 0) 0.0 else moving[b].toDouble() / total[b]
        val near = hr.filter { it.ts in (p.start - EDGE_HR_REACH_S)..(p.end + EDGE_HR_REACH_S) }
        val core = (n / 4) until (n - n / 4)
        val coreFrom = p.start + core.first * EDGE_BIN_S
        val coreTo = p.start + (core.last + 1) * EDGE_BIN_S
        val coreHr = near.filter { it.ts in coreFrom until coreTo }.map { it.bpm.toDouble() }
        if (coreHr.size < SleepStager.hrRefineMinSamples) return p
        val nightHr = HrvAnalyzer.median(coreHr)
        val nightMotion = HrvAnalyzer.median(core.map(::share))
        val motionBar = maxOf(nightMotion * AWAKE_MOTION, AWAKE_MOTION_FLOOR)
        fun awake(b: Int): Boolean {
            if (share(b) < motionBar) return false
            val from = p.start + b * EDGE_BIN_S
            val inBin = near.filter { it.ts in from until from + EDGE_BIN_S }
            val seen = inBin.ifEmpty {
                val mid = from + EDGE_BIN_S / 2
                val best = near.minByOrNull { kotlin.math.abs(it.ts - mid) }?.takeIf { kotlin.math.abs(it.ts - mid) <= EDGE_HR_REACH_S }
                    ?: return false
                near.filter { kotlin.math.abs(it.ts - best.ts) <= MINUTE }
            }
            return HrvAnalyzer.median(seen.map { it.bpm.toDouble() }) >= nightHr * AWAKE_HR
        }
        val most = minOf((EDGE_MAX_S / EDGE_BIN_S).toInt(), n - SleepStager.minSleepMin / 5 - 1)
        var lead = 0
        while (lead < most && awake(lead)) lead++
        var tail = 0
        while (lead + tail < most && awake(n - 1 - tail)) tail++
        val start = if (lead * EDGE_BIN_S >= EDGE_MIN_S) p.start + lead * EDGE_BIN_S else p.start
        val end = if (tail * EDGE_BIN_S >= EDGE_MIN_S) p.start + (n - tail) * EDGE_BIN_S else p.end
        return if (start == p.start && end == p.end) p else p.copy(start = start, end = end)
    }
}
