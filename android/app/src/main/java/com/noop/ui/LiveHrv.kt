package com.noop.ui

import com.noop.analytics.HrvAnalyzer
import kotlin.math.roundToInt

/**
 * The HRV the Live screen may show, in ms, or null while there is no trustworthy reading yet.
 *
 * Runs the recent beats through the same cleaning as a spot reading: impossible and out-of-step gaps are
 * dropped, no difference is taken across a dropped beat, at least [HrvAnalyzer.MIN_BEATS] clean gaps must
 * remain, and a capture that lost too many beats is refused. Without it, one missed beat among twelve at
 * 77 bpm read as roughly 330 ms.
 */
internal fun liveHrv(rrRecent: List<Int>): Int? =
    HrvAnalyzer.analyzeRaw(rrRecent.map { it.toDouble() }, HrvAnalyzer.DEFAULT_SPOT_MAX_REJECTED_FRACTION)
        .rmssd?.roundToInt()
