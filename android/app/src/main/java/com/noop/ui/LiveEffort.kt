package com.noop.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.noop.analytics.StrainScorer
import com.noop.data.DailyMetric
import com.noop.data.WhoopRepository

/**
 * Today's Effort as the Today screen last worked it out, so every other screen shows the same number.
 * The stored row only moves when the daily pass runs; Today recomputes it from the heart rate each minute.
 */
internal object LiveEffort {
    private var latest by mutableStateOf<Pair<String, Double?>?>(null)

    fun publish(day: String, strain: Double?) {
        latest = day to strain
    }

    /** Effort from [start] to [now] out of the raw heart rate, with the profile the daily pass uses. */
    suspend fun compute(context: Context, repo: WhoopRepository, strapId: String, start: Long, now: Long, restingHr: Double?): Double? {
        val hr = runCatching { repo.hrSamplesUnion(strapId, start, now) }.getOrDefault(emptyList())
        val profile = ProfileStore.from(context)
        val maxHr = profile.hrMaxOverride.takeIf { it > 0 }?.toDouble()
            ?: if (profile.age > 0) StrainScorer.tanakaHRmax(profile.age.toDouble()) else null
        return StrainScorer.strain(
            hr = hr, maxHR = maxHr, restingHR = restingHr ?: StrainScorer.defaultRestingHR,
            method = NoopPrefs.effortMethod(context), sex = profile.sex, bridgeGaps = true,
        )
    }

    fun of(row: DailyMetric): Double? =
        StrainScorer.effectiveEffort(live = latest?.takeIf { it.first == row.day }?.second, stored = row.strain)
}
