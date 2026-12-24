package com.noop.widget

import android.content.Context
import com.noop.ui.logicalDayNow
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * Everything the home-screen widgets show, already on the scale it is shown in. Kept on disk, so a widget
 * draws at once after a restart without touching the database or the strap. A null is "not known yet" and
 * each widget says so in its own words; no figure is ever made up.
 */
internal data class WidgetDay(
    val day: LocalDate,
    val recovery: Int? = null,
    val sleep: Int? = null,
    /** Recovery comes from an earlier night because the last one is not scored yet: drawn faded. */
    val carried: Boolean = false,
    /** Nights already counted towards the first Recovery, while it is still being learned. */
    val nights: Int? = null,
    val effort: Double? = null,
    val effortMax: Double = 21.0,
    val effortGoal: Double? = null,
    val asleepMin: Int? = null,
    val needMin: Int? = null,
    val bed: Long? = null,
    val wake: Long? = null,
    val stages: List<Stage> = emptyList(),
    val heart: List<Point> = emptyList(),
    val heartNow: Int? = null,
    val heartAt: Long = 0,
    val heartMin: Int? = null,
    val heartMax: Int? = null,
    val stress: Double? = null,
    val stressCurve: List<Point> = emptyList(),
    /** The silences of [stressCurve], filled in between its points. Drawn in another color. */
    val stressEstimate: List<Point> = emptyList(),
    val energy: Int? = null,
    val energyWake: Int? = null,
    val energyCurve: List<Point> = emptyList(),
    val steps: Int? = null,
    val battery: Int? = null,
    val batteryDays: Int? = null,
    /** The newest thing the strap told us, in epoch seconds. */
    val lastSeen: Long = 0,
    val workout: Workout? = null,
    val week: List<Bar> = emptyList(),
) {
    /** [start] and [end] in epoch seconds; [kind] 0 awake, 1 REM, 2 light, 3 deep. */
    data class Stage(val start: Long, val end: Long, val kind: Int)
    data class Point(val sec: Long, val value: Double)
    data class Workout(val start: Long, val end: Long, val name: String, val effort: Double?)
    data class Bar(val day: LocalDate, val recovery: Int?, val effort: Double?, val asleepMin: Int?, val steps: Int?)

    fun stageMinutes(kind: Int): Int = (stages.filter { it.kind == kind }.sumOf { it.end - it.start } / 60).toInt()

    /** What is still true once the day has turned: the week and the strap, not yesterday's effort or heart. */
    fun on(today: LocalDate): WidgetDay {
        if (day == today) return this
        val known = week.associateBy { it.day }
        return WidgetDay(
            today, recovery = recovery, sleep = null, carried = recovery != null, nights = nights, effortMax = effortMax,
            battery = battery, batteryDays = batteryDays, lastSeen = lastSeen,
            week = (6L downTo 0L).map { back -> today.minusDays(back).let { known[it] ?: Bar(it, null, null, null, null) } },
        )
    }

    fun encode(): String = JSONObject().apply {
        put("day", day.toString())
        putOpt("recovery", recovery); putOpt("sleep", sleep); put("carried", carried); putOpt("nights", nights)
        putOpt("effort", effort); put("effortMax", effortMax); putOpt("effortGoal", effortGoal)
        putOpt("asleepMin", asleepMin); putOpt("needMin", needMin); putOpt("bed", bed); putOpt("wake", wake)
        put("stages", JSONArray(stages.flatMap { listOf(it.start, it.end, it.kind) }))
        put("heart", points(heart)); putOpt("heartNow", heartNow); put("heartAt", heartAt); putOpt("heartMin", heartMin); putOpt("heartMax", heartMax)
        putOpt("stress", stress); put("stressCurve", points(stressCurve)); put("stressEstimate", points(stressEstimate))
        putOpt("energy", energy); putOpt("energyWake", energyWake); put("energyCurve", points(energyCurve))
        putOpt("steps", steps); putOpt("battery", battery); putOpt("batteryDays", batteryDays); put("lastSeen", lastSeen)
        workout?.let { put("workout", JSONObject().put("start", it.start).put("end", it.end).put("name", it.name).putOpt("effort", it.effort)) }
        put("week", JSONArray(week.map { b ->
            JSONObject().put("day", b.day.toString()).putOpt("recovery", b.recovery).putOpt("effort", b.effort).putOpt("asleepMin", b.asleepMin).putOpt("steps", b.steps)
        }))
    }.toString()

    companion object {
        private fun points(p: List<Point>) = JSONArray(p.flatMap { listOf<Any>(it.sec, Math.round(it.value * 100) / 100.0) })

        /** Null for anything this version cannot read, which the caller treats as "nothing yet". */
        fun decode(text: String?): WidgetDay? = runCatching {
            val o = JSONObject(text ?: return null)
            fun JSONObject.int(k: String) = if (has(k)) getInt(k) else null
            fun JSONObject.num(k: String) = if (has(k)) getDouble(k) else null
            fun JSONObject.sec(k: String) = if (has(k)) getLong(k) else null
            fun pts(k: String) = o.getJSONArray(k).let { a -> (0 until a.length() step 2).map { Point(a.getLong(it), a.getDouble(it + 1)) } }
            WidgetDay(
                LocalDate.parse(o.getString("day")), o.int("recovery"), o.int("sleep"), o.getBoolean("carried"), o.int("nights"),
                o.num("effort"), o.getDouble("effortMax"), o.num("effortGoal"),
                o.int("asleepMin"), o.int("needMin"), o.sec("bed"), o.sec("wake"),
                o.getJSONArray("stages").let { a -> (0 until a.length() step 3).map { Stage(a.getLong(it), a.getLong(it + 1), a.getInt(it + 2)) } },
                pts("heart"), o.int("heartNow"), o.getLong("heartAt"), o.int("heartMin"), o.int("heartMax"),
                o.num("stress"), pts("stressCurve"), if (o.has("stressEstimate")) pts("stressEstimate") else emptyList(), o.int("energy"), o.int("energyWake"), pts("energyCurve"),
                o.int("steps"), o.int("battery"), o.int("batteryDays"), o.getLong("lastSeen"),
                o.optJSONObject("workout")?.let { Workout(it.getLong("start"), it.getLong("end"), it.getString("name"), it.num("effort")) },
                o.getJSONArray("week").let { a -> (0 until a.length()).map { i ->
                    a.getJSONObject(i).let { Bar(LocalDate.parse(it.getString("day")), it.int("recovery"), it.num("effort"), it.int("asleepMin"), it.int("steps")) }
                } },
            )
        }.getOrNull()

        private const val FILE = "tup_widgets"
        private const val KEY = "day"

        fun load(context: Context, today: LocalDate = logicalDayNow()): WidgetDay =
            (decode(context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, null)) ?: WidgetDay(today)).on(today)

        fun save(context: Context, day: WidgetDay) =
            context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY, day.encode()).apply()
    }
}
