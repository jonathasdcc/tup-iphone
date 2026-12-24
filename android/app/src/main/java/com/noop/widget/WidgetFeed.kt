package com.noop.widget

import android.util.Log
import com.noop.NoopApplication
import com.noop.analytics.AnalyticsEngine
import com.noop.analytics.Baselines
import com.noop.analytics.BatteryEstimator
import com.noop.analytics.ChargeBaselines
import com.noop.analytics.DayCycleMode
import com.noop.analytics.DayMetrics
import com.noop.analytics.RestScorer
import com.noop.data.DailyMetric
import com.noop.data.SleepSession
import com.noop.ui.CHARGE_HISTORY_DAYS
import com.noop.ui.LiveEffort
import com.noop.ui.NoopPrefs
import com.noop.ui.PtLiterals
import com.noop.ui.StressModel
import com.noop.ui.UnitFormatter
import com.noop.ui.UnitPrefs
import com.noop.ui.WorkoutEditing
import com.noop.ui.EffortScale
import com.noop.ui.energyWeek
import com.noop.ui.freshRestScore
import com.noop.ui.isCarryStale
import com.noop.ui.loadDayHeart
import com.noop.ui.logicalDayNow
import com.noop.ui.optimalStrainRange
import com.noop.ui.recoveryCalibrationNights
import com.noop.ui.resolveTodayRow
import com.noop.ui.stressCurveMean
import com.noop.ui.weekEnding
import com.noop.ui.widgetAnchorRow
import org.json.JSONArray
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Reads the store the way the screens do, with the same rules, so a widget and its screen agree. */
internal object WidgetFeed {

    suspend fun read(app: NoopApplication): WidgetDay = withContext(Dispatchers.Default) {
        val repo = app.repository
        val id = app.activeDeviceId
        val zone = ZoneId.systemDefault()
        val today = logicalDayNow()
        val key = today.toString()
        val local = LocalDate.now().toString()
        val now = System.currentTimeMillis() / 1000
        fun startOf(d: LocalDate) = d.atStartOfDay(zone).toEpochSecond()

        val days = com.noop.ui.untilToday(repo.daysMerged(id).filter { it.day <= maxOf(key, local) }, key, local)
        val row = resolveTodayRow(days, key, local)
        val scale = UnitPrefs.effortScale(app)
        fun shown(strain: Double?) = strain?.let { UnitFormatter.effortValue(it, scale) }

        // One part failing leaves that part blank; the others still arrive.
        suspend fun <T> part(name: String, or: T, read: suspend () -> T): T = try {
            read()
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            Log.w("WidgetFeed", "$name: $e")
            or
        }
        suspend fun series(k: String): Map<String, Double> = part(k, emptyMap()) {
            repo.resolvedSeries(k, "my-whoop", "0000-00-00", "9999-99-99", strapDeviceId = id).values.associate { it.first to it.second }
        }

        // Recovery, or how many nights it still needs.
        val nights = part("nights", null) {
            val prefs = NoopPrefs.of(app)
            val anchor = AnalyticsEngine.dayString(now, java.util.TimeZone.getDefault().getOffset(now * 1000L) / 1000L)
            val from = Baselines.cutoffKey(anchor, CHARGE_HISTORY_DAYS)
            val hrvEpoch = prefs.getLong(Baselines.hrvBaselineEpochKey, 0L).toDouble()
            val baselines = ChargeBaselines.resolve(
                imported = repo.importedDailyUnion(id, from, "9999-12-31"), own = repo.computedDailyUnion(id, from, "9999-12-31"), anchorDay = anchor,
                hrvEpoch = hrvEpoch, recoveryEpoch = prefs.getLong(Baselines.recoveryBaselineEpochKey, 0L).toDouble(),
            )
            recoveryCalibrationNights(baselines, row?.recovery != null)
        }
        val scored = widgetAnchorRow(days, key, local)?.takeIf { nights == null && (it.day == row?.day || !isCarryStale(it.day, key)) }

        val rest = series("sleep_performance")
        val lastRest = rest.entries.filter { it.key <= maxOf(key, local) }.maxByOrNull { it.key }
        val restNow = freshRestScore(rest[row?.day ?: key], lastRest?.key, lastRest?.value, isTodaySelected = true, today = key)

        val heart = part("heart", null) { loadDayHeart(repo, id, today, today, NoopPrefs.dayCycleMode(app)) }
        val buckets = heart?.buckets.orEmpty()
        val sessions = part("sleep", emptyList()) { repo.allSleepSessionsUnion(id, 14) }
        val dayStart = startOf(today)
        val night: SleepSession? = DayMetrics.mainAndNaps(sessions, dayStart, dayStart + 86_400).first
        val stages = night?.let { stagesOf(it) }.orEmpty()

        val effort = part("effort", null) {
            val start = if (NoopPrefs.dayCycleMode(app) == DayCycleMode.SLEEP_ONSET) heart?.start ?: dayStart else dayStart
            val strain = LiveEffort.compute(app, repo, id, start, now, row?.restingHr?.toDouble())
            com.noop.analytics.StrainScorer.effectiveEffort(live = strain, stored = row?.strain)
        }

        val curve = part("stress", null) {
            StressWidgetProducer.todayCurve(repo, id, personalBaseline = NoopPrefs.stressPersonalBaseline(app))
        }?.points.orEmpty()
        val stress = stressCurveMean(curve.map { it.level }) ?: part("stress score", null) {
            StressModel.build(days, StressDaily.read(repo, id))?.score
        }

        val energy = part("energy", null) { energyWeek(app, repo, id, today, days, rest, sessions).lastOrNull()?.second }

        val counted = series("steps_est") + days.mapNotNull { d -> d.steps?.takeIf { it > 0 }?.let { d.day to it.toDouble() } }
        val soc = part("battery", emptyList()) {
            repo.batterySamples(id, now - 14L * 86_400, now, limit = 2_000).mapNotNull { s -> s.soc?.let { s.ts to it } }
        }.sortedBy { it.first }

        val need = part("need", null) {
            series("sleep_need_min")[row?.day ?: key]?.takeIf { it > 0 }
                ?: (RestScorer.personalizedNeedHours(days.mapNotNull { it.totalSleepMin?.let { m -> m / 60.0 } }, null) * 60.0)
        }
        val byDay = days.associateBy { it.day }
        fun letter(d: DailyMetric?, day: LocalDate) = WidgetDay.Bar(
            day, d?.recovery?.roundToInt(), if (day == today) shown(effort) else shown(d?.strain),
            d?.totalSleepMin?.takeIf { it > 0 }?.roundToInt(), counted[day.toString()]?.roundToInt(),
        )
        val latest = buckets.lastOrNull()
        WidgetDay(
            day = today,
            recovery = scored?.recovery?.roundToInt(),
            carried = scored != null && scored.day != row?.day,
            sleep = restNow?.roundToInt(),
            nights = nights,
            effort = shown(effort),
            effortMax = if (scale == EffortScale.WHOOP) 21.0 else 100.0,
            effortGoal = optimalStrainRange(row?.recovery)?.low?.let { if (scale == EffortScale.WHOOP) it.toDouble() else it / 21.0 * 100 },
            asleepMin = row?.totalSleepMin?.takeIf { it > 0 }?.roundToInt(),
            needMin = need?.roundToInt(),
            bed = night?.effectiveStartTs, wake = night?.endTs, stages = stages,
            heart = buckets.map { WidgetDay.Point(it.bucket, it.avgBpm) },
            heartNow = latest?.avgBpm?.roundToInt(), heartAt = latest?.bucket ?: 0,
            heartMin = buckets.minOfOrNull { it.minBpm }?.roundToInt(), heartMax = buckets.maxOfOrNull { it.maxBpm }?.roundToInt(),
            stress = stress,
            stressCurve = curve.mapNotNull { p -> p.level?.let { WidgetDay.Point(p.ts, it) } },
            stressEstimate = StressTrace.bridged(curve).filter { it.estimated }.map { WidgetDay.Point(it.ts, it.level) },
            energy = energy?.now?.roundToInt(), energyWake = energy?.wake?.roundToInt(),
            energyCurve = energy?.curve.orEmpty().map { WidgetDay.Point(it.first, it.second) },
            steps = counted[key]?.roundToInt(),
            battery = soc.lastOrNull()?.second?.roundToInt()?.coerceIn(0, 100),
            batteryDays = BatteryEstimator.estimate(soc, BatteryEstimator.ratedLifeHoursWhoop4)?.daysRemaining?.roundToInt(),
            lastSeen = maxOf(soc.lastOrNull()?.first ?: 0, latest?.bucket ?: 0),
            workout = heart?.workouts?.filter { it.startTs >= dayStart }?.maxByOrNull { it.endTs }?.let {
                val name = WorkoutEditing.displaySport(it.sport)
                WidgetDay.Workout(it.startTs, it.endTs, if (Locale.getDefault().language == "pt") PtLiterals.translate(name) else name, shown(it.strain))
            },
            week = weekEnding(today).map { d -> letter(if (d == today) row else byDay[d.toString()], d) },
        )
    }

    /** The stages the strap's night was split into. An imported night only knows its totals, so it has none. */
    private fun stagesOf(s: SleepSession): List<WidgetDay.Stage> = runCatching {
        val a = JSONArray(s.stagesJSON?.trim()?.takeIf { it.startsWith("[") } ?: return emptyList())
        (0 until a.length()).mapNotNull { i ->
            val o = a.getJSONObject(i)
            val kind = when (o.optString("stage")) { "wake" -> 0; "rem" -> 1; "light" -> 2; "deep" -> 3; else -> return@mapNotNull null }
            val from = maxOf(o.getLong("start"), s.effectiveStartTs)
            val to = minOf(o.getLong("end"), s.endTs)
            if (to > from) WidgetDay.Stage(from, to, kind) else null
        }
    }.getOrDefault(emptyList())
}
