package com.noop.notif

import com.noop.widget.StressPoint
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoticesTest {

    private val now = 1_800_000_000L
    private fun at(hoursAgo: Double, level: Double?, moving: Boolean = false) = StressPoint(now - (hoursAgo * 3_600).toLong(), level, moving)

    @Test fun aFreshRiseIsNews() = assertTrue(Notices.rising(listOf(at(2.0, 1.0), at(1.0, 2.4)), now))

    @Test fun whatIsNotNewsStaysQuiet() {
        assertFalse("nothing read", Notices.rising(emptyList(), now))
        assertFalse("only one reading", Notices.rising(listOf(at(1.0, 2.4)), now))
        assertFalse("already high before", Notices.rising(listOf(at(2.0, 2.2), at(1.0, 2.4)), now))
        assertFalse("not high", Notices.rising(listOf(at(2.0, 1.0), at(1.0, 1.9)), now))
        assertFalse("moving", Notices.rising(listOf(at(2.0, 1.0), at(1.0, 2.4, moving = true)), now))
        assertFalse("old", Notices.rising(listOf(at(5.0, 1.0), at(4.0, 2.4)), now))
    }
}
