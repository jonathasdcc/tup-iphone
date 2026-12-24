package com.noop.ui

import android.Manifest
import android.app.Application
import android.os.Looper
import com.noop.NoopApplication
import com.noop.R
import com.noop.analytics.RouteMath.LatLng
import com.noop.analytics.WorkoutSport
import com.noop.location.GpsSession
import com.noop.location.RouteService
import com.noop.location.StillWatch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** A workout must survive Android ending it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = NoopApplication::class)
class WorkoutSurvivesTest {
    private val app = RuntimeEnvironment.getApplication() as NoopApplication
    private fun run(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @After fun end() { GpsSession.stop() }

    @Test fun aGpsWorkoutComesBackWithItsRoute() {
        val vm = AppViewModel(app); run(100)
        vm.startWorkout(WorkoutSport.all.first { it.isDistanceSport }, gpsEnabled = true); run(100)
        GpsSession.append(LatLng(-23.55, -46.63)); GpsSession.append(LatLng(-23.56, -46.63)); run(100)
        val before = vm.activeWorkout.value!!
        GpsSession.stop()   // the process is gone, and the route in memory with it

        val again = AppViewModel(app); run(100)
        val back = again.activeWorkout.value!!
        assertTrue(back.gpsEnabled)
        assertEquals(before.startMs, back.startMs)
        assertEquals(before.distanceM, back.distanceM, 5.0)
        assertTrue("and it goes on recording", GpsSession.state.value.active)
        again.discardWorkout()
    }

    private fun service() = shadowOf(app as Application).nextStartedService?.component?.className

    @Test fun onlyAWorkoutWithGpsShowsItsNoticeAndTheNoticeLeavesWithIt() {
        shadowOf(app as Application).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val vm = AppViewModel(app); run(100)
        vm.startWorkout(WorkoutSport.all.first { it.isDistanceSport }, gpsEnabled = false); run(100)
        assertNull("no GPS, no notice", service())
        vm.discardWorkout()
        vm.startWorkout(WorkoutSport.all.first { it.isDistanceSport }, gpsEnabled = true); run(100)
        assertEquals(RouteService::class.java.name, service())
        val running = Robolectric.buildService(RouteService::class.java).create().startCommand(0, 1)
        val shown = shadowOf(running.get()).lastForegroundNotification
        assertEquals(app.getString(R.string.tuup_route_title), shown.extras.getString("android.title"))
        assertFalse(shadowOf(running.get()).isStoppedBySelf)
        vm.discardWorkout(); run(100)
        assertTrue(shadowOf(running.get()).isStoppedBySelf)
        assertTrue(shadowOf(running.get()).isForegroundStopped)
    }

    @Test fun aRouteForgottenInOnePlaceLetsGoButAMovingOneDoesNot() {
        val hour = StillWatch.STILL_MS; val step = 5 * 60_000L
        val parked = StillWatch(0)
        assertFalse((0 until 12).any { parked.forgotten(LatLng(-23.55 + it % 2 * 0.0003, -46.63), it * step) })
        assertTrue(parked.forgotten(LatLng(-23.55, -46.63), hour + step))
        val moving = StillWatch(0)
        assertFalse((0 until 60).any { moving.forgotten(LatLng(-23.55 + it * 0.002, -46.63), it * step) })
        assertTrue("no signal at all", StillWatch(0).forgotten(null, hour))
    }

    @Test fun aWorkoutWithTheAppClosedIsKeptAndWaitsForTheHistory() {
        NoopPrefs.setHistoryHasHeartRate(app, true)
        val startMs = System.currentTimeMillis() - 40 * 60_000L
        ActiveWorkoutStore.from(app).save(
            ActiveWorkoutPersistence.Snapshot(startMs, "Running", "my-whoop", emptyList(), 0, 0, 0.0),
        )
        val vm = AppViewModel(app); run(100)
        vm.endWorkout(); run(500)
        assertNotNull("not thrown away for having no live reading", vm.lastWorkout.value)
        assertEquals(setOf(startMs / 1000), NoopPrefs.workoutsAwaitingHistory(app))
    }
}
