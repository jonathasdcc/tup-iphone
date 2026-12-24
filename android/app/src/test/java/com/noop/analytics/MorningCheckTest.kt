package com.noop.analytics

import com.noop.data.JournalEntry
import com.noop.data.SleepSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class MorningCheckTest {
    private val zone = ZoneId.of("America/Sao_Paulo")
    private val today = LocalDate.of(2026, 12, 22)
    private fun ts(h: Int, m: Int = 0, day: LocalDate = today) = LocalDateTime.of(day, java.time.LocalTime.of(h, m)).atZone(zone).toEpochSecond()
    private fun block(start: Long, end: Long, edited: Boolean = false) = SleepSession("s", start, end, userEdited = edited)
    private val start = ts(23, 18, today.minusDays(1))
    private val end = ts(7, 5)
    private val before = (1L..10L).map { block(ts(23, 20, today.minusDays(it + 1)), ts(7, 0, today.minusDays(it))) }
    private fun heart(from: Long, to: Long) = (from..to step 600).toList()
    private val evening = ts(18, 0, today.minusDays(1))
    private fun ask(
        now: Long, night: List<SleepSession> = listOf(block(start, end)), heart: List<Long> = heart(evening, now),
        sync: Long? = now - 60, pending: Boolean = false, past: List<SleepSession> = before,
    ) = MorningCheck.night(past + night, MorningCheck.Strap(heart, sync, pending), now, zone, null)

    @Test fun `asks as soon as the person is up and the strap has sent the night`() {
        val n = ask(ts(7, 10))!!
        assertEquals(start to end, n.start to n.end)
        assertFalse(n.doubtful)
        assertTrue(n.found)
        assertNotNull(ask(ts(12, 0)))
        assertNull(ask(ts(19, 10)))
    }

    @Test fun `waits for the strap`() {
        assertNull(ask(ts(7, 10), pending = true))
        assertNull(ask(ts(7, 10), sync = ts(5, 0), heart = heart(evening, ts(5, 0))))
        assertNull(ask(ts(7, 10), sync = null, heart = emptyList()))
    }

    @Test fun `a look at the phone in the middle of the night is not waking up`() {
        assertNull(ask(ts(3, 10), listOf(block(start, ts(3, 0)))))
        assertNotNull(ask(ts(5, 40), listOf(block(start, ts(5, 30)))))
    }

    @Test fun `a nap is not a morning`() = assertNull(ask(ts(15, 0), listOf(block(ts(13, 0), ts(14, 0)))))

    @Test fun `a night split by getting up is one night`() {
        val n = ask(ts(7, 10), listOf(block(start, ts(3, 0)), block(ts(3, 40), end)))!!
        assertEquals(start to end, n.start to n.end)
        assertEquals(2, n.blocks.size)
    }

    @Test fun `a night with hardly any pulse is asked about, unless already corrected`() {
        val far = heart(evening, start) + heart(end, ts(7, 10))
        assertTrue(ask(ts(7, 10), heart = far)!!.doubtful)
        assertFalse(ask(ts(7, 10), listOf(block(start, end, edited = true)), heart = far)!!.doubtful)
        assertTrue(ask(ts(7, 10), listOf(block(ts(3, 30), end)))!!.doubtful)
    }

    @Test fun `much earlier than usual with no pulse to prove it is asked about`() {
        val early = ts(20, 30, today.minusDays(1))
        assertTrue(ask(ts(7, 10), listOf(block(early, end)), heart = heart(ts(23, 0, today.minusDays(1)), ts(7, 10)))!!.doubtful)
        assertFalse(ask(ts(7, 10), listOf(block(early, end)))!!.doubtful)
    }

    @Test fun `a missing night opens with the usual times`() {
        val n = ask(ts(8, 0), emptyList())!!
        assertFalse(n.found)
        assertTrue(n.doubtful)
        assertEquals(ts(23, 20, today.minusDays(1)) to ts(7, 0), n.start to n.end)
        assertNull(ask(ts(7, 20), emptyList()))
        assertNull(ask(ts(14, 0), emptyList()))
        assertNull(ask(ts(8, 0), emptyList(), sync = ts(6, 0)))
        assertNull(ask(ts(8, 0), emptyList(), heart = emptyList(), past = emptyList()))
    }

    @Test fun `answers open as they were the last time`() {
        val (ate, alcohol) = MorningCheck.questions
        fun e(day: Long, q: String, yes: Boolean) = JournalEntry("noop-journal", today.minusDays(day).toString(), q, yes)
        val a = MorningCheck.answers(listOf(e(3, ate, true), e(1, ate, false), e(2, alcohol, true), e(0, ate, true)), today.toString())
        assertEquals(listOf(false, true, false, false, false), a.yes)
        assertEquals("2026-12-21", a.from)
        assertNull(MorningCheck.answers(emptyList(), today.toString()).from)
    }

    @Test fun `an effect needs five days on each side`() {
        val (ate, alcohol) = MorningCheck.questions
        val recovery = (0L..19L).associate { today.minusDays(it).toString() to if (it % 3 == 0L) 50.0 else 70.0 }
        val rows = (0L..19L).flatMap { d ->
            val day = today.minusDays(d).toString()
            listOf(JournalEntry("j", day, alcohol, d % 3 == 0L), JournalEntry("j", day, ate, d < 3))
        } + JournalEntry("j", today.minusDays(120).toString(), ate, true)
        val h = MorningCheck.habits(rows, recovery, today)
        assertEquals(alcohol, h[0].question)
        assertEquals(-20.0, h[0].delta!!, 0.001)
        assertEquals(50.0, h[0].withIt!!, 0.001)
        assertEquals(70.0, h[0].withoutIt!!, 0.001)
        assertEquals(MorningCheck.Habit(ate, 3, 17, null, null), h[1])
        assertEquals(2, h[1].missingYes)
        assertEquals(5, h.size)
        assertTrue(MorningCheck.habits(rows, emptyMap(), today).all { it.yes + it.no == 0 })
    }
}
