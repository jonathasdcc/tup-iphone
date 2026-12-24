package com.noop.train

import androidx.annotation.StringRes
import com.noop.R
import kotlin.math.roundToInt

/** One exercise inside a workout. For timed exercises [low] and [high] are seconds. */
data class PlanItem(
    val exercise: String,
    val sets: Int,
    val low: Int,
    val high: Int,
    val rest: Int,
)

data class Plan(val id: String, val name: String, val items: List<PlanItem>, val updatedAt: Long = 0L)

enum class Goal(@StringRes val label: Int) {
    MUSCLE(R.string.tuup_gym_goal_muscle), STRENGTH(R.string.tuup_gym_goal_strength),
    LEAN(R.string.tuup_gym_goal_lean), CALISTHENICS(R.string.tuup_gym_goal_calis),
}

enum class Focus(@StringRes val label: Int) {
    CHEST(R.string.tuup_gym_g_chest), BACK(R.string.tuup_gym_g_back), SHOULDERS(R.string.tuup_gym_g_shoulders),
    ARMS(R.string.tuup_gym_focus_arms), LEGS(R.string.tuup_gym_focus_legs), GLUTES(R.string.tuup_gym_g_glutes),
    ABS(R.string.tuup_gym_g_abs),
}

enum class Pain(val code: Char, @StringRes val label: Int) {
    KNEE('J', R.string.tuup_gym_pain_knee), SHOULDER('O', R.string.tuup_gym_pain_shoulder), LOWER_BACK('L', R.string.tuup_gym_pain_back),
}

/** The answers to the questions. Levels go from 1 to 3. */
data class Answers(
    val goal: Goal? = null,
    val place: Place? = null,
    val level: Int? = null,
    val pushUps: Int? = null,
    val pullUps: Int? = null,
    /** The days chosen for training, Monday = 0. */
    val weekdays: List<Int>? = null,
    val minutes: Int? = null,
    val focus: List<Focus>? = null,
    val pain: List<Pain>? = null,
)

enum class Question(@StringRes val title: Int, @StringRes val hint: Int? = null) {
    GOAL(R.string.tuup_gym_q_goal),
    PLACE(R.string.tuup_gym_q_place),
    PUSH_UPS(R.string.tuup_gym_q_push),
    PULL_UPS(R.string.tuup_gym_q_pull),
    LEVEL(R.string.tuup_gym_q_level),
    DAYS(R.string.tuup_gym_q_days, R.string.tuup_gym_q_days_hint),
    MINUTES(R.string.tuup_gym_q_minutes),
    FOCUS(R.string.tuup_gym_q_focus, R.string.tuup_gym_q_focus_hint),
    PAIN(R.string.tuup_gym_q_pain, R.string.tuup_gym_q_pain_hint),
}

/** A day of a made plan. [options] is how many exercises fit each slot, so the swap button knows when to hide. */
data class MadeDay(@StringRes val title: Int, val suffix: String, val weekday: Int, val items: List<MadeItem>, val minutes: Int)
data class MadeItem(val slot: String, val item: PlanItem, val options: Int)
data class MadePlan(
    val days: List<MadeDay>,
    val removedForPain: Int,
    /** The whole body on two days in a row, which leaves no time to recover. */
    val needsGap: Boolean = false,
)

/**
 * Turns the answers into a week of training. Plain rules, no AI: a split for the number of days, each day a list
 * of movement patterns, each pattern filled with the hardest exercise the person can do where they train.
 */
object PlanMaker {
    const val SETUP_SECONDS = 300
    const val CHANGE_SECONDS = 60

    fun questions(a: Answers): List<Question> = buildList {
        add(Question.GOAL)
        add(Question.PLACE)
        if (a.place == Place.BAR || a.place == Place.FLOOR) {
            add(Question.PUSH_UPS)
            if (a.place == Place.BAR) add(Question.PULL_UPS)
        } else {
            add(Question.LEVEL)
        }
        add(Question.DAYS)
        add(Question.MINUTES)
        add(Question.FOCUS)
        add(Question.PAIN)
    }

    /** The places offered: someone who chose calisthenics is only asked whether there is a bar. */
    fun places(goal: Goal?): List<Place> =
        if (goal == Goal.CALISTHENICS) listOf(Place.BAR, Place.FLOOR) else Place.entries

    fun complete(a: Answers): Boolean = a.goal != null && a.place != null && a.weekdays?.size in DAYS && a.minutes != null &&
        when (a.place) {
            Place.BAR -> a.pushUps != null && a.pullUps != null
            Place.FLOOR -> a.pushUps != null
            else -> a.level != null
        }

    private class Shape(@StringRes val title: Int, val letter: String, patterns: String) {
        val patterns: List<String> = patterns.split(' ')
    }

    private val SHAPES = mapOf(
        'A' to Shape(R.string.tuup_gym_day_full, "A", "QUADRI PEITO COSTASH POSTI OMBROL CORE BICEPS TRICEPS PANT"),
        'B' to Shape(R.string.tuup_gym_day_full, "B", "POST COSTASV OMBROV PERNAU PEITOI CORE PANT BICEPS TRICEPS"),
        'C' to Shape(R.string.tuup_gym_day_full, "C", "QUADRI COSTASH PEITOI GLUTEO OMBROP TRICEPS BICEPS CORE PANT"),
        'S' to Shape(R.string.tuup_gym_day_upper, "A", "PEITO COSTASH OMBROV COSTASV TRICEPS BICEPS OMBROL PEITOS"),
        'T' to Shape(R.string.tuup_gym_day_upper, "B", "COSTASV PEITOI COSTASH OMBROL BICEPS TRICEPS OMBROP PEITOS"),
        'I' to Shape(R.string.tuup_gym_day_legs, "A", "QUADRI POST PERNAU POSTI PANT CORE JOELHO"),
        'J' to Shape(R.string.tuup_gym_day_legs, "B", "GLUTEO QUADRI POSTI PANT JOELHO CORE PERNAU"),
        'E' to Shape(R.string.tuup_gym_day_push, "", "PEITO OMBROV PEITOI OMBROL TRICEPS PEITOS TRICEPS"),
        'X' to Shape(R.string.tuup_gym_day_pull, "", "COSTASV COSTASH BICEPS OMBROP COSTASH BICEPS CORE"),
        'P' to Shape(R.string.tuup_gym_day_legs, "", "QUADRI POST PERNAU POSTI PANT CORE JOELHO"),
    )
    private val SPLITS = mapOf(2 to "AB", 3 to "ABC", 4 to "SITJ", 5 to "SIEXP", 6 to "EXPEXP")
    /** How many training days a week the splits cover. */
    val DAYS = 2..6

    /** What to try when nothing fits a pattern where the person trains. */
    private val INSTEAD = mapOf(
        "OMBROV" to "PEITOI", "COSTASV" to "COSTASH", "COSTASH" to "COSTASV", "GLUTEO" to "POSTI", "POSTI" to "GLUTEO",
        "POST" to "GLUTEO", "JOELHO" to "PERNAU", "PERNAU" to "GLUTEO", "PEITOS" to "PEITOI", "PEITOI" to "PEITO",
        "OMBROL" to "OMBROV", "OMBROP" to "COSTASH", "TRICEPS" to "PEITO", "QUADRI" to "PERNAU",
    )
    private val PULLS = setOf("COSTASH", "COSTASV", "BICEPS")
    private val MAIN = setOf("PEITO", "PEITOI", "OMBROV", "COSTASH", "COSTASV", "QUADRI", "POST", "GLUTEO")
    private val PUSH_DAY = setOf("PEITO", "PEITOI", "PEITOS", "OMBROV", "OMBROL", "TRICEPS")
    private val PULL_DAY = setOf("COSTASH", "COSTASV", "BICEPS", "OMBROP")
    private val EXTRA_UPPER = mapOf(
        Focus.CHEST to listOf("PEITOS"), Focus.BACK to listOf("COSTASH"), Focus.SHOULDERS to listOf("OMBROL"),
        Focus.ARMS to listOf("BICEPS", "TRICEPS"), Focus.ABS to listOf("CORE"),
    )
    private val EXTRA_LOWER = mapOf(
        Focus.LEGS to listOf("QUADRI", "PERNAU"), Focus.GLUTES to listOf("GLUTEO"), Focus.ABS to listOf("CORE"),
    )

    /** @param swaps how many times the person asked for another exercise in a slot. */
    fun make(picked: List<Exercise>, a: Answers, swaps: Map<String, Int> = emptyMap()): MadePlan {
        val place = requireNotNull(a.place)
        val goal = requireNotNull(a.goal)
        val weekdays = requireNotNull(a.weekdays).sorted()
        val dayCount = weekdays.size
        val budget = requireNotNull(a.minutes)
        val pain = a.pain.orEmpty()
        val noGym = place == Place.BAR || place == Place.FLOOR
        val used = HashMap<String, Int>()

        fun levelFor(pattern: String): Int = when {
            !noGym -> a.level ?: 1
            place == Place.BAR && pattern in PULLS -> a.pullUps ?: 1
            else -> a.pushUps ?: 1
        }
        fun hurts(e: Exercise) = pain.any { it.code !in e.safeFor }
        fun candidates(pattern: String): List<Exercise> = picked
            .filter { it.pattern == pattern && place.code in it.places && it.level <= levelFor(pattern) && !hurts(it) }
            .sortedWith(
                compareBy<Exercise> { if (place == Place.DUMBBELLS && Place.FLOOR.code in it.places) 1 else 0 }
                    .thenByDescending { it.level },
            )

        // With few exercises to choose from, repeating the whole body is worth more than splitting it.
        val split = if (place == Place.FLOOR || (noGym && Pain.SHOULDER in pain)) "ABCABC".take(dayCount) else SPLITS.getValue(dayCount)
        val days = split.mapIndexed { dayIndex, code ->
            val extras = extrasFor(code, a.focus.orEmpty())
            val patterns = SHAPES.getValue(code).patterns.toMutableList()
            for (p in extras) {
                val at = patterns.indexOf(p)
                if (at > 2) patterns.removeAt(at)
                if (at < 0 || at > 2) patterns.add(2, p)
            }
            val items = ArrayList<MadeItem>()
            var seconds = SETUP_SECONDS
            patterns.forEachIndexed { j, wanted ->
                fun today(e: Exercise) = items.any { it.item.exercise == e.id }
                var pattern = wanted
                var list = candidates(pattern)
                var tries = 0
                while (tries++ < 4 && list.all(::today)) {
                    pattern = INSTEAD[pattern] ?: break
                    list = candidates(pattern)
                }
                list = list.filterNot(::today).sortedBy { used[it.id] ?: 0 }
                if (list.isEmpty()) return@forEachIndexed
                val slot = "$dayIndex-$j"
                val e = list[(swaps[slot] ?: 0) % list.size]
                val item = dose(e, goal, budget, levelFor(pattern), pattern in MAIN, items.size, wanted in extras)
                val cost = seconds(item, e.timed)
                if (items.size >= 3 && seconds + cost > budget * 60 + 90) return@forEachIndexed
                if (budget == 75 && items.size >= 8) return@forEachIndexed
                seconds += cost
                used[e.id] = (used[e.id] ?: 0) + 1
                items += MadeItem(slot, item, list.size)
            }
            val shape = SHAPES.getValue(code)
            // Two rounds of the same three days, or two of the same whole-body day, need telling apart.
            val letter = shape.letter.ifEmpty { if (dayCount == 6) (if (dayIndex < 3) "A" else "B") else "" }
            val round = if (split.count { it == code } > 1 && shape.letter.isNotEmpty()) (if (dayIndex < 3) "1" else "2") else ""
            MadeDay(shape.title, letter + round, weekdays[dayIndex], items, (seconds / 300.0).roundToInt() * 5)
        }
        return MadePlan(days, picked.count { place.code in it.places && hurts(it) }.takeIf { pain.isNotEmpty() } ?: 0, split.all { it in "ABC" } && weekdays.any { (it + 1) % 7 in weekdays })
    }

    private fun extrasFor(code: Char, focus: List<Focus>): List<String> = focus.flatMap { f ->
        val all = EXTRA_UPPER[f].orEmpty() + EXTRA_LOWER[f].orEmpty()
        if (code !in "SIJTPEX") all else all.filter { p ->
            when {
                p == "CORE" -> code in "IJPX"
                code in "IJP" -> p !in PUSH_DAY && p !in PULL_DAY
                code == 'E' -> p in PUSH_DAY
                code == 'X' -> p in PULL_DAY
                else -> p in PUSH_DAY || p in PULL_DAY
            }
        }
    }.distinct()

    private fun dose(e: Exercise, goal: Goal, budget: Int, level: Int, main: Boolean, position: Int, extra: Boolean): PlanItem {
        var low = 8
        var high = 12
        var rest = 90
        var sets = 3
        when (goal) {
            Goal.MUSCLE -> if (!main) { low = 10; high = 15; rest = 60 }
            Goal.STRENGTH -> if (main && position < 3) {
                if (level == 1) { low = 6; high = 8; rest = 150 } else { low = 4; high = 6; rest = 180 }
            }
            Goal.LEAN -> { low = 10; high = 15; rest = 60 }
            Goal.CALISTHENICS -> if (e.level > 1) { low = 5; high = 8; rest = 120 } else { low = 8; high = 15 }
        }
        if (goal != Goal.CALISTHENICS && Place.FLOOR.code in e.places && Place.GYM.code !in e.places) {
            if (e.level > 1) { low = 6; high = 12 } else { low = 10; high = 20 }
        }
        if (e.timed) { low = 20; high = 40 }
        if (level == 3 && main && position < 2) sets = 4
        if (extra && level > 1) sets = 4
        if (budget == 30) {
            sets = 3
            rest = minOf(rest, if (goal == Goal.STRENGTH) 120 else 90)
        }
        return PlanItem(e.id, sets, low, high, rest)
    }

    fun seconds(item: PlanItem, timed: Boolean): Int = item.sets * ((if (timed) 30 else 40) + item.rest) + CHANGE_SECONDS

    /** How long a workout takes, to the nearest five minutes. */
    fun minutes(items: List<PlanItem>, timed: (String) -> Boolean): Int =
        if (items.isEmpty()) 0 else ((SETUP_SECONDS + items.sumOf { seconds(it, timed(it.exercise)) }) / 300.0).roundToInt() * 5

    /** Sensible starting numbers for an exercise added by hand. */
    fun defaults(e: Exercise, rest: Int): PlanItem = when {
        e.kind == ExerciseKind.CARDIO -> PlanItem(e.id, 1, 600, 600, rest)
        e.kind == ExerciseKind.STRETCH -> PlanItem(e.id, 2, 20, 30, 15)
        e.timed -> PlanItem(e.id, 3, 20, 40, rest)
        else -> PlanItem(e.id, 3, 8, 12, rest)
    }
}
