package com.noop.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.noop.data.HrBucket
import kotlinx.coroutines.delay

// Moving a finger along a drawing of the day reads that moment. It never changes the day: the drag is
// consumed here, so the screen's own day swipe does not see it.

/** The moment being read on one drawing of the day; null while nobody is touching it. */
@Stable
internal class DayScrub {
    var at by mutableStateOf<Long?>(null)
    var held by mutableStateOf(false)

    /** The last moment that exists to be read: now, on today. Set on each drawing, read by the gesture. */
    var until = Long.MAX_VALUE
}

/** How long the reading stays after the finger leaves, so it is not hidden the moment it can be seen. */
private const val LINGER_MS = 2_500L

@Composable
internal fun rememberDayScrub(dayStart: Long, until: Long): DayScrub {
    val scrub = remember(dayStart) { DayScrub() }
    scrub.until = until
    LaunchedEffect(scrub, scrub.held, scrub.at) {
        if (!scrub.held && scrub.at != null) {
            delay(LINGER_MS)
            scrub.at = null
        }
    }
    return scrub
}

/** The moment under [x] on a day [width] wide, not later than [until]. */
internal fun dayMoment(x: Float, width: Float, dayStart: Long, until: Long): Long {
    val f = if (width <= 0f) 0f else (x / width).coerceIn(0f, 1f)
    return (dayStart + (86_400 * f).toLong()).coerceAtMost(until.coerceAtLeast(dayStart))
}

/**
 * Lets the finger move [scrub] sideways; vertical drags still scroll. [inset] is the padding between this
 * element and the drawing. With [taps], a tap reads its moment too.
 */
internal fun Modifier.dayScrub(scrub: DayScrub, dayStart: Long, inset: Dp = 0.dp, taps: Boolean = true): Modifier =
    pointerInput(scrub, dayStart, inset, taps) {
        fun read(x: Float) { scrub.at = dayMoment(x - inset.toPx(), size.width - 2 * inset.toPx(), dayStart, scrub.until) }
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val ownsTap = taps && !down.isConsumed
            val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
            if (start != null) {
                scrub.held = true
                try {
                    read(start.position.x)
                    horizontalDrag(start.id) { read(it.position.x); it.consume() }
                } finally {
                    scrub.held = false
                }
            } else if (ownsTap && currentEvent.changes.none { it.pressed || it.isConsumed }) {
                read(down.position.x)
            }
        }
    }

/** Heart rate at a moment: measured in its five minutes, or read off the line that joins its neighbours. */
internal data class HeartAt(val bpm: Double, val estimated: Boolean)

internal fun heartAt(buckets: List<HrBucket>, at: Long, bucketSeconds: Long = HR_CARD_BUCKET_SECONDS): HeartAt? {
    val before = buckets.lastOrNull { it.bucket <= at }
    val after = buckets.firstOrNull { it.bucket > at }
    if (before != null && at - before.bucket < bucketSeconds) return HeartAt(before.avgBpm, false)
    if (before == null || after == null) return null
    val f = (at - before.bucket).toDouble() / (after.bucket - before.bucket)
    return HeartAt(before.avgBpm + (after.avgBpm - before.avgBpm) * f, true)
}
