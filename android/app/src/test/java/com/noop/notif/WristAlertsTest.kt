package com.noop.notif

import com.noop.notif.WristRules.Force
import com.noop.notif.WristRules.Rhythm
import com.noop.notif.WristRules.TapAction
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WristAlertsTest {
    /** A strap that takes [connectMs] to connect; null = out of reach. */
    private class FakeStrap(private val scope: TestScope, var connectMs: Long?, var up: Boolean = false) : WristAlerts.Strap {
        val buzzes = ArrayList<Pair<Long, Int>>()
        var releases = 0
        var searches = 0
        private var asked: Long? = null
        override var wanted = true
        override val ready: Boolean get() = up || asked.let { a -> a != null && connectMs?.let { scope.currentTime >= a + it } == true }
        override fun reach() { if (asked == null) { asked = scope.currentTime; searches++ } }
        override fun buzz(loops: Int) { check(ready); buzzes += scope.currentTime to loops }
        override fun release() { releases++; asked = null }
        override fun log(text: String) {}
    }

    private fun ring(declined: () -> Unit = {}, tap: TapAction = TapAction.DECLINE, still: () -> Boolean = { true }) =
        WristAlerts.Ring(Rhythm.NORMAL, Force.MEDIUM, tap, { declined(); true }, still)

    private fun TestScope.alerts(s: FakeStrap) = WristAlerts(s, this) { currentTime + 1_000_000 }

    @Test fun aMessageIsOneBuzzAndTheStrapIsLetGo() = runTest {
        val s = FakeStrap(this, 3_000); val a = alerts(s)
        a.message(1, Force.LIGHT)
        advanceTimeBy(10_000)
        assertEquals(1, s.buzzes.size)
        assertEquals(1, s.buzzes[0].second)
        assertEquals(1, s.releases)
        assertFalse(a.busy)
    }

    @Test fun aCallBuzzesInGroupsUntilItIsAnswered() = runTest {
        val s = FakeStrap(this, 2_000); val a = alerts(s)
        a.ring("phone", ring())
        advanceTimeBy(14_000)
        val gaps = s.buzzes.zipWithNext { x, y -> y.first - x.first }
        assertTrue("separate buzzes $gaps", gaps.all { it >= 1_000 })
        assertTrue("with pauses $gaps", gaps.any { it >= 3_000 })
        val before = s.buzzes.size
        a.ended("phone")
        advanceTimeBy(5_000)
        assertEquals(before, s.buzzes.size)
        assertEquals(1, s.releases)
    }

    @Test fun twoTapsInThePauseDeclineAndStop() = runTest {
        var declined = 0
        val s = FakeStrap(this, null, up = true); val a = alerts(s)
        a.ring("phone", ring({ declined++ }))
        advanceTimeBy(100)
        assertTrue(a.tapped()); assertEquals("the motor's own shaking", 0, declined)
        advanceTimeBy(4_000)
        assertTrue(a.tapped()); assertEquals(1, declined)
        val n = s.buzzes.size
        a.ring("phone", ring({ declined++ }))   // the phone repeats that it rings
        advanceTimeBy(10_000)
        assertEquals(n, s.buzzes.size)
        assertFalse("nothing rings: the taps belong to the workout", a.tapped())
        a.ended("phone"); a.ring("phone", ring()); advanceTimeBy(1_000)
        assertTrue("the next call buzzes", s.buzzes.size > n)
        a.stopAll(); advanceTimeBy(5_000)
    }

    @Test fun aCallWhoseEndGotLostStops() = runTest {
        val s = FakeStrap(this, 1_000); val a = alerts(s)
        a.ring("whatsapp", ring())
        advanceTimeBy(90_000)
        assertFalse(a.busy)
        assertTrue(s.buzzes.last().first < 66_000)
        var still = true
        a.ring("phone", ring(still = { still })); advanceTimeBy(3_000); still = false; advanceTimeBy(8_000)
        assertFalse(a.busy)
    }

    @Test fun aStrapThatIsAwayIsNotSearchedAgainAndAgain() = runTest {
        val s = FakeStrap(this, null); val a = alerts(s)
        repeat(6) { a.message(1, Force.LIGHT); advanceTimeBy(40_000) }
        assertEquals(2, s.searches)
        assertTrue(s.buzzes.isEmpty())
        a.ring("phone", ring()); runCurrent()
        assertEquals("a call always tries", 3, s.searches)
        a.stopAll(); advanceTimeBy(5_000)
    }

    private fun note(app: String = "com.whatsapp", category: String? = "msg", at: Long = 1, key: String = "k", ongoing: Boolean = false, summary: Boolean = false, full: Boolean = false, buttons: Int = 0, type: Int? = null, auto: Boolean = false) =
        WristRules.Note(app, key, category, at, ongoing, false, summary, auto, full, buttons, type)

    @Test fun tellsARingingCallFromEverythingElse() {
        assertTrue(WristRules.ringing(note(category = "call", ongoing = true, full = true)))
        assertTrue(WristRules.ringing(note(category = "call", ongoing = true, buttons = 2)))
        assertTrue(WristRules.ringing(note(category = "call", type = 1)))
        assertFalse("in progress", WristRules.ringing(note(category = "call", full = true, type = 2)))
        assertFalse("calling someone", WristRules.ringing(note(category = "call", ongoing = true, buttons = 1)))
        assertFalse("missed", WristRules.ringing(note(category = "call", buttons = 2, auto = true)))
        assertFalse(WristRules.ringing(note()))
    }

    @Test fun oneBuzzForOneMessageAndForABurst() {
        val g = WristRules.MessageGate()
        assertTrue(WristRules.message(note()))
        assertFalse(WristRules.message(note(summary = true)))
        assertFalse(WristRules.message(note(category = "progress")))
        assertTrue(g.isNew(note(at = 10))); assertFalse(g.isNew(note(at = 10))); assertFalse(g.isNew(note(at = 5))); assertTrue(g.isNew(note(at = 11)))
        assertTrue(g.mayBuzz(0)); assertFalse(g.mayBuzz(20_000)); assertTrue(g.mayBuzz(31_000))
    }

    @Test fun findsAWatchByWhatItIs() {
        assertTrue(WatchFinder.looksLikeWatch("Galaxy Watch6 (7F2A)", null))
        assertTrue(WatchFinder.looksLikeWatch("X", android.bluetooth.BluetoothClass.Device.WEARABLE_WRIST_WATCH))
        assertFalse(WatchFinder.looksLikeWatch("Galaxy Buds2", null))
        assertFalse(WatchFinder.looksLikeWatch(null, null))
    }
}
