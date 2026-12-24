package com.noop.analytics

import com.noop.data.SleepSession
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * What one night's Rest is measured against: how much sleep this person needs and how regular they have been.
 *
 * Read from the [windowDays] days BEFORE the night, so a stored Rest never moves when later nights arrive.
 * The result is written on the day's own row (`sleepNeedMin`, `sleepRegularity`), and
 * [RestScorer.restFromDaily] reads it there, so every screen scores the night the same way.
 */
object SleepContext {

    const val windowDays: Int = 28

    /** Fewer nights than this and regularity stays unknown (the neutral half credit). */
    const val minNights: Int = 5

    /** Minutes of night-to-night spread that empty the timing half; the Sleep tab's own scale. */
    const val timingSpreadMin: Double = 120.0

    /** A main night: [midSec] is the middle of the sleep in local seconds of the day, [hours] time asleep. */
    data class Night(val day: String, val midSec: Long, val hours: Double)

    data class Context(val needHours: Double, val regularity: Double?)

    fun forDay(day: String, nights: List<Night>, age: Int?): Context {
        val from = Baselines.cutoffKey(day, windowDays)
        val before = nights.filter { it.day >= from && it.day < day }
        return Context(RestScorer.personalizedNeedHours(before.map { it.hours }, age), regularity(before))
    }

    /** Half from sleeping at the same time, half from sleeping the same amount; null with too few nights. */
    fun regularity(nights: List<Night>): Double? {
        if (nights.size < minNights) return null
        val amount = VitalityEngine.sleepConsistency(nights.map { it.hours }) ?: return null
        val timing = (1.0 - midSpreadMin(nights) / timingSpreadMin).coerceIn(0.0, 1.0)
        return (amount + timing) / 2.0
    }

    /** Standard deviation of the mid-sleep time in minutes, around the clock so midnight is not a jump. */
    private fun midSpreadMin(nights: List<Night>): Double {
        val angles = nights.map { it.midSec / 86_400.0 * 2 * PI }
        val center = kotlin.math.atan2(angles.sumOf { kotlin.math.sin(it) }, angles.sumOf { kotlin.math.cos(it) })
        val meanSquare = angles.sumOf {
            val off = abs(it - center) % (2 * PI)
            val d = minOf(off, 2 * PI - off)
            d * d
        } / angles.size
        return sqrt(meanSquare) / (2 * PI) * 1_440.0
    }

    /** The longest block ending on each local day; naps drop out. */
    fun nights(sessions: List<SleepSession>, offsetSec: Long): List<Night> =
        sessions.filter { it.endTs > it.effectiveStartTs }
            .groupBy { AnalyticsEngine.dayString(it.endTs, offsetSec) }
            .map { (day, blocks) ->
                val main = blocks.maxBy { it.endTs - it.effectiveStartTs }
                val span = main.endTs - main.effectiveStartTs
                val efficiency = main.efficiency?.takeIf { it > 0.0 && it <= 1.0 } ?: 0.9
                Night(
                    day = day,
                    midSec = Math.floorMod(main.effectiveStartTs + span / 2 + offsetSec, 86_400L),
                    hours = span / 3_600.0 * efficiency,
                )
            }
            .sortedBy { it.day }
}
