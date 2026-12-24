package com.noop.ble

import android.os.SystemClock
import com.noop.NoopApplication
import com.noop.alarm.WakePlan
import com.noop.notif.BatteryAlertNotifier
import com.noop.notif.Notices
import com.noop.ui.NoopPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/**
 * One background visit to the strap, with no notification: connect, drain its history, disconnect.
 *
 * When the history brings no heart rate for the time the app was closed (layout v25, or a strap that is not
 * banking), the visit also stays long enough to record a live reading. That is a real point every
 * [SyncAlarm] period, and the only heart rate such a strap can give without holding the link open.
 */
internal object StrapSync {
    private const val CONNECT_TIMEOUT_MS = 30_000L
    private const val LIVE_READING_SECONDS = 40
    private const val MIN_BETWEEN_VISITS_MS = 5 * 60_000L

    /** A gap shorter than this says nothing about what the history holds. */
    private const val MIN_GAP_SECONDS = 300L

    /** Let the last buffered readings reach the database before the process can be frozen. */
    private const val FLUSH_MS = 1_500L

    private const val CLOSING_MS = 3_000L

    private val lock = Mutex()
    @Volatile private var lastVisitAt = 0L

    /** A visit owns the link, so an alert that ends meanwhile does not close it. */
    @Volatile var visiting = false
        private set

    /**
     * Runs a visit of at most [budgetMs]. [finishing] = the app just left the screen: drain what is in
     * flight over the link that is already up, but do not open one.
     */
    suspend fun visit(app: NoopApplication, budgetMs: Long, finishing: Boolean) = lock.withLock {
        val link = app.linkKeeper
        // On screen or training: LinkKeeper looks after the link.
        if (link.held) return@withLock
        val saved = NoopPrefs.lastDevice(app)
        if (saved == null || NoopPrefs.strapReleasedByUser(app)) return@withLock
        withContext(Dispatchers.Main) {
            val ble = app.ble
            // Again: the app may have come on screen while this waited for the main thread.
            if (link.held) return@withContext
            // An alert is just closing its link: wait for that, or this visit would mistake it for its own.
            withTimeoutOrNull(CLOSING_MS) { while (ble.lettingGo) delay(100L) }
            val now = SystemClock.elapsedRealtime()
            val connected = ble.state.value.connected
            if (!connected && lastVisitAt > 0L && now - lastVisitAt < MIN_BETWEEN_VISITS_MS) return@withContext
            try {
                if (!connected && finishing) return@withContext
                visiting = true
                ble.alertOnly = false
                withTimeoutOrNull(budgetMs) { drain(app, ble, saved.first, saved.second, finishing) }
                    ?: ble.externalLog("Background sync: out of time, the rest stays on the strap")
            } finally {
                // Also on cancellation, so a frozen process is never left owning a live link.
                withContext(NonCancellable) {
                    visiting = false
                    // A call is ringing on the strap: the alert lets go when it is done.
                    if (!link.held && !app.wrist.busy) {
                        ble.releaseLink()
                        delay(FLUSH_MS)
                    }
                    lastVisitAt = SystemClock.elapsedRealtime()
                }
            }
        }
    }

    private suspend fun drain(app: NoopApplication, ble: WhoopBleClient, address: String, model: WhoopModel, finishing: Boolean) {
        val link = app.linkKeeper
        val deviceId = app.activeDeviceId
        val lastReading = runCatching { app.repository.latestHrSampleTs(deviceId) }.getOrNull()
        if (!ble.state.value.connected) {
            ble.externalLog("Background sync: connecting")
            ble.resetReconnectBackoff()
            ble.resumeLink(address, model)
        }
        val up = withTimeoutOrNull(CONNECT_TIMEOUT_MS) { ble.state.first { it.connected && it.bonded } }
        if (up == null) {
            ble.externalLog("Background sync: strap not reachable, will try again")
            return
        }
        val upAt = System.currentTimeMillis() / 1000
        // The strap's alarm fires once and is gone: put the next one on while there is a link.
        WakePlan.arm(app, ble, force = false)
        ble.onForeground()   // a floored, already-gated sync request; a fresh connect kicks its own
        val settle = DrainSettle()
        var liveSeconds = 0
        while (!link.held) {
            delay(1_000L)
            val s = ble.state.value
            if (!s.connected && !s.analyzingHistory) break
            if (s.connected && s.heartRate != null) liveSeconds += 1
            if (settle.observe(s.backfilling || s.analyzingHistory)) break
        }
        if (!finishing && lastReading != null && upAt - lastReading >= MIN_GAP_SECONDS) {
            val filled = app.repository.hrFingerprintWindow(deviceId, lastReading + 1, upAt - 60).first
            ble.externalLog(
                "Background sync: ${(upAt - lastReading) / 60} min without readings, history brought $filled " +
                    "(layout v${ble.state.value.historyLayoutVersion ?: "?"})",
            )
            if (settle.sawWork) NoopPrefs.setHistoryHasHeartRate(app, filled > 0)
        }
        if (!finishing && !NoopPrefs.historyHasHeartRate(app)) {
            // Bounded: off the wrist there is no reading to wait for.
            var waited = 0
            while (!link.held && ble.state.value.connected && liveSeconds < LIVE_READING_SECONDS && waited < LIVE_READING_SECONDS) {
                delay(1_000L)
                waited += 1
                if (ble.state.value.heartRate != null) liveSeconds += 1
            }
            ble.externalLog("Background sync: $liveSeconds s of live heart rate")
        }
        if (!finishing) WakePlan.wakeEarly(app, ble, deviceId)
        // What the visit brought may be news: the night is scored, the goal is reached, the body is off its normal.
        Notices.afterVisit(app, ble)
        val s = ble.state.value
        BatteryAlertNotifier.onBatteryUpdate(app, s.batteryPct?.roundToInt(), s.charging)
        BatteryAlertNotifier.onCriticalBattery(app, s.batteryPct?.roundToInt(), s.charging)
    }
}
