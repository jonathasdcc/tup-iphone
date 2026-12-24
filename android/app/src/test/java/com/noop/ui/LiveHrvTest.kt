package com.noop.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveHrvTest {
    /** Beats near 784 ms whose successive differences are all 40 ms. */
    private fun steady(n: Int) = List(n) { if (it % 2 == 0) 764 else 804 }

    @Test fun cleanBeatsReadTheirRealVariation() = assertEquals(40, liveHrv(steady(40)))

    @Test fun oneMissedBeatDoesNotInflateTheReading() {
        val beats = steady(40).toMutableList().also { it[34] = 1568 }
        assertEquals(40, liveHrv(beats))
    }

    @Test fun oneBeatSplitInTwoDoesNotInflateTheReading() {
        val beats = steady(40).toMutableList().also { it[34] = 390; it.add(35, 394) }
        assertEquals(40, liveHrv(beats))
    }

    @Test fun tooFewBeatsShowNothing() {
        assertNull(liveHrv(emptyList()))
        assertNull(liveHrv(steady(19)))
    }

    @Test fun aNoisyCaptureShowsNothing() {
        val beats = List(60) { if (it % 5 < 2) 1568 else 784 }
        assertNull(liveHrv(beats))
    }
}
