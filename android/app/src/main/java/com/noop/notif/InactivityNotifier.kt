package com.noop.notif

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.noop.R
import com.noop.ui.uiString
import com.noop.ui.appLaunchIntent

/**
 * #577 — posts the inactivity (sedentary) wrist nudge as a real system notification, mirroring the iOS
 * `AppModel.postInactivity`. A pocketed phone can't show the strap buzz on screen the way the Mac does,
 * so a wrist buzz the user might miss is ALSO surfaced as a local notification. Called from
 * `WhoopBleClient.maybeBuzzInactivity` right after the buzz fires.
 */
object InactivityNotifier {
    private const val CHANNEL_ID = "noop_inactivity"
    private const val NOTIF_ID = 4203   // 4201 = ongoing connection, 4202 = illness watch

    @SuppressLint("MissingPermission") // guarded by areNotificationsEnabled() + runCatching
    fun onNudged(context: Context, minutes: Int) {
        // Mirror the iOS master gate: the engine already honours it before buzzing, re-check anyway.
        val body = if (minutes > 0) uiString(R.string.tuup_aj_n_sit_min, minutes) else uiString(R.string.tuup_aj_n_sit)
        // Defensive: never let a notify() throw (revoked POST_NOTIFICATIONS, OEM quirk) crash the offload.
        runCatching {
            if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
            ensureChannel(context)
            val openApp = PendingIntent.getActivity(
                context, 5,
                appLaunchIntent(context),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val n = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_heart)
                .setContentTitle(uiString(R.string.tuup_aj_n_sit_title))
                .setContentText(body)
                .setContentIntent(openApp)
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            NotificationManagerCompat.from(context).notify(NOTIF_ID, n)
        }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching {
            val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (mgr.getNotificationChannel(CHANNEL_ID) != null) return
            mgr.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID, uiString(R.string.tuup_aj_a_sit),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    setShowBadge(false)
                },
            )
        }
    }
}
