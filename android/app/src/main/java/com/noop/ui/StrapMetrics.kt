package com.noop.ui

import android.content.Context
import com.noop.ble.WhoopModel
import com.noop.data.DailyMetric

/**
 * Whether blood oxygen can be shown. The WHOOP 4.0 hands over only the raw light of its sensor, never a
 * percentage, so with that strap the metric is left out everywhere. It comes back by itself if a day with a
 * real percentage arrives from another source.
 */
internal fun showsOxygen(context: Context, days: List<DailyMetric>, estimates: Map<String, Double> = emptyMap()): Boolean =
    NoopPrefs.lastDevice(context)?.second.let { it != null && it != WhoopModel.WHOOP4 } ||
        estimates.isNotEmpty() || days.any { it.spo2Pct != null }

private const val NIGHTS_BEFORE_HIDING = 6

/**
 * Night signals this strap does not give, by vital key. Some straps keep a history with movement only: after six
 * nights without a single breathing or skin reading, "After sleep" would be a promise that is never kept, so the
 * metric leaves the screens. The first night that brings it puts it back.
 */
internal fun neverMeasured(days: List<DailyMetric>): Set<String> {
    val nights = days.filter { (it.totalSleepMin ?: 0.0) >= 180.0 }.sortedBy { it.day }.takeLast(14)
    if (nights.size < NIGHTS_BEFORE_HIDING) return emptySet()
    return buildSet {
        if (nights.all { it.respRateBpm == null }) add("resp")
        if (nights.all { it.skinTempDevC == null }) add("skin")
    }
}
