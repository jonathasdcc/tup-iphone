package com.noop.widget

import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.sin

/** An ordinary day seen at 15:40, for the widget tests and the pictures in the widget list. */
internal object WidgetSamples {
    val day: LocalDate = LocalDate.of(2026, 12, 22)
    private val start = day.atStartOfDay(ZoneId.systemDefault()).toEpochSecond()
    val now = start + 15 * 3600 + 40 * 60

    fun full(): WidgetDay {
        val bed = start - 20 * 60L
        val wake = start + 7 * 3600 + 5 * 60
        val plan = listOf(2 to 20, 3 to 48, 2 to 35, 1 to 18, 2 to 40, 3 to 30, 0 to 6, 2 to 45, 1 to 32, 2 to 38, 0 to 5, 1 to 40, 2 to 50, 1 to 28, 0 to 10)
        var at = bed
        val stages = plan.map { (kind, min) -> WidgetDay.Stage(at, at + min * 60, kind).also { at = it.end } }
        val curve = (0..186).map { i ->
            val sec = start + i * 300L
            val h = i / 12.0
            WidgetDay.Point(sec, Math.round((if (h < 7) 54 + 4 * sin(h * 2) else if (h in 9.0..9.8) 140 + 20 * sin((h - 9) * 4) else 76 + 8 * sin(h * 2.1) + 3 * sin(h * 9)) * 100) / 100.0)
        }
        val recovery = listOf(61, 48, 72, 55, 30, 66, 78)
        val effort = listOf(9.8, 14.2, 7.1, 12.6, 16.3, 5.4, 11.4)
        return WidgetDay(
            day, recovery = 78, sleep = 82, effort = 11.4, effortGoal = 14.0, asleepMin = 424, needMin = 470, bed = bed, wake = wake, stages = stages,
            heart = curve, heartNow = 72, heartAt = now - 6 * 60, heartMin = 49, heartMax = 162,
            stress = 1.2, stressCurve = (14..62).map { WidgetDay.Point(start + it * 900L, Math.round((1.2 + .9 * sin(it * .35)) * 100) / 100.0) },
            energy = 58, energyWake = 84, energyCurve = (28..62).map { WidgetDay.Point(start + it * 900L, Math.round((84.0 - (it - 28) * .76) * 100) / 100.0) },
            steps = 6240, battery = 64, batteryDays = 3, lastSeen = now - 6 * 60,
            workout = WidgetDay.Workout(start + 9 * 3600, start + 9 * 3600 + 48 * 60, "Corrida", 8.2),
            week = (0..6).map { WidgetDay.Bar(day.minusDays(6L - it), recovery[it], effort[it], 400 + it * 8, listOf(8120, 10450, 5300, 9020, 7440, 11800, 6240)[it]) },
        )
    }

    /** The second night is still to come. */
    fun first() = WidgetDay(day, nights = 2, effort = 3.1, heart = full().heart.takeLast(40), heartNow = 88, heartAt = now - 3 * 3600, heartMin = 61, heartMax = 120, steps = 1200, battery = 22, lastSeen = now - 3 * 3600)

    fun empty() = WidgetDay(day, nights = 0)
}
