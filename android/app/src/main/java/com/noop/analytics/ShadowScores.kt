package com.noop.analytics

import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * Two calculations on trial. They are stored beside the shown scores and never replace them:
 *  - Charge with HRV compared in log, so a fall of 20 % weighs the same at 30 ms and at 90 ms;
 *  - Effort with the highest heart rate this person actually held, instead of the age formula alone.
 */
object ShadowScores {

    const val KEY_RECOVERY_LN = "shadow_recovery_ln_hrv"
    const val KEY_PEAK = "shadow_hr_peak"
    const val KEY_MAX = "shadow_hr_max"
    const val KEY_STRAIN = "shadow_strain_real_max"

    /** How far back a held peak still counts, in days. */
    const val peakWindowDays: Int = 90

    /** Above this a held value is a sensor fault, not a heart. */
    private const val PLAUSIBLE_MAX = 220.0

    /**
     * The maximum learned from each day's held peak: the second highest day, so one bad reading or one odd day
     * cannot set it. Null unless it is above [formula]: never having pushed hard proves nothing.
     */
    fun learnedMax(dailyPeaks: List<Double>, formula: Double): Double? =
        dailyPeaks.filter { it <= PLAUSIBLE_MAX }.sortedDescending().getOrNull(1)?.takeIf { it > formula }

    fun lnHrvRecovery(
        hrv: Double,
        nights: List<Pair<String, Double>>,
        rhr: Double,
        rhrBaseline: BaselineState?,
        resp: Double?,
        respBaseline: BaselineState?,
        sleepPerf: Double?,
        skinTempDev: Double?,
    ): Double? {
        val scored = nights.filter { it.second > 0.0 }.ifEmpty { return null }
        if (hrv <= 0.0) return null
        return RecoveryScorer.recovery(
            hrv = ln(hrv), rhr = rhr, resp = resp,
            hrvBaseline = Baselines.foldHistory(scored.map { ln(it.second) }, Baselines.readinessHRVLnCfg, rejectHardOutliers = false),
            rhrBaseline = rhrBaseline, respBaseline = respBaseline, sleepPerf = sleepPerf, skinTempDev = skinTempDev,
        )
    }

    /** One day of the comparison the person can copy and send. */
    data class Line(
        val day: String, val recovery: Double?, val recoveryLn: Double?,
        val strain: Double?, val strainRealMax: Double?, val peak: Double?,
    )

    fun table(lines: List<Line>): String {
        fun n(v: Double?) = v?.roundToInt()?.toString() ?: "-"
        return (listOf("dia;recuperacao;recuperacao_log;esforco;esforco_max_real;pico_bpm") + lines.map {
            listOf(it.day, n(it.recovery), n(it.recoveryLn), n(it.strain), n(it.strainRealMax), n(it.peak)).joinToString(";")
        }).joinToString("\n")
    }
}
