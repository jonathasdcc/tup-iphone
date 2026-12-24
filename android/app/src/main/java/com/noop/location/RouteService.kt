package com.noop.location

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.noop.NoopApplication
import com.noop.R
import com.noop.analytics.RouteMath
import com.noop.analytics.RouteMath.LatLng
import com.noop.ui.appLaunchIntent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Lets a GPS workout record its route with the screen off. Android demands an ongoing notification for
 * that, so this is the app's ONLY one: it exists only because the person started a workout with GPS on, it
 * speaks of the workout and never of the strap, and it leaves with the workout.
 *
 * It has nothing to do with the strap's connection, which no service holds ([com.noop.ble.LinkKeeper]).
 */
class RouteService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watch: Job? = null
    private val app get() = application as NoopApplication

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // First, whatever comes next: Android crashes an app that was started this way and does not.
        val shown = runCatching {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
            ServiceCompat.startForeground(this, NOTIF_ID, notification(), type)
        }.isSuccess
        if (!shown || !GpsSession.state.value.active) {
            leave()
            return START_NOT_STICKY
        }
        app.linkKeeper.route.keepOffScreen(true)
        watch?.cancel()
        watch = scope.launch {
            launch { GpsSession.state.map { it.active }.distinctUntilChanged().collect { if (!it) leave() } }
            val still = StillWatch(SystemClock.elapsedRealtime())
            while (true) {
                delay(CHECK_MS)
                val now = SystemClock.elapsedRealtime()
                if (app.linkKeeper.visible) still.reset(now)
                else if (still.forgotten(GpsSession.state.value.track.lastOrNull(), now)) leave()
            }
        }
        return START_NOT_STICKY
    }

    private fun leave() {
        app.linkKeeper.route.keepOffScreen(false)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        app.linkKeeper.route.keepOffScreen(false)
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(): Notification {
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.tuup_route_channel), NotificationManager.IMPORTANCE_LOW)
                .apply { setShowBadge(false) },
        )
        val session = GpsSession.state.value
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_heart)
            .setContentTitle(getString(R.string.tuup_route_title))
            .setContentText(getString(R.string.tuup_route_text))
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0, appLaunchIntent(this), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            .setWhen(session.startMs)
            .setShowWhen(session.startMs > 0L)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "tup_workout_route"
        private const val NOTIF_ID = 4202
        private const val CHECK_MS = 5 * 60_000L

        /** Does nothing without a GPS workout. Call it with the app on screen, or Android refuses it. */
        fun start(context: Context) {
            if (!GpsSession.state.value.active) return
            val allowed = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
            if (allowed != PackageManager.PERMISSION_GRANTED) return
            runCatching { ContextCompat.startForegroundService(context, Intent(context, RouteService::class.java)) }
        }
    }
}

/** Tells a workout somebody forgot to end from one going on: an hour in the same place, the app never opened. */
internal class StillWatch(private var since: Long) {
    private var anchor: LatLng? = null

    fun reset(nowMs: Long) {
        since = nowMs
    }

    fun forgotten(at: LatLng?, nowMs: Long): Boolean {
        val from = anchor
        if (at != null && (from == null || RouteMath.haversineMeters(from, at) > SAME_PLACE_M)) {
            anchor = at
            since = nowMs
        }
        return nowMs - since >= STILL_MS
    }

    companion object {
        const val STILL_MS = 60 * 60_000L

        /** Wide enough for GPS drift indoors. */
        const val SAME_PLACE_M = 150.0
    }
}
