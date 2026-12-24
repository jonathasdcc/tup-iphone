package com.noop.notif

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import com.noop.NoopApplication
import com.noop.ble.StrapSync
import com.noop.notif.WristRules.Force
import com.noop.notif.WristRules.Rhythm
import com.noop.notif.WristRules.TapAction
import com.noop.ui.NoopPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Buzzes the strap for calls and messages. The strap is not kept connected for it: the link is opened for one
 * alert and let go right after, and nothing of it shows on the phone. If the link is already up (the app is open,
 * a workout runs, a visit is reading the history) it is shared, and whoever opened it keeps it.
 *
 * Main thread only.
 */
internal class WristAlerts(
    private val strap: Strap,
    private val scope: CoroutineScope,
    private val clock: () -> Long,
) {
    /** What the alerts need of the strap; the tests put a pretend one here. */
    interface Strap {
        /** False when there is no strap to look for, or the person let it go. */
        val wanted: Boolean
        val ready: Boolean
        /** Start connecting. Harmless when already connected or on the way. */
        fun reach()
        fun buzz(loops: Int)
        /** The alert is over: disconnect, unless someone else uses the link. */
        fun release()
        fun log(text: String)
    }

    class Ring(
        val rhythm: Rhythm,
        val force: Force,
        val onTap: TapAction,
        val decline: () -> Boolean = { false },
        /** Asked before every group of buzzes, in case the news that the call ended got lost. */
        val stillRinging: () -> Boolean = { true },
        val onTapFelt: () -> Unit = {},
    )

    private class Call(val ring: Ring, val since: Long)
    private class Message(val taps: Int, val force: Force, val since: Long)

    private val calls = LinkedHashMap<String, Call>()
    /** Silenced or declined, but the phone has not said that it is over. */
    private val hushed = HashMap<String, Long>()
    private var message: Message? = null
    private var job: Job? = null
    private var motorUntil = 0L
    private var misses = 0
    private var awayUntil = 0L

    val busy: Boolean get() = job?.isActive == true

    fun ring(key: String, ring: Ring) {
        val now = clock()
        if (key in calls || now < (hushed[key] ?: 0L) || !strap.wanted) return
        calls[key] = Call(ring, now)
        work()
    }

    /** The call was answered, declined or given up. */
    fun ended(key: String) {
        hushed -= key
        calls -= key
    }

    fun message(taps: Int, force: Force) {
        if (!strap.wanted || calls.isNotEmpty()) return
        val now = clock()
        if (!strap.ready && now < awayUntil) return
        message = Message(taps, force, now)
        work()
    }

    /** Two taps on the strap. True when they were about a call and nobody else should act on them. */
    fun tapped(): Boolean {
        val (key, call) = calls.entries.firstOrNull() ?: return false
        if (clock() < motorUntil) {
            strap.log("Call alert: taps during a buzz, ignored")
            return true
        }
        call.ring.onTapFelt()
        when (call.ring.onTap) {
            TapAction.NOTHING -> return true
            TapAction.SILENCE -> strap.log("Call alert: silenced from the strap")
            TapAction.DECLINE -> strap.log("Call alert: declined from the strap, done=${call.ring.decline()}")
        }
        calls -= key
        hushed[key] = clock() + WristRules.LONGEST_RING_MS
        return true
    }

    fun stopAll() {
        calls.clear()
        hushed.clear()
        message = null
    }

    private fun work() {
        if (busy) return
        job = scope.launch {
            val began = clock()
            var found = false
            try {
                while (true) {
                    val now = clock()
                    calls.entries.removeAll { (_, c) -> now - c.since >= WristRules.LONGEST_RING_MS || !c.ring.stillRinging() }
                    val call = calls.values.firstOrNull()
                    if (call != null) message = null
                    if (message.let { it != null && now - it.since >= WristRules.MESSAGE_WAIT_MS }) message = null
                    val msg = message
                    if (call == null && msg == null) break
                    if (!strap.ready) {
                        strap.reach()
                        delay(STEP_MS)
                        continue
                    }
                    if (!found) {
                        found = true
                        strap.log("Wrist alert: strap ready after ${now - began} ms")
                    }
                    if (call != null) {
                        val ring = call.ring
                        for (i in 1..ring.rhythm.taps) {
                            if (call !in calls.values) break
                            tap(ring.force)
                        }
                        val pause = clock() + ring.rhythm.pauseMs
                        while (call in calls.values && clock() < pause) delay(STEP_MS)
                    } else if (msg != null) {
                        message = null
                        repeat(msg.taps) { tap(msg.force) }
                    }
                }
            } finally {
                if (found) { misses = 0; awayUntil = 0L } else if (++misses >= WristRules.MISSES) awayUntil = clock() + WristRules.AWAY_MS
                strap.release()
            }
        }
    }

    private suspend fun tap(force: Force) {
        motorUntil = clock() + force.spacingMs / 2 + WristRules.TAP_DEAF_MS
        strap.buzz(force.loops)
        delay(force.spacingMs)
    }

    companion object {
        private const val STEP_MS = 200L

        fun create(app: NoopApplication, scope: CoroutineScope) =
            WristAlerts(AppStrap(app), scope, SystemClock::elapsedRealtime)
    }
}

/** The real strap. */
private class AppStrap(private val app: NoopApplication) : WristAlerts.Strap {
    private val awake: PowerManager.WakeLock by lazy {
        (app.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tup:alert").apply { setReferenceCounted(false) }
    }

    override val wanted: Boolean
        get() = NoopPrefs.lastDevice(app) != null && !NoopPrefs.strapReleasedByUser(app)

    override val ready: Boolean get() = app.ble.state.value.let { it.connected && it.bonded } && !app.ble.lettingGo

    override fun reach() {
        val saved = NoopPrefs.lastDevice(app) ?: return
        val ble = app.ble
        runCatching { if (!awake.isHeld) awake.acquire(WristRules.LONGEST_RING_MS + 10_000L) }
        if (ble.state.value.connected) return
        // Opened for the alert alone: the history can wait for its own visit, and the battery is spared.
        if (!app.linkKeeper.held && !StrapSync.visiting) ble.alertOnly = true
        ble.resetReconnectBackoff()
        ble.resumeLink(saved.first, saved.second)
    }

    override fun buzz(loops: Int) = app.ble.buzzFelt(loops)

    override fun release() {
        val ble = app.ble
        val skipped = ble.alertOnly
        ble.alertOnly = false
        when {
            // The app came on screen meanwhile: give it the history that was left out.
            app.linkKeeper.held -> if (skipped) ble.onForeground()
            StrapSync.visiting -> Unit
            else -> ble.releaseLink()
        }
        runCatching { if (awake.isHeld) awake.release() }
    }

    override fun log(text: String) = app.ble.externalLog(text)
}
