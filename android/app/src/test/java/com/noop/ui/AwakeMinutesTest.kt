package com.noop.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AwakeMinutesTest {
    @Test fun sleptAndAwakeAddUpToTheTimesShown() {
        // 1:30 to 6:01 with 4h15 asleep.
        assertEquals(16, awakeMinutes(90 * 60L, 361 * 60L + 40, 255.0))
    }

    @Test fun nothingIsSaidWithoutAnswer() {
        assertNull(awakeMinutes(0, 3_600, null))
        assertNull(awakeMinutes(0, 3_600, 60.0))
        assertNull(awakeMinutes(0, 3_600, 0.0))
    }
}
