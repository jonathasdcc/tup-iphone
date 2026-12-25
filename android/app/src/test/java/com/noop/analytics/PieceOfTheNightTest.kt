package com.noop.analytics

import com.noop.data.SleepSession
import com.noop.data.WhoopRepository
import com.noop.ui.consistencySeries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class PieceOfTheNightTest {
    private fun at(day: Int, h: Int, m: Int) = LocalDate.of(2026, 12, day).atTime(h, m).atZone(ZoneId.systemDefault()).toEpochSecond()
    private fun sleep(from: Long, to: Long, edited: Boolean = true) = SleepSession("my-whoop-noop", from, to, 0.95, userEdited = edited)
    private val night = sleep(at(24, 1, 30), at(24, 6, 1))
    private val piece = sleep(at(24, 2, 44), at(24, 2, 48))
    private val nap = sleep(at(24, 15, 1), at(24, 16, 28))

    @Test fun aPieceInsideTheNightIsNotANap() {
        assertEquals(listOf(night, nap), WhoopRepository.mergeSleep(emptyList(), listOf(night, piece, nap)))
        val healed = SleepSessionDedup.dedupe(listOf(night, piece, nap))
        assertEquals(listOf(night, nap), healed.kept)
        assertEquals(listOf(piece), healed.dropped)
    }

    @Test fun sleepsThatOnlyTouchStay() {
        val later = sleep(at(24, 5, 40), at(24, 8, 0))
        assertEquals(listOf(night, later), SleepSessionDedup.withoutInner(listOf(night, later)))
    }

    @Test fun napsAreNotBedtimes() {
        val nights = (18..23).map { sleep(at(it, 1, 10 + it), at(it, 7, 0)) } + night
        val naps = (19..24).flatMap { listOf(sleep(at(it, 9, 36), at(it, 11, 19)), sleep(at(it, 15, 1), at(it, 16, 28))) }
        val alone = consistencySeries(nights).latest!!
        assertEquals(alone, consistencySeries(nights + naps).latest!!, 0.001)
        assertTrue("$alone", alone > 80)
    }

    @Test fun aDayWithOnlyANapHasNoBedtime() {
        val nights = (18..23).map { sleep(at(it, 1, 0), at(it, 7, 0)) }
        assertEquals(100.0, consistencySeries(nights + nap).latest!!, 0.001)
    }
}
