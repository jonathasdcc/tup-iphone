package com.noop.alarm

import android.content.Context
import com.noop.NoopApplication
import com.noop.ble.WhoopBleClient
import com.noop.ui.NoopPrefs
import com.noop.ui.nextSmartAlarmEpochSec
import kotlinx.coroutines.delay

/**
 * The one alarm. The strap's own alarm at the chosen time is the alarm; it buzzes with the phone off or the app
 * closed. Around it there are two extras:
 *
 * - the phone rings [PHONE_DELAY_MIN] minutes later ([SmartAlarmScheduler], an exact Android alarm that needs
 *   neither the strap nor the app);
 * - in the last [EARLY_MIN] minutes the background visits look at how the heart is doing and, when it has already
 *   risen from its floor, buzz the strap there and then.
 *
 * Neither extra ever touches the time that was chosen: an early buzz that is slept through still has the phone
 * behind it or, with the phone off, the strap's own alarm.
 */
object WakePlan {
    const val PHONE_DELAY_MIN = 5
    const val EARLY_MIN = 30

    /** Android lets an idle app wake up about once every nine minutes. */
    private const val LOOK_EVERY_MS = 10 * 60_000L

    /** The strap keeps its alarm, so it is only sent again when it changed or once in a while. */
    private const val RESEND_MS = 6 * 3_600_000L

    private const val KEY_PHONE = "wake.phoneToo"
    private const val KEY_LIGHT = "wake.lightSleep"
    private const val KEY_JOINED = "wake.joined"
    private const val KEY_DONE = "wake.doneFor"
    private const val KEY_EARLY = "wake.earlyFor"
    private const val KEY_SENT = "wake.sent"
    private const val KEY_SENT_AT = "wake.sentAt"

    private fun prefs(c: Context) = NoopPrefs.of(c)

    fun phoneToo(c: Context) = prefs(c).getBoolean(KEY_PHONE, true)
    fun setPhoneToo(c: Context, on: Boolean) = prefs(c).edit().putBoolean(KEY_PHONE, on).apply()
    fun lightSleep(c: Context) = prefs(c).getBoolean(KEY_LIGHT, true)
    fun setLightSleep(c: Context, on: Boolean) = prefs(c).edit().putBoolean(KEY_LIGHT, on).apply()

    /**
     * There used to be two alarms, one on the strap and one on the phone, each with its own time. The strap's
     * wins when it was on; otherwise the phone's end of window, the time it was sure to ring, becomes the time.
     */
    fun joinOnce(c: Context) {
        val p = prefs(c)
        if (p.getBoolean(KEY_JOINED, false)) return
        val phone = SmartAlarmStore.from(c)
        if (!NoopPrefs.smartAlarmEnabled(c) && phone.enabled) {
            fun sure(minute: Int) = (minute + phone.windowMinutes) % SmartAlarmStore.MINUTES_PER_DAY
            NoopPrefs.setSmartAlarmMinutes(c, sure(phone.targetMinutes))
            NoopPrefs.setSmartAlarmWeekdays(c, phone.weekdays)
            NoopPrefs.setSmartAlarmDayOverrides(c, phone.targetOverrides.mapValues { sure(it.value) })
            NoopPrefs.setSmartAlarmEnabled(c, true)
        }
        NoopPrefs.setBuzzWhoop4WithAlarm(c, false)
        p.edit().putBoolean(KEY_JOINED, true).apply()
        followOnPhone(c)
    }

    /** Copies the alarm to the phone's. False when Android has not allowed exact alarms, so the phone will not ring. */
    fun followOnPhone(c: Context): Boolean {
        val phone = SmartAlarmStore.from(c)
        phone.targetMinutes = NoopPrefs.smartAlarmMinutes(c)
        phone.windowMinutes = PHONE_DELAY_MIN
        phone.weekdays = NoopPrefs.smartAlarmWeekdays(c)
        phone.targetOverrides = NoopPrefs.smartAlarmDayOverrides(c)
        phone.enabled = NoopPrefs.smartAlarmEnabled(c) && phoneToo(c)
        val wind = WindDownStore.from(c)
        if (wind.enabled) WindDownScheduler.schedule(c, wind, phone.targetMinutes, phone.targetOverrides)
        if (phone.enabled) return SmartAlarmScheduler.arm(c, phone) != null
        SmartAlarmScheduler.cancel(c, phone)
        return true
    }

    /** When the strap buzzes next, in seconds; null while the alarm is off. A morning already over is skipped. */
    fun next(c: Context, nowMs: Long = System.currentTimeMillis()): Long? {
        if (!NoopPrefs.smartAlarmEnabled(c)) return null
        val done = prefs(c).getLong(KEY_DONE, 0L)
        fun after(ms: Long) = nextSmartAlarmEpochSec(
            NoopPrefs.smartAlarmMinutes(c), NoopPrefs.smartAlarmWeekdays(c), ms, dayOverrides = NoopPrefs.smartAlarmDayOverrides(c),
        )
        return after(nowMs)?.let { if (it == done) after(it * 1000L) else it }
    }

    /** Puts the next alarm on the strap, or takes it off. Without a link the client only notes it, so it is sent again next time. */
    fun arm(c: Context, ble: WhoopBleClient, force: Boolean) {
        val p = prefs(c)
        val want = next(c) ?: 0L
        val fresh = System.currentTimeMillis() - p.getLong(KEY_SENT_AT, 0L) in 0 until RESEND_MS
        if (!force && fresh && p.getLong(KEY_SENT, -1L) == want) return
        if (want == 0L) ble.disableStrapAlarm() else ble.armStrapAlarm(want)
        val reached = ble.state.value.connected
        p.edit().putLong(KEY_SENT, if (reached) want else -1L).putLong(KEY_SENT_AT, System.currentTimeMillis()).apply()
    }

    /** How long until the next visit: the usual [period], sooner around the minutes before the alarm. */
    fun visitDelay(c: Context, period: Long, nowMs: Long = System.currentTimeMillis()): Long =
        if (lightSleep(c)) visitDelay(next(c, nowMs)?.times(1000L), period, nowMs) else period

    internal fun visitDelay(wakeMs: Long?, period: Long, nowMs: Long): Long {
        if (wakeMs == null) return period
        val opens = wakeMs - EARLY_MIN * 60_000L
        return when {
            nowMs >= opens -> minOf(period, LOOK_EVERY_MS)
            opens - nowMs < period -> maxOf(opens - nowMs, 60_000L)
            else -> period
        }
    }

    /** Inside the last minutes before the alarm: buzz now if the body is already on its way up. Once a morning. */
    internal suspend fun wakeEarly(app: NoopApplication, ble: WhoopBleClient, deviceId: String) {
        if (!lightSleep(app)) return
        val nowMs = System.currentTimeMillis()
        val wake = next(app, nowMs) ?: return
        val left = wake - nowMs / 1000L
        // The last three minutes belong to the alarm itself.
        if (left !in 180L..EARLY_MIN * 60L || prefs(app).getLong(KEY_EARLY, 0L) == wake) return
        val now = nowMs / 1000L
        val heart = app.repository.hrSamplesUnion(deviceId, now - LOOK_BACK_SEC, now).map { it.ts to it.bpm }
        if (!stirring(heart, now) || !ble.state.value.connected) {
            ble.externalLog("Alarm: ${left / 60} min to go, still settled (${heart.size} readings)")
            return
        }
        ble.externalLog("Alarm: light sleep ${left / 60} min before the time, buzzing now")
        prefs(app).edit().putLong(KEY_EARLY, wake).apply()
        repeat(3) {
            ble.buzzStrapOnce()
            delay(3_500L)
        }
        // With the phone behind it, the strap is done for today; without it, the strap's own alarm stays on.
        if (SmartAlarmStore.from(app).let { it.enabled && it.scheduledDeadlineMs > nowMs }) {
            prefs(app).edit().putLong(KEY_DONE, wake).apply()
            arm(app, ble, force = true)
        }
    }

    /** Whoever opens the app after the strap buzzed is up: the phone need not ring as well. */
    fun onAppOpened(c: Context, nowMs: Long = System.currentTimeMillis()) {
        val phone = SmartAlarmStore.from(c)
        val due = phone.scheduledDeadlineMs
        if (!phone.enabled || due <= nowMs) return
        val strap = due - PHONE_DELAY_MIN * 60_000L
        val buzzed = nowMs >= strap || prefs(c).getLong(KEY_DONE, 0L) * 1000L == strap
        if (buzzed) SmartAlarmScheduler.arm(c, phone, afterFire = true)
    }

    private const val LOOK_BACK_SEC = 3 * 3_600L

    /**
     * Whether the heart has left its floor: the last minutes sit [RISE_BPM] above the low end of the last three
     * hours. That is lighter sleep or waking, not deep sleep. It needs an hour of readings and fresh ones; with
     * less it says no, and the alarm rings at its time.
     */
    internal fun stirring(heart: List<Pair<Long, Int>>, now: Long): Boolean {
        val minutes = heart.filter { it.second in 30..220 && it.first <= now }.groupBy { it.first / 60 }
            .toSortedMap().map { (m, v) -> m to v.map { it.second }.average() }
        if (minutes.size < 60) return false
        val last = minutes.last().first
        if (now / 60 - last > 12) return false
        val recent = minutes.filter { last - it.first < 4 }.map { it.second }
        if (recent.size < 3) return false
        val floor = minutes.map { it.second }.sorted().let { it[it.size / 10] }
        return recent.sorted()[recent.size / 2] >= floor + RISE_BPM && recent.min() > floor + RISE_BPM / 2
    }

    private const val RISE_BPM = 6.0
}
