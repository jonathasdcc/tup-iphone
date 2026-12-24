package com.noop.ble

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.Application
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Looper
import com.noop.NoopApplication
import com.noop.location.RouteService
import com.noop.ui.NoopPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** The link must come back after being let go, and only when something is entitled to it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = NoopApplication::class)
class LinkReleaseTest {
    private val app: NoopApplication = RuntimeEnvironment.getApplication() as NoopApplication
    private val address = "AA:BB:CC:DD:EE:01"

    private fun gatts(): List<BluetoothGatt> {
        val adapter = (app.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        return shadowOf(adapter.getRemoteDevice(address)).bluetoothGatts
    }

    private fun run(ms: Long = 0) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Before fun setUp() {
        shadowOf(app as Application).grantPermissions(
            Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN,
        )
        val adapter = (app.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        shadowOf(adapter).setEnabled(true)
        NoopPrefs.setLastDevice(app, address, WhoopModel.WHOOP4)
    }

    @Test fun aConnectionThatNeverCameUpDoesNotBlockTheNextOne() {
        app.ble.resumeLink(address, WhoopModel.WHOOP4); run()
        assertEquals(1, gatts().size)
        app.ble.resumeLink(address, WhoopModel.WHOOP4); run()
        assertEquals("already pending", 1, gatts().size)
        app.ble.releaseLink(); run(5_000)
        app.ble.resumeLink(address, WhoopModel.WHOOP4); run()
        assertEquals(2, gatts().size)
    }

    @Test fun releasingDoesNotScheduleAReconnect() {
        app.ble.resumeLink(address, WhoopModel.WHOOP4); run()
        app.ble.releaseLink(); run(180_000)
        assertEquals(1, gatts().size)
    }

    @Test fun openingTheAppConnectsAndLeavingItStopsAsking() {
        val screen = Robolectric.buildActivity(Activity::class.java).create().start()
        assertTrue(app.linkKeeper.visible)
        run(1_000)
        assertEquals(1, gatts().size)
        screen.stop()
        assertFalse(app.linkKeeper.visible)
        assertFalse(app.linkKeeper.visible)
        app.ble.releaseLink(); run(60_000)
        assertEquals(1, gatts().size)
        screen.start(); run(1_000)
        assertEquals("comes back when reopened", 2, gatts().size)
    }

    @Test fun anExplicitDisconnectIsRespected() {
        NoopPrefs.setStrapReleasedByUser(app, true)
        Robolectric.buildActivity(Activity::class.java).create().start()
        run(20_000)
        assertEquals(0, gatts().size)
    }

    @Test fun noServiceIsStartedInAutomaticMode() {
        Robolectric.buildActivity(Activity::class.java).create().start(); run(20_000)
        assertEquals(null, shadowOf(app as Application).nextStartedService)
    }

    // MARK: the connected notification must never exist

    /** With no other service declared, Android cannot show one about the strap whatever the code does. The two are a workout the person started. */
    @Test fun onlyAWorkoutMayHaveAnOngoingNotification() {
        val info = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_SERVICES)
        val own = info.services.orEmpty().filter { it.name.startsWith("com.noop.") }
        assertTrue(own.isNotEmpty())
        assertEquals(
            mapOf(
                RouteService::class.java.name to ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
                com.noop.train.TrainService::class.java.name to ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            ),
            own.filter { it.foregroundServiceType != 0 }.associate { it.name to it.foregroundServiceType },
        )
    }

    private fun service() = shadowOf(app as Application).nextStartedService

    /** A visit that checked while the app was closed and ran just after it opened used to start the service. */
    @Test fun openingTheAppInTheMiddleOfAVisitStartsNoService() {
        val job = CoroutineScope(Dispatchers.Default).launch { StrapSync.visit(app, 5_000L, finishing = false) }
        Thread.sleep(300)   // past its first check, waiting for the main thread
        Robolectric.buildActivity(Activity::class.java).create().start()
        repeat(200) { if (job.isActive) { run(1_000); Thread.sleep(5) } }
        assertTrue(job.isCompleted)
        assertEquals(null, service())
    }

    @Test fun theRetiredAlwaysChoiceBecomesAutomatic() {
        NoopPrefs.of(app).edit().putString(NoopPrefs.KEY_SYNC_MODE, "ALWAYS").apply()
        assertEquals(SyncMode.AUTO, NoopPrefs.syncMode(app))
        SyncAlarm.ensure(app)
        assertEquals("and the visits are scheduled", 1, alarms().size)
    }

    // MARK: background visits

    private fun setClosed(visit: suspend () -> Unit, advance: () -> Unit) {
        val job = CoroutineScope(Dispatchers.Default).launch { visit() }
        // Steps the main looper (where the visit runs) until the visit ends.
        repeat(400) { if (job.isActive) { advance(); Thread.sleep(5) } }
        assertTrue("the visit ended", job.isCompleted)
    }

    @Test fun aVisitWithTheAppClosedConnectsAndLetsGo() {
        setClosed({ StrapSync.visit(app, 48_000L, finishing = false) }) { run(1_000) }
        assertEquals(1, gatts().size)
        app.ble.resumeLink(address, WhoopModel.WHOOP4); run()
        assertEquals("the visit released its link", 2, gatts().size)
        assertEquals("no notification service", null, shadowOf(app as Application).nextStartedService)
    }

    @Test fun aVisitRespectsAnExplicitDisconnect() {
        NoopPrefs.setStrapReleasedByUser(app, true)
        setClosed({ StrapSync.visit(app, 48_000L, finishing = false) }) { run(1_000) }
        assertEquals(0, gatts().size)
    }

    private fun alarms() = shadowOf(app.getSystemService(Context.ALARM_SERVICE) as AlarmManager).scheduledAlarms
        .filter { shadowOf(it.operation).savedIntent.component?.className == SyncAlarmReceiver::class.java.name }

    @Test fun startingTheAppOftenDoesNotPushTheNextVisitAway() {
        SyncAlarm.schedule(app, 60_000L)
        val due = NoopPrefs.nextSyncAt(app)
        SyncAlarm.ensure(app)
        assertEquals(due, NoopPrefs.nextSyncAt(app))
        assertEquals(1, alarms().size)
    }

    @Test fun onlyOnOpenHasNoScheduledVisits() {
        SyncAlarm.scheduleNext(app)
        assertEquals(1, alarms().size)
        NoopPrefs.setSyncMode(app, SyncMode.ON_OPEN)
        SyncAlarm.ensure(app)
        assertEquals(0, alarms().size)
    }
}
