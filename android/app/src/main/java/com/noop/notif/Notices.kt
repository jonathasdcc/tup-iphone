package com.noop.notif

import com.noop.R

import android.content.Context
import com.noop.NoopApplication
import com.noop.analytics.IllnessWatch
import com.noop.analytics.RestScorer
import com.noop.ble.WhoopBleClient
import com.noop.data.DailyMetric
import com.noop.data.WorkoutRow
import com.noop.ui.BiofeedbackPrefs
import com.noop.ui.EffortScale
import com.noop.ui.NoopPrefs
import com.noop.ui.StressNudgeCenter
import com.noop.ui.UnitFormatter
import com.noop.ui.UnitPrefs
import com.noop.ui.WorkoutEditing
import com.noop.ui.logicalDayKeyNow
import com.noop.ui.optimalStrainRange
import com.noop.ui.resolveTodayRow
import com.noop.ui.uiString
import com.noop.widget.StressPoint
import com.noop.widget.StressWidgetProducer
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.roundToInt

/**
 * The notices the phone gives about the body and the day.
 *
 * They are worked out in two places: while the app is open, each time a day changes, and at the end of every
 * background visit to the strap, so they also arrive with the app closed. Each one remembers by itself what it
 * already said, so being asked twice never repeats a notice.
 */
internal object Notices {

    /** After a visit: everything that may have changed with the data it brought. */
    suspend fun afterVisit(app: NoopApplication, ble: WhoopBleClient) {
        val id = app.activeDeviceId
        runCatching {
            val days = app.repository.recentDaysMergedFlow(id).first()
            illness(app, days)
            rowOfToday(days)?.let { today(app, it) }
        }
        runCatching {
            if (NoopPrefs.postWorkoutReportEnabled(app)) {
                val now = System.currentTimeMillis() / 1000L
                app.repository.workoutsUnion(id, now - 2 * 86_400L, now).maxByOrNull { it.startTs }?.let { workout(app, it) }
            }
        }
        runCatching { stress(app, ble) }
    }

    private fun rowOfToday(days: List<DailyMetric>) = resolveTodayRow(days, logicalDayKeyNow(), LocalDate.now().toString())

    /** The body away from its normal. Returns what was found, for the screen. Old imported days are not today. */
    fun illness(context: Context, days: List<DailyMetric>): String? {
        val fresh = days.isNotEmpty() && days.last().day == rowOfToday(days)?.day
        val alert = if (fresh && NoopPrefs.illnessWatch(context)) IllnessWatch.evaluate(days) else null
        // Every evaluation is reported, raised or clear; fewer days than this cannot tell a real clear.
        if (days.size >= 14) IllnessAlertNotifier.onEvaluated(context, alert)
        return alert
    }

    /** What was found, in the person's language: the watch itself writes plain English for its log and tests. */
    fun illnessWords(alert: String): String {
        val found = alert.substringAfter(" - ").substringBefore(". Consider").split(", ").map { flag ->
            val figure = flag.substringAfterLast(" +", "")
            when {
                flag.startsWith("resting HR") -> uiString(R.string.tuup_aj_n_ill_rhr, figure)
                flag.startsWith("HRV") -> uiString(R.string.tuup_aj_n_ill_hrv, flag.substringAfter("\u2212"))
                flag.startsWith("skin temp") -> uiString(R.string.tuup_aj_n_ill_skin, figure)
                else -> uiString(R.string.tuup_aj_n_ill_resp)
            }
        }
        return uiString(R.string.tuup_aj_n_ill_line, found.joinToString(", "))
    }

    /** The morning summary and the effort goal, both from the day's own row. */
    fun today(context: Context, row: DailyMetric) {
        // Keyed on the night, not on the calendar: midnight must not repeat last night's summary (#567).
        if (row.totalSleepMin != null) ScheduledReportNotifier.onMorning(
            context, row.day, row.recovery.scorePctOrNull(), RestScorer.restFromDaily(row).scorePctOrNull(),
        )
        StrainTargetNotifier.onStrainTarget(
            context, row.day,
            dayStrain21 = row.strain?.let { UnitFormatter.effortValue(it, EffortScale.WHOOP) },
            target21 = optimalStrainRange(row.recovery)?.low,
        )
    }

    fun workout(context: Context, row: WorkoutRow) {
        val scale = UnitPrefs.effortScale(context)
        val minutes = ((row.durationS ?: (row.endTs - row.startTs).toDouble()) / 60.0).roundToInt()
        val (title, body) = ScheduledReportPolicy.workoutCopy(
            sport = WorkoutEditing.displaySport(row.sport),
            effort = row.strain?.let { UnitFormatter.effortDisplay(it, scale) },
            duration = ScheduledReportPolicy.durationLabel(minutes),
            avgHr = row.avgHr,
            words = reportWords(),
        )
        ScheduledReportNotifier.onWorkout(context, row.startTs, title, body)
    }

    fun reportWords() = ScheduledReportPolicy.Words(
        morning = uiString(R.string.tuup_aj_n_morning),
        recovery = uiString(R.string.tuup_aj_n_recovery), sleep = uiString(R.string.tuup_aj_n_sleep), effort = uiString(R.string.tuup_aj_n_effort),
        workout = uiString(R.string.tuup_aj_n_workout),
    )

    /**
     * Stress going up, with the app closed: the last half hours of the day's own curve, the one the Stress page
     * draws, turned high after not being high. One buzz and one notice, at most every three hours, never at night.
     */
    private suspend fun stress(app: NoopApplication, ble: WhoopBleClient) {
        if (!BiofeedbackPrefs.autoNudge(app) || app.linkKeeper.visible) return
        val now = System.currentTimeMillis() / 1000L
        val last = NoopPrefs.of(app).getLong(KEY_STRESS_AT, 0L)
        if (now - last < STRESS_EVERY_SEC || LocalTime.now().hour !in 7..21) return
        val points = StressWidgetProducer.todayCurve(app.repository, app.activeDeviceId, NoopPrefs.stressPersonalBaseline(app))?.points
        if (!rising(points.orEmpty(), now)) return
        NoopPrefs.of(app).edit().putLong(KEY_STRESS_AT, now).apply()
        if (ble.state.value.connected) ble.buzzStrapOnce()
        StressNudgeCenter.present(fastRMSSD = null, baselineRMSSD = null)
        ScheduledReportNotifier.onStress(app)
    }

    /** Fresh, high now, and lower just before: a high that has been there for hours is not news. */
    fun rising(points: List<StressPoint>, now: Long): Boolean {
        val known = points.filter { it.ts <= now }.sortedBy { it.ts }
        val latest = known.lastOrNull() ?: return false
        val level = latest.level ?: return false
        if (now - latest.ts > FRESH_SEC || latest.moving || level < HIGH) return false
        val before = known.dropLast(1).lastOrNull { it.level != null } ?: return false
        return before.level!! < HIGH
    }

    private const val KEY_STRESS_AT = "tup.stressNoticeAt"
    private const val STRESS_EVERY_SEC = 3 * 3_600L
    /** A point covers the hour that starts at its time. */
    private const val FRESH_SEC = 100 * 60L
    private const val HIGH = 2.0
}
