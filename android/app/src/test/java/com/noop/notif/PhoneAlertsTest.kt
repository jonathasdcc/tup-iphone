package com.noop.notif

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import android.content.Intent
import android.os.Process
import android.service.notification.StatusBarNotification
import android.telephony.TelephonyManager
import com.noop.NoopApplication
import com.noop.ble.WhoopModel
import com.noop.ui.NoopPrefs
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** From what Android says to whether the strap is looked for. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = NoopApplication::class)
class PhoneAlertsTest {
    private val app = RuntimeEnvironment.getApplication() as NoopApplication
    private val nm = app.getSystemService(NotificationManager::class.java)

    @Before fun setUp() {
        NoopPrefs.setLastDevice(app, "00:11:22:33:44:55", WhoopModel.WHOOP4)
        NoopPrefs.setStrapReleasedByUser(app, false)
        nm.createNotificationChannel(NotificationChannel("c", "c", NotificationManager.IMPORTANCE_HIGH))
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        WristPrefs.setCalls(app, true); WristPrefs.setMessages(app, true)
        app.wrist.stopAll()
    }

    private fun message(at: Long, pkg: String = "com.whatsapp") =
        sbn(pkg, Notification.Builder(app, "c").setCategory("msg").setWhen(at).setContentTitle("x").build())

    @Suppress("DEPRECATION")
    private fun sbn(pkg: String, n: Notification) = StatusBarNotification(pkg, pkg, 1, "t", Process.myUid(), 0, 0, n, Process.myUserHandle(), 5L)

    private fun phone(state: String) = PhoneCallReceiver().onReceive(app, Intent(TelephonyManager.ACTION_PHONE_STATE_CHANGED).putExtra(TelephonyManager.EXTRA_STATE, state))

    private fun post(s: StatusBarNotification, passes: Boolean = true, silent: Boolean = false) = PhoneAlerts.posted(app, s, passes, silent)

    @Test fun aMessageReachesForTheStrap() { post(message(100)); assertTrue(app.wrist.busy) }

    @Test fun nothingIsDoneUntilItIsTurnedOn() {
        WristPrefs.setCalls(app, false); WristPrefs.setMessages(app, false)
        post(message(10)); phone(TelephonyManager.EXTRA_STATE_RINGING)
        assertFalse(app.wrist.busy)
    }

    @Test fun otherAppsSilentChatsAndDoNotDisturbStayQuiet() {
        post(message(10, "com.other")); post(message(11), silent = true); post(message(12), passes = false)
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(false)
        post(message(13))
        assertFalse(app.wrist.busy)
    }

    @Test fun thePhoneRings() {
        phone(TelephonyManager.EXTRA_STATE_RINGING)
        assertTrue(app.wrist.busy)
    }

    @Test fun doNotDisturbKeepsCallsAwayUnlessToldOtherwise() {
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        phone(TelephonyManager.EXTRA_STATE_RINGING)
        assertFalse(app.wrist.busy)
        WristPrefs.setRespectQuiet(app, false)
        phone(TelephonyManager.EXTRA_STATE_RINGING)
        assertTrue(app.wrist.busy)
    }

    @Test fun declinesACallOfAnAppByItsOwnButton() {
        fun press(a: String) = PendingIntent.getBroadcast(app, a.hashCode(), Intent(a), PendingIntent.FLAG_IMMUTABLE)
        val who = Person.Builder().setName("x").build()
        val n = Notification.Builder(app, "c").setSmallIcon(1).setStyle(Notification.CallStyle.forIncomingCall(who, press("no"), press("yes")))
            .setCategory("call").setFullScreenIntent(press("full"), true).build()
        val note = PhoneAlerts.noteOf(sbn("com.whatsapp", n), n)
        assertTrue("$note", WristRules.ringing(note))
        assertTrue(PhoneAlerts.decline(n))
        val sent = shadowOf(app).broadcastIntents.map { it.action }
        assertTrue("$sent", "no" in sent && "yes" !in sent)
        assertFalse("no sure button, nothing pressed", PhoneAlerts.decline(Notification.Builder(app, "c").addAction(0, "?", press("yes")).build()))
    }
}
