package com.noop.ble

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.noop.NoopApplication
import com.noop.alarm.SmartAlarmScheduler
import com.noop.alarm.WakePlan
import com.noop.ui.NoopPrefs
import com.noop.widget.TupWidgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The clock behind the background visits. A WorkManager job is not enough on its own: battery saver holds
 * jobs back until the phone charges, while an allow-while-idle alarm still fires. The job stays scheduled as
 * a second chance ([StrapSyncWorker]).
 */
object SyncAlarm {
    /** History carries the heart rate: only freshness is at stake. */
    internal const val PERIOD_MS = 15 * 60_000L

    /** It does not: every visit is a reading that exists nowhere else. */
    internal const val PERIOD_LIVE_ONLY_MS = 10 * 60_000L

    /** After the app leaves the screen: make sure the link was let go. */
    internal const val AFTER_CLOSE_MS = 60_000L

    internal fun periodMs(historyHasHeartRate: Boolean): Long =
        if (historyHasHeartRate) PERIOD_MS else PERIOD_LIVE_ONLY_MS

    /** The usual period, or less in the minutes before the alarm, when the visits look for lighter sleep. */
    private fun nextDelay(context: Context): Long =
        WakePlan.visitDelay(context, periodMs(NoopPrefs.historyHasHeartRate(context)))

    /** Keep the next visit if one is already due within a period; otherwise set it. */
    fun ensure(context: Context) {
        if (NoopPrefs.syncMode(context) == SyncMode.ON_OPEN) return cancel(context)
        val wait = NoopPrefs.nextSyncAt(context) - System.currentTimeMillis()
        val period = nextDelay(context)
        if (wait !in 0..period) schedule(context, period)
    }

    fun scheduleNext(context: Context) {
        if (NoopPrefs.syncMode(context) == SyncMode.ON_OPEN) return cancel(context)
        schedule(context, nextDelay(context))
    }

    fun schedule(context: Context, delayMs: Long) {
        val at = System.currentTimeMillis() + delayMs
        runCatching {
            val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            if (SmartAlarmScheduler.canScheduleExact(context)) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent(context))
            } else {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent(context))
            }
            NoopPrefs.setNextSyncAt(context, at)
        }
    }

    private fun cancel(context: Context) {
        runCatching { (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(intent(context)) }
        NoopPrefs.setNextSyncAt(context, 0L)
    }

    private fun intent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, SyncAlarmReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

/** Runs one visit per alarm. Also after a reboot and after an app update, which both clear the alarms. */
class SyncAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as NoopApplication
        // Set the next one first: this run may be cut short.
        SyncAlarm.scheduleNext(app)
        val pending = goAsync()
        scope.launch {
            val began = SystemClock.elapsedRealtime()
            try {
                withTimeoutOrNull(RUN_MS) {
                    StrapSync.visit(app, VISIT_MS, finishing = NoopPrefs.syncMode(app) == SyncMode.ON_OPEN)
                }
                // Whatever is left of the minute goes to the widgets; cut short, they keep the last drawing.
                withTimeoutOrNull(LIMIT_MS - (SystemClock.elapsedRealtime() - began)) { TupWidgets.refresh(app) }
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /** Android allows a background broadcast about a minute, disconnecting included. */
        const val RUN_MS = 52_000L
        const val VISIT_MS = 48_000L
        const val LIMIT_MS = 57_000L
    }
}
