package com.noop.train

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.noop.NoopApplication
import com.noop.R
import com.noop.ui.appLaunchIntent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * The notification of a running strength workout: which set, and a clock that counts the set up or the rest down.
 * It exists only between "start" and "finish", and it is what lets the strap stay connected with the phone locked.
 * It speaks of the workout and never of the connection.
 */
class TrainService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watch: Job? = null
    private var awake: PowerManager.WakeLock? = null
    private val hub get() = (application as NoopApplication).training

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android may have ended the process in the middle of a workout and is bringing it back now.
        hub.restore()
        val session = hub.session.value
        // First, whatever comes next: Android crashes an app that was started this way and does not.
        val shown = runCatching {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
            ServiceCompat.startForeground(this, NOTIF_ID, notification(session), type)
        }.isSuccess
        if (!shown || session == null) {
            leave()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_DONE -> hub.setDone()
            ACTION_SKIP -> hub.change { s, now -> s.startSet(now) }
            ACTION_MORE -> hub.change { s, now -> s.addRest(15, now) }
            ACTION_UNDO -> hub.change { s, now -> s.undo(now) }
        }
        stayAwake()
        if (watch == null) {
            watch = scope.launch { hub.session.collect { s -> if (s == null) leave() else manager().notify(NOTIF_ID, notification(s)) } }
        }
        return START_STICKY
    }

    /** The rest has to end on time, which a sleeping processor does not do. */
    private fun stayAwake() {
        if (awake?.isHeld == true) return
        awake = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tup:workout")
            .apply { setReferenceCounted(false); runCatching { acquire(LONGEST_MS) } }
    }

    private fun leave() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        runCatching { awake?.takeIf { it.isHeld }?.release() }
        scope.cancel()
        super.onDestroy()
    }

    private fun manager() = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun notification(s: Session?): Notification {
        manager().createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.tuup_gym_channel), NotificationManager.IMPORTANCE_LOW)
                .apply { setShowBadge(false); lockscreenVisibility = Notification.VISIBILITY_PUBLIC },
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_heart)
            .setContentIntent(PendingIntent.getActivity(this, 7, appLaunchIntent(this).putExtra(EXTRA_OPEN, true), FLAGS))
            .setShowWhen(false)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (s == null) return builder.setContentTitle(getString(R.string.tuup_gym_running)).build()
        val lines = TrainText.notification(this, s)
        val view = RemoteViews(packageName, R.layout.train_notification).apply {
            setTextViewText(R.id.train_title, lines.first)
            setTextViewText(R.id.train_text, lines.second)
            val now = System.currentTimeMillis()
            val resting = s.phase == Phase.REST
            // The chronometer runs by itself on the phone's own clock, so nothing is redrawn each second.
            val base = SystemClock.elapsedRealtime() + (if (resting) s.restEnd - now else s.phaseStart - now)
            setChronometerCountDown(R.id.train_clock, resting)
            setChronometer(R.id.train_clock, base, null, true)
            setViewVisibility(R.id.train_clock, if (s.phase == Phase.COMPLETE) View.GONE else View.VISIBLE)
        }
        builder.setContentTitle(lines.first).setContentText(lines.second)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(view).setCustomBigContentView(view)
        when (s.phase) {
            Phase.SET -> builder.addAction(0, getString(R.string.tuup_gym_set_done), action(ACTION_DONE))
            Phase.REST -> builder.addAction(0, getString(R.string.tuup_gym_skip_rest), action(ACTION_SKIP))
                .addAction(0, getString(R.string.tuup_gym_plus15), action(ACTION_MORE))
            Phase.COMPLETE -> Unit
        }
        if (s.done.isNotEmpty()) builder.addAction(0, getString(R.string.tuup_gym_undo), action(ACTION_UNDO))
        return builder.build()
    }

    private fun action(name: String): PendingIntent =
        PendingIntent.getService(this, name.hashCode(), Intent(this, TrainService::class.java).setAction(name), FLAGS)

    companion object {
        const val EXTRA_OPEN = "tup.open.workout"
        private const val CHANNEL_ID = "tup_strength_workout"
        private const val NOTIF_ID = 4203
        private const val LONGEST_MS = 4 * 60 * 60_000L
        private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        private const val ACTION_DONE = "tup.train.DONE"
        private const val ACTION_SKIP = "tup.train.SKIP"
        private const val ACTION_MORE = "tup.train.MORE"
        private const val ACTION_UNDO = "tup.train.UNDO"

        /** Needs the app on screen. When Android refuses, the workout still runs while the app stays open. */
        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, TrainService::class.java)) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, TrainService::class.java)) }
        }
    }
}
