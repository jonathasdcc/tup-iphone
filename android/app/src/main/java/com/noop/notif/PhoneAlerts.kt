package com.noop.notif

import android.Manifest
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.noop.NoopApplication

/** Decides whether what happened on the phone is worth a buzz, and hands it to [WristAlerts]. Main thread. */
internal object PhoneAlerts {
    private const val PHONE = "phone"
    private val gate = WristRules.MessageGate()

    private fun app(c: Context) = c.applicationContext as NoopApplication

    fun hasAccess(c: Context): Boolean = c.packageName in NotificationManagerCompat.getEnabledListenerPackages(c)

    val PHONE_PERMISSIONS = arrayOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.ANSWER_PHONE_CALLS)
    fun hasPhone(c: Context): Boolean =
        PHONE_PERMISSIONS.all { ContextCompat.checkSelfPermission(c, it) == PackageManager.PERMISSION_GRANTED }

    /** Android keeps the listener only while there is something to listen for. */
    fun follow(c: Context) {
        if (!hasAccess(c)) return
        if (WristPrefs.any(c)) {
            runCatching { NotificationListenerService.requestRebind(ComponentName(c, TupNotificationListener::class.java)) }
        } else {
            TupNotificationListener.live?.let { runCatching { it.requestUnbind() } }
            app(c).wrist.stopAll()
        }
    }

    /** The watch is on it, or the phone was told to be quiet. */
    private fun hushed(c: Context, passesQuiet: Boolean): Boolean {
        if (WristPrefs.respectQuiet(c) && !passesQuiet) return true
        return WristPrefs.onlyWithoutWatch(c) && WatchFinder.look(c).state == WatchFinder.State.CONNECTED
    }

    private fun quietOff(c: Context): Boolean =
        c.getSystemService(NotificationManager::class.java).currentInterruptionFilter.let {
            it == NotificationManager.INTERRUPTION_FILTER_ALL || it == NotificationManager.INTERRUPTION_FILTER_UNKNOWN
        }

    private fun ring(c: Context, key: String, decline: () -> Boolean, stillRinging: () -> Boolean) = app(c).wrist.ring(
        key,
        WristAlerts.Ring(WristPrefs.rhythm(c), WristPrefs.callForce(c), WristPrefs.tapAction(c), decline, stillRinging),
    )

    fun phoneState(c: Context, state: String?) {
        if (state != TelephonyManager.EXTRA_STATE_RINGING) return app(c).wrist.ended(PHONE)
        if (!WristPrefs.calls(c) || hushed(c, quietOff(c))) return
        ring(c, PHONE, { hangUp(c) }) { phoneRinging(c) }
    }

    @Suppress("DEPRECATION", "MissingPermission")
    private fun phoneRinging(c: Context): Boolean = runCatching {
        c.getSystemService(TelephonyManager::class.java).callState == TelephonyManager.CALL_STATE_RINGING
    }.getOrDefault(true)

    /** Only a call that is still ringing: a late tap must never hang up on someone. */
    @Suppress("DEPRECATION", "MissingPermission")
    private fun hangUp(c: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        return runCatching {
            c.getSystemService(TelephonyManager::class.java).callState == TelephonyManager.CALL_STATE_RINGING &&
                c.getSystemService(TelecomManager::class.java).endCall()
        }.getOrDefault(false)
    }

    fun posted(c: Context, sbn: StatusBarNotification, passesQuiet: Boolean, silent: Boolean) {
        if (sbn.packageName == c.packageName || !WristPrefs.any(c)) return
        val n = sbn.notification ?: return
        val note = noteOf(sbn, n)
        if (WristRules.ringing(note)) {
            if (WristPrefs.calls(c) && !hushed(c, passesQuiet)) ring(c, sbn.key, { decline(n) }) { true }
            return
        }
        // The same notification goes from "ringing" to "in progress" when the call is answered.
        app(c).wrist.ended(sbn.key)
        if (!WristPrefs.messages(c) || sbn.packageName !in WristPrefs.apps(c)) return
        if (!WristRules.message(note) || !gate.isNew(note) || silent) return
        if (WristPrefs.onlyLocked(c) && inUse(c)) return
        if (hushed(c, passesQuiet) || !gate.mayBuzz(System.currentTimeMillis())) return
        app(c).wrist.message(WristPrefs.messageTaps(c), WristPrefs.messageForce(c))
    }

    fun removed(c: Context, key: String) = app(c).wrist.ended(key)

    private fun inUse(c: Context): Boolean =
        c.getSystemService(PowerManager::class.java).isInteractive && !c.getSystemService(KeyguardManager::class.java).isKeyguardLocked

    internal fun noteOf(sbn: StatusBarNotification, n: Notification) = WristRules.Note(
        app = sbn.packageName, key = sbn.key, category = n.category, whenMs = if (n.`when` > 0) n.`when` else sbn.postTime,
        ongoing = sbn.isOngoing,
        service = n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0,
        summary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
        autoCancel = n.flags and Notification.FLAG_AUTO_CANCEL != 0,
        fullScreen = n.fullScreenIntent != null, buttons = n.actions?.size ?: 0,
        callType = n.extras?.takeIf { it.containsKey(CALL_TYPE) }?.getInt(CALL_TYPE),
        progress = (n.extras?.getInt(Notification.EXTRA_PROGRESS_MAX) ?: 0) > 0,
    )

    /** The call's own "decline" button. Without one that is certain, nothing is pressed: the wrong one would answer. */
    @Suppress("DEPRECATION")
    internal fun decline(n: Notification): Boolean {
        val button = n.extras?.getParcelable<android.os.Parcelable>(DECLINE) as? PendingIntent
            ?: n.actions?.filter { a -> a.title?.trim()?.toString()?.lowercase() in DECLINE_WORDS }?.singleOrNull()?.actionIntent
            ?: return false
        return runCatching { button.send() }.isSuccess
    }

    /** Set by Android's own call notifications (Notification.CallStyle). */
    private const val CALL_TYPE = "android.callType"
    private const val DECLINE = "android.declineIntent"
    private val DECLINE_WORDS = setOf("recusar", "rejeitar", "decline", "reject", "rechazar")
}

/**
 * Android binds this by itself once the person allows it, with no notification and no screen. It only looks at
 * which app spoke and what kind of notice it is; never at the text or the sender.
 */
class TupNotificationListener : NotificationListenerService() {
    override fun onListenerConnected() {
        live = this
        if (!WristPrefs.any(this)) runCatching { requestUnbind() }
    }

    override fun onListenerDisconnected() { live = null }

    override fun onNotificationPosted(sbn: StatusBarNotification?, rankingMap: RankingMap?) {
        if (sbn == null) return
        val rank = Ranking()
        val ranked = rankingMap?.getRanking(sbn.key, rank) == true
        runCatching {
            PhoneAlerts.posted(
                this, sbn,
                passesQuiet = !ranked || rank.matchesInterruptionFilter(),
                silent = ranked && rank.importance < NotificationManager.IMPORTANCE_DEFAULT,
            )
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn != null) runCatching { PhoneAlerts.removed(this, sbn.key) }
    }

    internal companion object {
        @Volatile var live: TupNotificationListener? = null
    }
}

/** The phone's own calls. Only that it rings and that it stopped; the number is never read. */
class PhoneCallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        runCatching { PhoneAlerts.phoneState(context, intent.getStringExtra(TelephonyManager.EXTRA_STATE)) }
    }
}
