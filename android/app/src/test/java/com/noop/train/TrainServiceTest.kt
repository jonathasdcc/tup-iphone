package com.noop.train

import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.view.View
import android.widget.Chronometer
import android.widget.FrameLayout
import android.widget.TextView
import com.noop.NoopApplication
import com.noop.R
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The notification of a workout, and what a double tap does to it with no screen open. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = NoopApplication::class)
class TrainServiceTest {
    private val app = RuntimeEnvironment.getApplication() as NoopApplication
    private val hub get() = app.training

    private fun ready() = runBlocking { Exercises.load(app); hub.store.load() }
    private fun shown(): Notification? = shadowOf(app.getSystemService(NotificationManager::class.java)).getNotification(4203)

    @Suppress("DEPRECATION")
    private fun Notification.view(): View = contentView.apply(app, FrameLayout(app))
    private fun Notification.press(at: Int) = actions[at].actionIntent.let { shadowOf(it).savedIntent }

    @Test fun aWorkoutRunsFromTheStrapAndTheNotification() {
        ready()
        hub.start(Plan("", "Push", listOf(PlanItem("bench-press", 2, 8, 12, 90))))
        assertTrue(app.linkKeeper.held)
        val service = Robolectric.buildService(TrainService::class.java, Intent()).create().startCommand(0, 1)
        val first = shown()!!.view()
        assertEquals(Exercises.name("bench-press"), first.findViewById<TextView>(R.id.train_title).text.toString())
        assertFalse(first.findViewById<Chronometer>(R.id.train_clock).isCountDown)

        app.ble.onDoubleTap!!.invoke()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(Phase.REST, hub.session.value!!.phase)
        assertTrue(shown()!!.view().findViewById<Chronometer>(R.id.train_clock).isCountDown)
        // The same double tap reported twice is one set.
        app.ble.onDoubleTap!!.invoke()
        assertEquals(1, hub.session.value!!.setsDone)

        service.withIntent(shown()!!.press(0)).startCommand(0, 2)
        assertEquals(Phase.SET, hub.session.value!!.phase)
        // Closed by Android in the middle: the saved copy brings it back.
        assertEquals(hub.session.value, Session.fromJson(app.getSharedPreferences("tup_train", 0).getString("session", null)))

        hub.discard()
        assertFalse(app.linkKeeper.held)
        assertNull(app.ble.onDoubleTap)
        service.destroy()
    }

    @Test fun plansDaysAndWorkoutsAreKept() = runBlocking {
        ready()
        val plan = Plan("a", "Legs", listOf(PlanItem("bench-press", 3, 8, 12, 90), PlanItem("plank", 2, 20, 40, 60)))
        val day = LocalDate.of(2026, 12, 23)
        hub.store.savePlans(listOf(plan))
        hub.store.markWeekday(day, DayMark.Workout("a"))
        hub.store.markDay(day.plusDays(7), DayMark.Rest)
        hub.store.saveWorkout(DoneWorkout("w", "a", "Legs", 1_766_000_000, 1_766_003_000, listOf(DoneSet("bench-press", 1, 42.5, 9, 1_766_000_000, 1_766_000_040, 80))), "Strength", Exercises.catalog)
        val before = hub.store.data.value
        val again = TrainStore(com.noop.data.WhoopDatabase.get(app).liftDao()).also { it.load() }.data.value
        assertEquals(before, again)
        assertEquals("a", again.planFor(day)?.id)
        assertEquals(DayMark.Rest, again.mark(day.plusDays(7)))
        hub.store.deletePlan("a")
        assertEquals(DayMark.Train, hub.store.data.value.mark(day))
        assertEquals(1, hub.store.data.value.workouts.size)
    }
}
