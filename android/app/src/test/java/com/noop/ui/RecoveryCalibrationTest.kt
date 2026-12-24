package com.noop.ui

import com.noop.analytics.Baselines
import com.noop.analytics.ChargeBaselines
import com.noop.data.DailyMetric
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Unit tests for [recoveryCalibrationNights], the pure helper behind the Today recovery cold-start
 * "Calibrating — N of 14 nights" affordance. Recovery is null until
 * Baselines.minNightsRecovery nights were measured by the strap; this surfaces honest progress instead of "No Data". N
 * is the HRV baseline's real `nValid` from folding the SAME day-keyed, epoch-aware history the recovery
 * engine folds. Mirrors the Swift RecoveryCalibrationTests case-for-case.
 */
class RecoveryCalibrationTest {

    private val seed = Baselines.minNightsRecovery // 14

    private fun day(d: String, hrv: Double?) = DailyMetric(deviceId = "my-whoop-noop", day = d, avgHrv = hrv)

    /** The UTC day-start epoch (seconds) for a "yyyy-MM-dd" key, computed exactly as
     *  [Baselines.foldHistory] does, so a test epoch lands on a real night boundary. */
    private fun epoch(dayKey: String): Double =
        LocalDate.parse(dayKey).atStartOfDay(ZoneOffset.UTC).toEpochSecond().toDouble()

    /** The helper takes the parallel HRV values + day keys the engine folds (#2525 passes the Charge HRV
     *  history); these cases build them from rows. */
    private fun nights(days: List<DailyMetric>, hasRecovery: Boolean, epoch: Double = 0.0): Int? =
        recoveryCalibrationNights(ChargeBaselines.resolve(emptyList(), days, days.last().day, epoch, 0.0), hasRecovery)

    @Test
    fun nullWhenRecoveryAlreadyExists() {
        val days = listOf(day("2026-01-01", 55.0), day("2026-01-02", 60.0))
        assertNull(nights(days, hasRecovery = true))
    }

    @Test
    fun zeroWhenNoNightHasHrvYet() {
        // Brand-new user (no valid HRV nights yet) → 0, so Charge reads "Calibrating — 0 of N"
        // rather than a bare "No data" (#335).
        val days = listOf(day("2026-01-01", null), day("2026-01-02", null))
        assertEquals(0, nights(days, hasRecovery = false))
    }

    @Test
    fun countsNightsCarryingHrvBelowSeed() {
        val days = listOf(day("2026-01-01", 55.0), day("2026-01-02", null), day("2026-01-03", 61.0))
        assertEquals(2, nights(days, hasRecovery = false))
    }

    @Test
    fun oneNightReportsOne() {
        assertEquals(1, nights(listOf(day("2026-01-01", 58.0)), hasRecovery = false))
    }

    @Test
    fun nullAtOrAboveSeed_doesNotClaimCalibrating() {
        // At/above the seed gate, the baseline should be usable; if recovery is still null it's some
        // other gap, so we must NOT show a misleading "calibrating 14 of 14".
        val days = (1..seed).map { day("2026-01-%02d".format(it), 55.0 + it) }
        assertNull(nights(days, hasRecovery = false))
    }

    @Test
    fun ignoresNullHrvNights() {
        val days = listOf(
            day("2026-01-01", 55.0), day("2026-01-02", null),
            day("2026-01-03", null), day("2026-01-04", 60.0),
        )
        assertEquals(2, nights(days, hasRecovery = false))
    }

    @Test
    fun ignoresOutOfRangeHrvNights() {
        // A physiologically implausible avgHrv (outside the HRV config bounds 5..250) does NOT advance
        // the recovery seed in Baselines.update, so it must not be counted here either — only the
        // in-range night does. Keeps the displayed N in step with the real nValid.
        val days = listOf(
            day("2026-01-01", 55.0),    // valid
            day("2026-01-02", 4.0),     // below minVal (5.0) → not a seed night
            day("2026-01-03", 999.0),   // above maxVal (250.0) → not a seed night
        )
        assertEquals(1, nights(days, hasRecovery = false))
    }

    // Bug B (#393 follow-up): recalibration must not strand a calibrating user on "Needs the strap".

    @Test
    fun recalibrationDropsPreEpochNights_soNTracksTheRealBaseline() {
        // Six in-range nights, then a manual "Recalibrate HRV baseline" epoch dated 2026-01-05: the
        // engine's fold DROPS the four pre-epoch nights, so the real nValid is the 2 post-epoch nights.
        // The old per-night bounds count was 6 (>= seed) and returned null, stranding the score side on
        // "Needs the strap"; N must now read 2 (a genuinely-calibrating baseline).
        val days = (1..6).map { day("2026-01-0$it", 55.0) }
        assertEquals(2, nights(days, hasRecovery = false, epoch = epoch("2026-01-05")))
    }

    @Test
    fun recalibrationLeavingSeededBaseline_stillReturnsNull() {
        // Enough nights after the recalibration: a null recovery is some OTHER gap, not calibrating.
        val days = (1..seed + 1).map { day("2026-01-%02d".format(it), 55.0) }
        assertNull(nights(days, hasRecovery = false, epoch = epoch("2026-01-02")))
    }

    @Test
    fun importedNightsDoNotCount() {
        val own = listOf(day("2026-01-20", 55.0), day("2026-01-21", 60.0))
        val imported = (1..19).map { day("2026-01-%02d".format(it), 90.0) }
        assertEquals(2, recoveryCalibrationNights(ChargeBaselines.resolve(imported, own, "2026-01-21", 0.0, 0.0), hasRecovery = false))
    }

    @Test
    fun aPastDayWasCalibratingOnlyWithANightOfItsOwn() {
        val own = (1..5).map { day("2026-01-0$it", if (it == 3) null else 55.0) }
        val b = ChargeBaselines.resolve(emptyList(), own, "2026-01-05", 0.0, 0.0)
        assertEquals(2, recoveryCalibrationNights(b, false, past = own[1]))
        assertNull(recoveryCalibrationNights(b, false, past = own[2]))
        assertEquals(3, recoveryCalibrationNights(b, false, past = own[3]))
    }

    @Test
    fun aHeldBackScoreHasNoPoints() {
        val own = (1..9).map { DailyMetric("my-whoop-noop", "2026-01-0$it", avgHrv = 55.0 + it, restingHr = 55, efficiency = 0.9) }
        val b = ChargeBaselines.resolve(emptyList(), own, "2026-01-09", 0.0, 0.0)
        assertEquals(emptyList<Any>(), recoveryChargeDrivers(b, own.last()))
        assertNull(recoveryReasons(b, own.last()))
    }

    @Test
    fun tomorrowIsNotForecastFromAnImportWhileCalibrating() {
        val imported = (1..12).map { day("2026-01-%02d".format(it), 90.0).copy(recovery = 60.0) }
        assertNull(tomorrow(imported + day("2026-01-20", 60.0), 7.0))
        assertEquals(false, tomorrow(imported, 7.0) == null)
    }
}
