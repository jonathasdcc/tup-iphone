package com.noop.analytics

import com.noop.data.GravitySample
import com.noop.data.HrSample

/**
 * Decides whether a stretch [AutoWorkoutDetector] found is worth a question on the home page.
 *
 * That detector only asks for a heart rate 30 above resting. With a resting rate of 55 that is 85: walking
 * around the house or a meal passes. It also joins short readings across the time in between, so three brief
 * ones can look like half an hour. Asking has a cost, so a question needs an effort, measured, with movement.
 */
object WorkoutAsk {

    /** Share of the reserve (resting to maximum) the stretch must hold on average: where moderate exercise begins. */
    const val MIN_RESERVE = 0.40

    /** Share of the stretch's minutes that must have a reading. */
    const val MIN_COVERAGE = 0.70

    /** Share of the stretch's minutes in which the wrist must move. */
    const val MIN_MOVING = 0.50

    /** A stretch that reached this close to now may still be going on, so the question waits. */
    const val SETTLED_AFTER_S = 10 * 60L

    fun worthAsking(
        found: AutoWorkoutDetector.DetectedWorkout,
        hr: List<HrSample>, gravity: List<GravitySample>,
        restingHr: Int?, maxHr: Int, nowSec: Long,
    ): Boolean {
        if (nowSec - found.endSec < SETTLED_AFTER_S) return false
        val span = found.startSec..found.endSec
        val minutes = ((found.endSec - found.startSec) / 60L).coerceAtLeast(1L).toDouble()

        // One value a minute, so a stretch read every second does not outweigh the rest.
        val beats = hr.filter { it.ts in span && it.bpm in 25..230 }
            .groupBy { (it.ts - found.startSec) / 60L }.map { (_, m) -> m.sumOf { it.bpm }.toDouble() / m.size }
        if (beats.size / minutes < MIN_COVERAGE) return false
        val resting = restingHr ?: AutoWorkoutDetector.defaultRestingHR
        if (maxHr <= resting || (beats.average() - resting) / (maxHr - resting) < MIN_RESERVE) return false

        // The heart also rises sitting down: stress, heat, coffee, fever. Without movement there is no question.
        val moving = AutoWorkoutDetector.motionIntensityByTs(gravity.filter { it.ts in span }).entries
            .groupBy { (it.key - found.startSec) / 60L }
            .count { (_, m) -> m.sumOf { it.value } / m.size >= AutoWorkoutDetector.motionConfirmMean }
        return moving / minutes >= MIN_MOVING
    }
}
