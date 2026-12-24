package com.noop.analytics

import com.noop.data.GravitySample
import com.noop.data.HrSample
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** The start of the sleep: after lying down, and not after a silence in the recording. */
class SleepOnsetTest {
    private val midnight = 1_749_513_600L
    private fun at(h: Int, m: Int) = midnight + h * 3_600L + m * 60L
    private val down = at(0, 55)
    private val asleep = at(1, 17)
    private val up = at(6, 1)

    /** Up and about until [down], then still but fidgeting until [asleep], then asleep until [up]. */
    private fun gravity(silent: (Long) -> Boolean = { false }): List<GravitySample> {
        val r = Random(3)
        var turn = asleep + 25 * 60
        var angle = 0.3
        return (at(-3, 0) until at(9, 0)).map { t ->
            val inSleep = t in asleep until up
            if (inSleep && t == turn) { angle += 0.9; turn += 30 * 60 }
            val noise = when {
                inSleep -> 0.002
                t in down until asleep -> if (r.nextDouble() < 0.30) 0.05 else 0.002
                else -> 0.12
            }
            fun n() = r.nextDouble(-noise, noise)
            GravitySample("t", t, sin(angle) + n(), n(), cos(angle) + n())
        }.filter { !silent(it.ts) }
    }

    private fun pulse(silent: (Long) -> Boolean = { false }): List<HrSample> {
        val r = Random(4)
        return (at(-3, 0) until at(9, 0)).filter { !silent(it) }.map { t ->
            HrSample("t", t, (if (t in asleep until up) 54 else if (t in down until asleep) 64 else 80) + r.nextInt(-2, 3))
        }
    }

    private fun night(silent: (Long) -> Boolean = { false }) = SleepStager.detectSleep(
        hr = pulse(silent), rr = emptyList(), resp = emptyList(), gravity = gravity(silent), useSleepStagerV2 = true,
    ).single()

    private fun assertAt(expected: Long, actual: Long, minutes: Int) =
        assertEquals((expected - midnight) / 60.0, (actual - midnight) / 60.0, minutes.toDouble())

    @Test fun lyingStillAwakeIsNotSleepYet() {
        assertAt(asleep, SleepOnset.find(down, up, gravity(), pulse(), 0), 5)
        assertAt(asleep, night().start, 5)
        assertAt(up, night().end, 10)
    }

    @Test fun aStartAlreadyAsleepStays() =
        assertAt(asleep + 3_600, SleepOnset.find(asleep + 3_600, up, gravity(), pulse(), 0), 1)

    @Test fun withoutAPulseTheMovementDecides() =
        assertAt(asleep, SleepOnset.find(down, up, gravity(), emptyList(), 0), 5)

    @Test fun withoutAnyReadingNothingMoves() =
        assertEquals(down, SleepOnset.find(down, up, emptyList(), emptyList(), 0))

    @Test fun whatMustBeKeptIsKept() =
        assertEquals(down, SleepOnset.find(down, down + 600, gravity(), pulse(), 600))

    /** The night of an hour without data half an hour after falling asleep: it began only at 2:45. */
    @Test fun aSilenceEarlyInTheNightDoesNotMoveItsStart() {
        val s = night { it in at(1, 48) until at(2, 45) }
        assertAt(asleep, s.start, 6)
        assertAt(up, s.end, 10)
    }

    @Test fun shortVisitsAllNightStillFindTheStart() {
        val s = night { (it - midnight).mod(900L) > 210 }
        assertAt(asleep, s.start, 16)
        assertAt(up, s.end, 16)
    }

    @Test fun walkingAboutBeforeTheNightIsNotJoinedToIt() {
        val run = { a: Long, b: Long -> SleepStager.Period("sleep", a, b) }
        val runs = listOf(run(at(0, 0), at(0, 30)), run(at(1, 30), up))
        val dense = (at(0, 0) until up step 10).map { GravitySample("t", it, 0.0, 0.0, 1.0) }
        assertEquals(runs, NightWear.joinAcrossSilence(runs, dense, emptyList(), 0) { true })
        val holed = dense.filter { it.ts !in at(0, 30) until at(1, 30) }
        assertEquals(listOf(run(at(0, 0), up)), NightWear.joinAcrossSilence(runs, holed, emptyList(), 0) { true })
        assertEquals("strap taken off", runs, NightWear.joinAcrossSilence(runs, holed, listOf(at(0, 40) to at(1, 0)), 0) { true })
        assertEquals("pulse of someone awake", runs, NightWear.joinAcrossSilence(runs, holed, emptyList(), 0) { false })
    }

    @Test fun timesSetByHandAreAsleepAtBothEnds() {
        val seg = { a: Long, b: Long, s: String -> StageSegment(a, b, s) }
        val raw = listOf(seg(0, 600, "wake"), seg(600, 3_000, "deep"), seg(3_000, 3_300, "wake"), seg(3_300, 6_000, "rem"), seg(6_000, 6_600, "wake"))
        assertEquals(listOf("light", "deep", "wake", "rem", "light"), SleepStageHealer.asleepAtEnds(raw).map { it.stage })
        assertEquals("wake", SleepStageHealer.asleepAtEnds(raw, openStart = false).first().stage)
        assertEquals("wake", SleepStageHealer.asleepAtEnds(raw, openEnd = false).last().stage)
    }
}
