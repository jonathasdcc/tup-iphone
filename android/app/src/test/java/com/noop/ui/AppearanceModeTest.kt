package com.noop.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AppearanceModeTest {
    @Test fun blackIsTheDefaultAndNightIsItsOwnChoice() {
        for (phoneIsDark in listOf(true, false)) {
            assertSame(BlackTokens, AppearanceMode.DARK.tokens(phoneIsDark))
            assertSame(DarkTokens, AppearanceMode.NIGHT.tokens(phoneIsDark))
            assertSame(LightTokens, AppearanceMode.LIGHT.tokens(phoneIsDark))
        }
        assertSame(BlackTokens, AppearanceMode.SYSTEM.tokens(phoneIsDark = true))
        assertSame(LightTokens, AppearanceMode.SYSTEM.tokens(phoneIsDark = false))
    }

    /** Whoever had the old dark look saved gets the black one; the word on disk must not change. */
    @Test fun theOldDarkChoiceBecomesBlack() {
        assertEquals(AppearanceMode.DARK, AppearanceMode.fromStorage("dark"))
        AppearanceMode.entries.forEach { assertEquals(it, AppearanceMode.fromStorage(it.storageValue)) }
    }

    /** Text on a white button and the greys on black stay readable (4.5 to 1). */
    @Test fun textIsReadableOnBlack() {
        fun ratio(a: Color, b: Color) = listOf(a.luminance(), b.luminance()).sortedDescending().let { (hi, lo) -> (hi + 0.05f) / (lo + 0.05f) }
        with(BlackTokens) {
            for (surface in listOf(surfaceBase, surfaceRaised, surfaceOverlay, surfaceInset)) for (ink in listOf(textPrimary, textSecondary, textTertiary)) {
                assertTrue("$ink on $surface", ratio(ink, surface) >= 4.5f)
            }
            assertTrue(ratio(surfaceBase, accent) >= 4.5f && ratio(goldDeepText, gold) >= 4.5f)
        }
    }
}
