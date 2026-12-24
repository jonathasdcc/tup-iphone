package com.noop.analytics

/**
 * The Charge baselines as they stood on the morning of ONE day.
 *
 * Folding a single baseline up to today and re-scoring every recent day against it meant a past Charge kept
 * moving as new nights arrived, and tonight's own values were part of the "normal" they were compared with.
 * Here a day reads only the [Baselines.steadyWindowDays] days BEFORE it, through [Baselines.steady], so its
 * score depends on nothing that happened later.
 *
 * The first nights have too little behind them to be scored that way. They use the shortest history that
 * makes the HRV baseline usable (the first [Baselines.minNightsSeed] valid nights), which is also fixed once
 * those nights exist. Recovery itself stays without a number until [learned] reaches
 * [Baselines.minNightsRecovery].
 *
 * Nights imported from another app never set the level a night is compared with once own nights exist: for a
 * while they did, and a normal night of the strap read as a terrible one beside another app's higher HRV.
 */
class DayBaselines(
    private val hrv: Nights,
    private val restingHR: Nights,
    private val resp: Nights,
    private val skinTemp: Nights,
    private val newestDay: String,
    /** The first day with the app: what the strap held from before it is used, but does not count as learned. */
    private val since: String = "",
) {
    /**
     * One metric's nights: [imported] and [own] as `(day, value)`, folded with [cfg]. [epoch] is the manual
     * recalibration (seconds, 0 = none). [sources] names the device behind each night when a change of
     * device must restart the baseline (#459); empty when it must not.
     */
    class Nights(
        imported: List<Pair<String, Double?>>,
        own: List<Pair<String, Double?>>,
        internal val cfg: MetricCfg,
        private val epoch: Double,
        sources: List<Pair<String, String>> = emptyList(),
    ) {
        private val imported = imported.sortedBy { it.first }
        private val own = own.sortedBy { it.first }
        private val sources = sources.sortedBy { it.first }

        /** The nights [day] is scored against, [anchor] being the newest one allowed. */
        internal fun historyFor(day: String, anchor: String): Pair<ChargeBaselines.History, Double> {
            val window = Baselines.steadyWindowDays
            val from = Baselines.cutoffKey(anchor, window - 1)
            val cut = maxOf(epochFor(day), Baselines.deviceEraEpoch(sources.between(from, anchor)))
            // The nights of another app are kept apart ([lent]).
            return ChargeBaselines.history(
                emptyList(), own.between(from, anchor), anchor, cfg, cut, windowDays = window,
            ) to cut
        }

        internal fun stateFor(day: String, anchor: String): BaselineState {
            val (history, cut) = historyFor(day, anchor)
            return Baselines.steady(history.values, cfg, history.dayKeys, cut, lent(anchor, history, cut))
        }

        /** Imported nights of the same window on days the strap did not measure itself. */
        private fun lent(anchor: String, history: ChargeBaselines.History, cut: Double): List<Double> {
            val own = history.dayKeys.indices.filter { history.values[it] != null }.mapTo(HashSet()) { history.dayKeys[it] }
            return imported.between(Baselines.cutoffKey(anchor, Baselines.steadyWindowDays - 1), anchor)
                .filter { it.first !in own && (Baselines.isoEpochDay(it.first) ?: 0) * 86_400.0 >= cut }
                .mapNotNull { it.second }
        }

        /** A recalibration starts a new baseline from the next night on; days up to it keep theirs. */
        private fun epochFor(day: String): Double {
            if (epoch <= 0.0) return 0.0
            val start = Baselines.isoEpochDay(day) ?: return epoch
            return if (start * 86_400.0 < epoch) 0.0 else epoch
        }

        private fun <T> List<Pair<String, T>>.between(from: String, to: String): List<Pair<String, T>> {
            val lo = binarySearchBy(from) { it.first }.let { if (it < 0) -it - 1 else it }
            var i = lo
            while (i > 0 && this[i - 1].first == from) i--
            var j = i
            while (j < size && this[j].first <= to) j++
            return subList(i, j)
        }
    }

    /** The newest night [day] may be compared with: the one before it, or later while too few exist. */
    private fun anchorFor(day: String): String {
        val previous = Baselines.cutoffKey(day, 1)
        var anchor = previous
        while (true) {
            if (hrv.stateFor(day, anchor).usable) return anchor
            if (anchor >= newestDay) return anchor
            val next = Baselines.cutoffKey(anchor, -1)
            if (next <= anchor) return anchor // unreadable key
            anchor = next
        }
    }

    /** Own nights with an HRV up to and including [day], from the first day with the app on. */
    fun learned(day: String): Int = hrvNights(day, day).count { it.first >= since }

    fun forDay(day: String): ProfileBaselines {
        val anchor = anchorFor(day)
        return ProfileBaselines(
            hrv = hrv.stateFor(day, anchor),
            restingHR = restingHR.stateFor(day, anchor),
            // Both optional terms wait for a usable baseline: one noisy night must not move the score.
            resp = resp.stateFor(day, anchor).takeIf { it.usable },
            skinTemp = skinTemp.stateFor(day, anchor).takeIf { it.usable },
            nights = learned(day),
        )
    }

    /** The HRV nights behind [forDay], oldest first, as `(day, ms)`. */
    fun hrvNightsFor(day: String): List<Pair<String, Double>> = hrvNights(day, anchorFor(day))

    private fun hrvNights(day: String, anchor: String): List<Pair<String, Double>> {
        val (history, cut) = hrv.historyFor(day, anchor)
        return history.dayKeys.zip(history.values).mapNotNull { (d, v) ->
            v?.takeIf { it in hrv.cfg.minVal..hrv.cfg.maxVal && (Baselines.isoEpochDay(d)?.toDouble() ?: 0.0) * 86_400.0 >= cut }?.let { d to it }
        }
    }
}
