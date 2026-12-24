package com.noop.analytics

import com.noop.data.DailyMetric
import java.time.LocalDate
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow

/**
 * The four signs of the Health page, each against the person's own nights: where the last one landed, and from
 * which number on it stops being good. Heart variation only worries when it falls and the resting heart rate
 * only when it rises; breathing and skin temperature worry both ways.
 *
 * Nothing is judged before [Baselines.minNightsTrust] nights. The limits are rounded outward to the figure on
 * screen and the figure is judged as shown, so "below 52" on the page always means what it says.
 */
object HealthSigns {

    enum class Sign(val key: String, internal val decimals: Int, internal val low: Boolean, internal val high: Boolean) {
        HRV("hrv", 0, true, false),
        RESTING("rhr", 0, false, true),
        BREATH("resp", 1, true, true),
        SKIN("skin", 1, true, true),
    }

    enum class Level { NORMAL, WATCH, FAR }

    /**
     * One sign on one night. [low] and [high] are where it leaves the usual; null on a side that does not
     * matter, and both null (with [level]) while the usual is still being learned. [at] is the place on the
     * bar, 0 to 1: the usual fills the middle, and the two steps outside it take an eighth each.
     */
    data class Reading(
        val sign: Sign, val day: String, val value: Double, val usual: Double?, val low: Double?, val high: Double?,
        val level: Level?, val at: Float, val nights: Int,
    ) {
        val above: Boolean get() = usual != null && value > usual
    }

    private const val WATCH = VitalBands.sigmaK
    private const val FAR = 3.0

    /** Skin temperature is stored either as degrees or as the difference from the usual; both are read as the difference. */
    private fun raw(sign: Sign, d: DailyMetric): Double? = when (sign) {
        Sign.HRV -> d.avgHrv
        Sign.RESTING -> d.restingHr?.toDouble()
        Sign.BREATH -> d.respRateBpm
        Sign.SKIN -> d.skinTempDevC
    }

    /** Rows the app worked out itself carry its own source; anything else was imported. */
    private fun measuredHere(d: DailyMetric): Boolean = d.deviceId.endsWith("-noop")

    private fun round(v: Double, decimals: Int): Double = 10.0.pow(decimals).let { Math.round(v * it) / it }
    private fun down(v: Double, decimals: Int): Double = 10.0.pow(decimals).let { floor(v * it + 1e-6) / it }
    private fun up(v: Double, decimals: Int): Double = 10.0.pow(decimals).let { ceil(v * it - 1e-6) / it }

    /** [sign] on [row], against the nights before it. Null when that night did not bring it. */
    fun on(sign: Sign, row: DailyMetric, days: List<DailyMetric>): Reading? {
        val found = raw(sign, row)
        val before = days.filter { it.day < row.day }
        if (found == null) {
            // The first nights have a temperature but no difference yet.
            val warmth = row.skinTempC?.takeIf { sign == Sign.SKIN } ?: return null
            return Reading(sign, row.day, warmth, null, null, null, null, 0.5f, before.count { it.skinTempC != null })
        }
        val absolute = sign == Sign.SKIN && VitalBands.isAbsoluteSkinTemp(found)
        val series = VitalBands.calendarSeries(before.filter { measuredHere(it) == measuredHere(row) }.map { it.day to raw(sign, it) } + (row.day to null)).dropLast(1)
        val history = if (sign == Sign.SKIN) VitalBands.skinTempHistory(found, series) else series
        // Nights another app measured only lend their spread; the usual comes from nights measured alike.
        val lent = before.filter { measuredHere(it) != measuredHere(row) }.takeLast(Baselines.steadyWindowDays)
            .mapNotNull { raw(sign, it) }.takeIf { sign != Sign.SKIN }.orEmpty()
        val cfg = when (sign) {
            Sign.HRV -> Baselines.hrvCfg
            Sign.RESTING -> Baselines.restingHRCfg
            Sign.BREATH -> Baselines.respCfg
            Sign.SKIN -> if (absolute) Baselines.metricCfg.getValue("skin_temp") else VitalBands.skinTempDeviationCfg
        }
        val state = Baselines.steady(history.takeLast(Baselines.steadyWindowDays), cfg, lent = lent)
        if (!state.trusted) return Reading(sign, row.day, round(found, sign.decimals), null, null, null, null, 0.5f, state.nValid)
        val base = if (sign == Sign.SKIN) 0.0 else state.baseline
        val value = round(if (absolute) found - state.baseline else found, sign.decimals)
        val sigma = Baselines.sigma(state)
        val low = down(base - WATCH * sigma, sign.decimals)
        val high = up(base + WATCH * sigma, sign.decimals)
        val farLow = down(base - FAR * sigma, sign.decimals)
        val farHigh = up(base + FAR * sigma, sign.decimals)
        val level = when {
            sign.low && value < farLow || sign.high && value > farHigh -> Level.FAR
            sign.low && value < low || sign.high && value > high -> Level.WATCH
            else -> Level.NORMAL
        }
        return Reading(
            sign, row.day, value, round(base, sign.decimals), low.takeIf { sign.low }, high.takeIf { sign.high }, level,
            place(value, base, low, high, farLow, farHigh, sigma), state.nValid,
        )
    }

    private fun place(v: Double, base: Double, low: Double, high: Double, farLow: Double, farHigh: Double, sigma: Double): Float {
        val steps = when {
            v < farLow -> -FAR - (farLow - v) / sigma
            v < low -> -WATCH - (low - v) / (low - farLow)
            v > farHigh -> FAR + (v - farHigh) / sigma
            v > high -> WATCH + (v - high) / (farHigh - high)
            v < base -> -WATCH * (base - v) / (base - low)
            v > base -> WATCH * (v - base) / (high - base)
            else -> 0.0
        }
        return ((steps + 4) / 8).coerceIn(0.03, 0.97).toFloat()
    }

    /** Each sign on the newest night that brought it, at most a week old. */
    fun latest(days: List<DailyMetric>, today: String): List<Reading> = Sign.entries.mapNotNull { sign ->
        val row = Baselines.freshestCarried(
            days.filter { it.day <= today && (raw(sign, it) != null || sign == Sign.SKIN && it.skinTempC != null) }.sortedBy { it.day }.map { it.day to it }, today,
        )?.second
        row?.let { on(sign, it, days) }
    }

    /** The signs of one night only. */
    fun night(row: DailyMetric?, days: List<DailyMetric>): List<Reading> =
        if (row == null) emptyList() else Sign.entries.mapNotNull { on(it, row, days) }

    /** The last [count] nights of [sign] that have a figure, oldest first, each judged as it was then. */
    fun past(sign: Sign, days: List<DailyMetric>, until: String, count: Int = 14): List<Reading> {
        val from = runCatching { LocalDate.parse(until).minusDays(count - 1L).toString() }.getOrNull() ?: return emptyList()
        return days.filter { it.day in from..until && raw(sign, it) != null }.sortedBy { it.day }.mapNotNull { on(sign, it, days) }
    }

    // MARK: - What may have weighed

    enum class Cause { SLEEP, EFFORT, ALCOHOL, LATE_MEAL, STRESS }

    /** [value] is minutes asleep or Effort on its stored scale of 0 to 100. An answer has none. */
    data class Why(val cause: Cause, val good: Boolean, val value: Double? = null)

    private const val SLEPT_WELL = 420.0
    private const val SLEPT_LITTLE = 360.0
    private const val LIGHT_DAY = 48.0
    private const val HARD_DAY = 66.0

    /**
     * What the app knows about the night of [day] that usually moves these signs: time asleep, the Effort of the
     * day before and the answers of that morning ([answers], by question). It says what happened, not that it
     * was the cause. A figure in between says nothing and is left out.
     */
    fun reasons(day: String, days: List<DailyMetric>, answers: Map<String, Boolean>): List<Why> = buildList {
        val row = days.lastOrNull { it.day == day }
        row?.totalSleepMin?.let {
            if (it >= SLEPT_WELL || it < SLEPT_LITTLE) add(Why(Cause.SLEEP, it >= SLEPT_WELL, it))
        }
        val eve = runCatching { LocalDate.parse(day).minusDays(1).toString() }.getOrNull()
        days.lastOrNull { it.day == eve }?.strain?.let {
            if (it >= HARD_DAY || it < LIGHT_DAY) add(Why(Cause.EFFORT, it < LIGHT_DAY, it))
        }
        val (meal, alcohol) = MorningCheck.questions
        answers[alcohol]?.let { add(Why(Cause.ALCOHOL, !it)) }
        if (answers[meal] == true) add(Why(Cause.LATE_MEAL, false))
        if (answers[MorningCheck.questions.last()] == true) add(Why(Cause.STRESS, false))
    }
}
