package com.noop.ui

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A new version may count differently, so the days scored by the old one are scored again on the first open. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class RescoreAfterUpdateTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun keepsItsOwnMark() {
        NoopPrefs.setAnalyzeWatermark(context, "abc")
        assertEquals("abc", NoopPrefs.analyzeWatermark(context))
    }

    @Test fun ignoresTheMarkOfAnOlderVersion() {
        NoopPrefs.of(context).edit().putString(NoopPrefs.KEY_ANALYZE_WATERMARK, "abc").commit()
        assertNull(NoopPrefs.analyzeWatermark(context))
        NoopPrefs.of(context).edit().putString(NoopPrefs.KEY_ANALYZE_WATERMARK, "v1|abc").commit()
        assertNull(NoopPrefs.analyzeWatermark(context))
    }
}
