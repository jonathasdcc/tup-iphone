package com.noop.ble

import android.app.Activity
import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import androidx.core.content.ContextCompat
import com.noop.NoopApplication
import com.noop.location.RouteRecorder
import com.noop.location.RouteService
import com.noop.ui.NoopPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Owns the strap link across the app coming on and off screen. No foreground service holds it, by the owner's
 * choice: Android would show an ongoing notification for it, and Tup never shows one about the connection.
 *
 * On screen, or during a strength workout: keep the strap connected. Otherwise: hand over to [StrapSyncWorker], which finishes the
 * drain and disconnects. Letting go matters: Android freezes a cached process, and a frozen process that
 * still owns a chatty GATT link gets killed for not reading it.
 */
class LinkKeeper(private val app: NoopApplication) : Application.ActivityLifecycleCallbacks {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var startedActivities = 0
    private var resumeJob: Job? = null

    /** True while any NOOP screen is on display. */
    @Volatile
    var visible = false
        private set

    /** True while a strength workout runs: the strap stays connected for the double taps, on screen or not. */
    @Volatile
    private var training = false

    /** The link has an owner, so the background visits leave it alone. */
    val held: Boolean get() = visible || training

    /** The GPS route of a workout; nothing to do with the strap, but it follows the same screen. */
    val route = RouteRecorder(app) { app.ble }

    fun install() {
        app.registerActivityLifecycleCallbacks(this)
        route.install()
        ContextCompat.registerReceiver(
            app,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    // Radio-on is left to the resume loop, so a toggle never reconnects a strap nobody is using.
                    when (intent?.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                        BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF ->
                            if (held) app.ble.onBluetoothRadioOff()
                    }
                }
            },
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        StrapSyncWorker.reschedule(app)
    }

    /** Apply a newly chosen [SyncMode]. */
    fun onModeChanged() = StrapSyncWorker.reschedule(app)

    private fun onEnterForeground() {
        visible = true
        route.setOnScreen(true)
        // A GPS workout whose notification had to go, e.g. because Android ended the process.
        RouteService.start(app)
        keepConnected()
    }

    private fun keepConnected() {
        resumeJob?.cancel()
        resumeJob = scope.launch {
            // The first launch builds its ViewModel (and pins the active strap) right after this.
            delay(FIRST_RESUME_DELAY_MS)
            app.ble.resetReconnectBackoff()
            // A loop rather than one call: a release that was already in flight completes AFTER we come
            // back on screen, and the strap may also only come into range later.
            while (isActive) {
                val saved = NoopPrefs.lastDevice(app)
                if (saved != null && !NoopPrefs.strapReleasedByUser(app)) {
                    app.ble.resumeLink(saved.first, saved.second)
                }
                delay(RESUME_CHECK_MS)
            }
        }
    }

    private fun onEnterBackground() {
        visible = false
        route.setOnScreen(false)
        if (!training) letGo()
    }

    private fun letGo() {
        resumeJob?.cancel()
        resumeJob = null
        StrapSyncWorker.finishNow(app)
    }

    /** A strength workout started or ended. Main thread. */
    fun setTraining(on: Boolean) {
        if (training == on) return
        training = on
        if (visible) return
        if (on) keepConnected() else letGo()
    }

    override fun onActivityStarted(activity: Activity) {
        startedActivities += 1
        if (startedActivities == 1 && !visible) onEnterForeground()
    }

    override fun onActivityStopped(activity: Activity) {
        startedActivities = (startedActivities - 1).coerceAtLeast(0)
        // A rotation stops and restarts the activity; that is not leaving the app.
        if (startedActivities == 0 && !activity.isChangingConfigurations) onEnterBackground()
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivityResumed(activity: Activity) {}
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}

    private companion object {
        const val FIRST_RESUME_DELAY_MS = 700L
        const val RESUME_CHECK_MS = 5_000L
    }
}
