package com.noop.analytics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The two calculations on trial, kept beside the shown ones and never shown as scores. */
class ShadowScoresTest {

    @Test
    fun oneHighDayIsNotEnoughToRaiseTheMaximum() {
        assertNull(ShadowScores.learnedMax(listOf(205.0, 170.0, 160.0), formula = 187.0))
    }

    @Test
    fun aMaximumSeenOnTwoDaysIsLearned() {
        assertEquals(196.0, ShadowScores.learnedMax(listOf(199.0, 196.0, 160.0), formula = 187.0)!!, 1e-9)
    }

    @Test
    fun neverLowersTheFormulaAndIgnoresImpossiblePeaks() {
        assertNull(ShadowScores.learnedMax(listOf(150.0, 151.0, 149.0), formula = 187.0))
        assertNull(ShadowScores.learnedMax(listOf(240.0, 235.0), formula = 187.0))
    }

    @Test
    fun aDropCountsTheSameAtAnyHrvLevelInLog() {
        fun score(level: Double) = ShadowScores.lnHrvRecovery(
            hrv = level * 0.8, nights = List(20) { "2026-10-%02d".format(it + 1) to level * (if (it % 2 == 0) 0.95 else 1.05) },
            rhr = 55.0, rhrBaseline = null, resp = null, respBaseline = null, sleepPerf = 0.85, skinTempDev = null,
        )!!
        assertEquals(score(30.0), score(90.0), 1e-6)
        assertTrue(score(30.0) < 50.0)
    }

    @Test
    fun theTableHasOneLinePerDayNewestFirst() {
        val text = ShadowScores.table(
            listOf(
                ShadowScores.Line("2026-10-02", 60.0, 64.4, 30.0, null, 171.0),
                ShadowScores.Line("2026-10-01", 55.0, null, 41.0, 33.0, 192.0),
            ),
        )
        assertEquals(
            "dia;recuperacao;recuperacao_log;esforco;esforco_max_real;pico_bpm\n" +
                "2026-10-02;60;64;30;-;171\n2026-10-01;55;-;41;33;192",
            text,
        )
    }
}
