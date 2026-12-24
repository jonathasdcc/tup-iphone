package com.noop.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bottom bar's tab set. Plain data, so it runs without a device. */
class BottomBarTabsTest {

    private val barTabs = barLeadingTabs + barTrailingTabs

    /** Today, Sleep, Trends, Live, then More, which the bar appends itself. */
    @Test
    fun theBarCarriesItsFourNamedTabs() {
        assertEquals(
            listOf(Destination.Today, Destination.Sleep, Destination.Trends, Destination.Live),
            barTabs.map { it.dest },
        )
    }

    /** A destination cannot occupy two slots; the More slot's selected state derives from this list. */
    @Test
    fun theBarHasNoDuplicateDestinations() {
        assertEquals(barTabs.map { it.dest }.distinct().size, barTabs.size)
    }

    /** Every tab carries a label, so no slot can render an empty word or an empty a11y description. */
    @Test
    fun everyTabHasALabelResource() {
        assertTrue(barTabs.all { it.labelRes != 0 })
    }
}
