package com.noop.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import com.noop.R
import com.noop.ui.appLaunchIntent
import com.noop.ui.uiString

/**
 * The phone alarm going off (scheduled by [SmartAlarmScheduler]), and its "Stop" button.
 *
 * A full-screen alarm notification with the phone's own alarm sound, which keeps ringing until it is stopped,
 * the app is touched or [RING_MS] pass. Registered in the manifest, so it works with the app closed.
 */
class SmartAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            SmartAlarmScheduler.ACTION_STOP -> stop(context)
            SmartAlarmScheduler.ACTION_FIRE -> ring(context)
        }
    }

    private fun ring(context: Context) {
        // Clear the schedule that just fired, then set tomorrow's when the alarm is still on.
        val store = SmartAlarmStore.from(context)
        store.scheduledDeadlineMs = 0L
        store.scheduledWindowStartMs = 0L
        runCatching { if (store.enabled) SmartAlarmScheduler.arm(context, store, afterFire = true) }

        // A notify() throw (a phone maker's quirk, notifications refused) must not crash the broadcast.
        runCatching {
            ensureChannel(context)
            manager(context).notify(NOTIF_ID, notification(context))
            ringingUntil = System.currentTimeMillis() + RING_MS
        }
    }

    private fun notification(context: Context): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(context, 0, appLaunchIntent(context), flags)
        val stop = PendingIntent.getBroadcast(
            context, STOP_REQUEST, Intent(context, SmartAlarmReceiver::class.java).setAction(SmartAlarmScheduler.ACTION_STOP), flags,
        )
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_heart)
            .setContentTitle(uiString(R.string.tuup_aj_n_good_morning))
            .setContentText(uiString(R.string.tuup_aj_n_wake))
            .setContentIntent(open)
            .setFullScreenIntent(open, true)   // promote to a full-screen alarm on a locked phone
            .setDeleteIntent(stop)
            .addAction(0, uiString(R.string.tuup_aj_n_stop), stop)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setOngoing(true)
            .setTimeoutAfter(RING_MS)
            .build()
            // Without this the sound plays once and stops, which is a chime, not an alarm.
            .apply { this.flags = this.flags or Notification.FLAG_INSISTENT }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = manager(context)
        // The old channel was shared with the strap's silent notice: whichever came first decided whether the
        // alarm had a sound, and Android never lets an app change that afterwards.
        mgr.deleteNotificationChannel("noop_smart_alarm")
        if (mgr.getNotificationChannel(CHANNEL_ID) != null) return
        val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        mgr.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, uiString(R.string.tuup_aj_n_alarm), NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 600, 400, 600, 400, 600)
                setBypassDnd(true)   // a wake alarm should sound through Do Not Disturb
                if (sound != null) setSound(
                    sound,
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
                )
            },
        )
    }

    companion object {
        const val CHANNEL_ID = "tup_phone_alarm"
        private const val NOTIF_ID = 4307
        private const val STOP_REQUEST = 7308
        private const val RING_MS = 10 * 60_000L

        @Volatile private var ringingUntil = 0L

        private fun manager(context: Context) = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        fun stop(context: Context) {
            ringingUntil = 0L
            runCatching { manager(context).cancel(NOTIF_ID) }
        }

        /** A touch on the app while it rings: whoever touches it is awake. */
        fun onTouched(context: Context) {
            if (ringingUntil > System.currentTimeMillis()) stop(context)
        }
    }
}
