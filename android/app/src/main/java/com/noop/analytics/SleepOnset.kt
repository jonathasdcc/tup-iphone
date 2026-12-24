package com.noop.analytics

import com.noop.data.GravitySample
import com.noop.data.HrSample
import kotlin.math.sqrt

/**
 * The moment someone fell asleep, inside a stretch that is already known to hold sleep.
 *
 * Lying still is not sleeping: the still stretch begins when a person settles down, a quarter of an hour
 * before sleep on average. Sleep begins at the first minute from which the wrist stays calm AND the pulse has
 * already come down to where it stays afterwards. Checked against 31 nights scored in a sleep laboratory
 * (sleep-accel, Walch 2019): the start was 17 minutes early on average, and is within 4 with this rule.
 *
 * Silence in the recording is skipped, never read as movement or as calm.
 */
internal object SleepOnset {
    private const val MINUTE = 60L
    private const val CALM_MINUTES = 15
    /** A minute with a larger share of moving seconds than this is a minute awake. */
    private const val MOVING_SHARE = 0.16
    private const val MIN_CALM_SEEN = 3
    private const val MIN_READINGS = 6

    /** The pulse of the next half hour, and of the hour that follows falling asleep. */
    private const val SOON_FROM = 5
    private const val SOON_TO = 30
    private const val SOON_RISE = 1.0
    private const val LATER_FROM = 20
    private const val LATER_TO = 90
    private const val LATER_RISE = 5.0

    /** Nobody is given more than this lying awake; past it the first guess stands. */
    private const val MAX_WAIT = 180

    /** When sleep began in [start]..[end], or [start] when it cannot be told. At least [keep] seconds are left. */
    fun find(start: Long, end: Long, gravity: List<GravitySample>, hr: List<HrSample>, keep: Long): Long {
        val first = Math.floorDiv(start, MINUTE)
        val minutes = (minOf(Math.floorDiv(end, MINUTE), first + MAX_WAIT + LATER_TO) - first).toInt()
        val latest = minOf((end - keep) / MINUTE - first, MAX_WAIT.toLong(), (minutes - LATER_FROM).toLong()).toInt()
        if (latest <= 0) return start

        val moving = moving(gravity, first, minutes)
        val pulse = pulse(hr, first, minutes)
        fun later(from: Int, to: Int): Double? =
            (from until minOf(to, minutes)).mapNotNull { pulse[it] }.takeIf { it.isNotEmpty() }?.let(HrvAnalyzer::median)

        for (m in 0..latest) {
            if (moving[m] == null) continue
            val ahead = (m until minOf(m + CALM_MINUTES, minutes)).mapNotNull { moving[it] }
            if (ahead.size < MIN_CALM_SEEN || ahead.any { it > MOVING_SHARE }) continue
            val now = pulse[m]
            if (now != null) {
                val soon = later(m + SOON_FROM, m + SOON_TO)
                if (soon != null && now > soon + SOON_RISE) continue
                val settled = later(m + LATER_FROM, m + LATER_TO)
                if (settled != null && now > settled + LATER_RISE) continue
            }
            return maxOf(start, (first + m) * MINUTE)
        }
        return start
    }

    /** Share of the readings of each minute in which the wrist moved; null where nothing was recorded. */
    private fun moving(gravity: List<GravitySample>, first: Long, minutes: Int): Array<Double?> {
        val seen = IntArray(minutes)
        val moved = IntArray(minutes)
        var last: GravitySample? = null
        for (g in gravity) {
            val p = last
            last = g
            val m = Math.floorDiv(g.ts, MINUTE) - first
            if (p == null || m < 0 || m >= minutes) continue
            // Across a silence the wrist has turned at some moment, not in this second.
            if (g.ts - p.ts > MINUTE) continue
            val dx = g.x - p.x
            val dy = g.y - p.y
            val dz = g.z - p.z
            seen[m.toInt()] += 1
            if (sqrt(dx * dx + dy * dy + dz * dz) >= SleepStager.gravityStillThresholdG) moved[m.toInt()] += 1
        }
        return Array(minutes) { if (seen[it] < MIN_READINGS) null else moved[it].toDouble() / seen[it] }
    }

    /** The pulse of each minute, as the median of the five around it. */
    private fun pulse(hr: List<HrSample>, first: Long, minutes: Int): Array<Double?> {
        val of = HashMap<Long, MutableList<Double>>()
        for (h in hr) {
            val m = Math.floorDiv(h.ts, MINUTE) - first
            if (m in -2L..minutes + 2L && h.bpm in 25..220) of.getOrPut(m) { ArrayList() }.add(h.bpm.toDouble())
        }
        val each = of.mapValues { HrvAnalyzer.median(it.value) }
        return Array(minutes) { m ->
            (m - 2L..m + 2L).mapNotNull { each[it] }.takeIf { it.isNotEmpty() }?.let(HrvAnalyzer::median)
        }
    }
}
