package com.noop.analytics

import kotlin.math.abs
import kotlin.math.floor

/**
 * The numbers behind the Trends tab: one period against the one before it, what is usual for this person,
 * and personal bests. Pure maths over "yyyy-MM-dd" keyed daily values; days with no reading are absent.
 */
object TrendCompare {

    /** Fewer readings than this on either side and the two periods are not compared. */
    const val minPerSide = 3

    /** Readings needed before a usual range means anything. */
    const val minForUsual = 7

    /** How a figure is judged. [same] is the change, in the figure's own unit, too small to mention. */
    data class Rule(val higherIsBetter: Boolean, val same: Double)

    enum class Verdict { BETTER, SAME, WORSE }

    data class Change(val before: Double, val now: Double, val verdict: Verdict, val weight: Double) {
        val delta: Double get() = now - before
    }

    fun compare(before: List<Double>, now: List<Double>, rule: Rule): Change? {
        if (before.size < minPerSide || now.size < minPerSide) return null
        return change(before.average(), now.average(), rule)
    }

    /** [weight] is the change counted in "too small to mention" steps, so different figures can be ranked. */
    fun change(before: Double, now: Double, rule: Rule): Change {
        val d = now - before
        val verdict = when {
            abs(d) < rule.same -> Verdict.SAME
            (d > 0) == rule.higherIsBetter -> Verdict.BETTER
            else -> Verdict.WORSE
        }
        return Change(before, now, verdict, abs(d) / rule.same)
    }

    /** The middle 60 % of the person's own days, with the smallest and largest seen for the scale. */
    data class Usual(val low: Double, val high: Double, val min: Double, val max: Double) {
        /** 0..1 on a bar whose middle third is the usual range. */
        fun position(v: Double): Float {
            val span = high - low
            if (span <= 0.0) return if (v < low) 0.2f else if (v > high) 0.8f else 0.5f
            return (1.0 / 3 + (v - low) / span / 3).coerceIn(0.0, 1.0).toFloat()
        }
    }

    fun usual(values: List<Double>): Usual? {
        if (values.size < minForUsual) return null
        val s = values.sorted()
        return Usual(quantile(s, 0.2), quantile(s, 0.8), s.first(), s.last())
    }

    enum class Standing { NORMAL, GREAT, LOW, HIGH }

    fun standing(v: Double, usual: Usual, higherIsBetter: Boolean): Standing = when {
        v in usual.low..usual.high -> Standing.NORMAL
        (v > usual.high) == higherIsBetter -> Standing.GREAT
        v > usual.high -> Standing.HIGH
        else -> Standing.LOW
    }

    internal fun quantile(sorted: List<Double>, q: Double): Double {
        val x = (sorted.size - 1) * q
        val i = floor(x).toInt()
        val j = minOf(i + 1, sorted.size - 1)
        return sorted[i] + (sorted[j] - sorted[i]) * (x - i)
    }

    data class Best(val day: String, val value: Double)

    /** The best day so far; on a tie the first one keeps the record. */
    fun best(byDay: Map<String, Double>, higherIsBetter: Boolean): Best? =
        byDay.entries.sortedBy { it.key }
            .fold(null as Best?) { b, (d, v) ->
                if (b == null || (if (higherIsBetter) v > b.value else v < b.value)) Best(d, v) else b
            }
}
