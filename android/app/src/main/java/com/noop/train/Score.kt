package com.noop.train

import androidx.annotation.StringRes
import com.noop.R

/** What the person wants to train: a whole muscle group, or one part of it. */
data class Aim(val group: MuscleGroup, val part: Part? = null) {
    enum class Part(val group: MuscleGroup, @StringRes val label: Int, val muscles: Set<Muscle>) {
        FRONT_DELT(MuscleGroup.SHOULDERS, R.string.tuup_gym_c_front, setOf(Muscle.FRONT_DELT)),
        SIDE_DELT(MuscleGroup.SHOULDERS, R.string.tuup_gym_c_side, setOf(Muscle.SIDE_DELT, Muscle.SUPRASPINATUS)),
        REAR_DELT(MuscleGroup.SHOULDERS, R.string.tuup_gym_c_rear, setOf(Muscle.REAR_DELT)),
        LATS(MuscleGroup.BACK, R.string.tuup_gym_c_lats, setOf(Muscle.LATS)),
        MID_BACK(MuscleGroup.BACK, R.string.tuup_gym_c_mid_back, setOf(Muscle.RHOMBOIDS, Muscle.CUFF)),
        FRONT_ABS(MuscleGroup.ABS, R.string.tuup_gym_c_front, setOf(Muscle.RECTUS, Muscle.TRANSVERSE)),
        SIDE_ABS(MuscleGroup.ABS, R.string.tuup_gym_c_sides, setOf(Muscle.OBLIQUES)),
        GLUTE_MAX(MuscleGroup.GLUTES, R.string.tuup_gym_c_glute_main, setOf(Muscle.GLUTE_MAX)),
        GLUTE_SIDE(MuscleGroup.GLUTES, R.string.tuup_gym_c_glute_side, setOf(Muscle.GLUTE_MED, Muscle.ABDUCTORS)),
    }

    val muscles: Set<Muscle> = part?.muscles ?: Muscle.entries.filter { it.group == group }.toSet()
    val parts: List<Part> get() = Part.entries.filter { it.group == group }

    /** Plain text, for a page's address and for surviving a turn of the phone. */
    fun text(): String = group.name + part?.let { ".${it.name}" }.orEmpty()

    companion object {
        fun of(text: String?): Aim? {
            val group = MuscleGroup.entries.firstOrNull { it.name == text?.substringBefore('.') } ?: return null
            return Aim(group, Part.entries.firstOrNull { it.name == text?.substringAfter('.', "") && it.group == group })
        }
    }
}

/** Why an exercise got its score. Each rule says what it is worth at most; together they make ten. */
enum class Rule(val most: Double, @StringRes val label: Int) {
    MUSCLE(5.0, R.string.tuup_gym_c_r_muscle),
    PROGRESS(2.0, R.string.tuup_gym_c_r_progress),
    WEEK(1.0, R.string.tuup_gym_c_r_week),
    LEVEL(1.0, R.string.tuup_gym_c_r_level),
    BASIC(1.0, R.string.tuup_gym_c_r_basic),
}

/** What is known about an exercise and the joint that hurts. */
enum class Comfort { FINE, UNKNOWN, BOTHERS }

data class Score(
    val points: Map<Rule, Double>,
    /** The muscles of the aim this one is for; empty when it only helps them. */
    val main: List<Muscle>,
    /** Those of [main] with few sets this week. */
    val missing: List<Muscle>,
    val comfort: Comfort,
) {
    val total: Double = points.values.sum()
}

/**
 * Scores an exercise from 0 to 10 for one aim, with fixed rules and no AI. It is a help to choose, not a measure:
 * the weights are ours. The muscle is worth half of it, because an exercise for another muscle is the wrong one
 * however good it is.
 */
object Scoring {
    /** Below this many sets in the week a muscle still needs work: half of the goal. */
    const val FEW_SETS = TrainMath.WEEK_GOAL / 2

    /** Sets by muscle, finer than [TrainMath.credit]: the front of the shoulder does not make up for its side. */
    fun setsByMuscle(pairs: Iterable<Pair<Exercise, Number>>): Map<Muscle, Double> {
        val out = HashMap<Muscle, Double>()
        for ((e, sets) in pairs) {
            if (e.kind != ExerciseKind.STRENGTH) continue
            e.primary.distinct().forEach { out.merge(it, sets.toDouble(), Double::plus) }
            (e.secondary.distinct() - e.primary.toSet()).forEach { out.merge(it, sets.toDouble() / 2, Double::plus) }
        }
        return out
    }

    /** Null when the exercise does not touch the aim, or is not for strength. */
    fun score(e: Exercise, aim: Aim, level: Int, week: Map<Muscle, Double>, pain: Set<Pain> = emptySet()): Score? {
        if (e.kind != ExerciseKind.STRENGTH) return null
        val main = e.primary.filter { it in aim.muscles }
        if (main.isEmpty() && e.secondary.none { it in aim.muscles }) return null
        // A muscle named twice in the data, as the side of the shoulder is, has one count on screen.
        fun sets(m: Muscle) = week.entries.filter { it.key.label == m.label }.maxOfOrNull { it.value } ?: 0.0
        val missing = main.filter { sets(it) < FEW_SETS }.distinctBy { it.label }
        return Score(
            mapOf(
                Rule.MUSCLE to if (main.isEmpty()) 2.0 else if (e.primary.first() in aim.muscles) 5.0 else 4.0,
                Rule.PROGRESS to if (e.timed) 0.5 else if (e.bodyweight) 1.0 else 2.0,
                Rule.WEEK to if (missing.isEmpty()) 0.0 else 1.0,
                // Nobody knows how hard the person's own exercise is better than the person.
                Rule.LEVEL to if (e.own || e.level == level) 1.0 else if (e.level < level) 0.5 else 0.0,
                Rule.BASIC to if (e.rank >= 0) 1.0 else 0.0,
            ),
            main, missing, comfort(e, pain),
        )
    }

    fun comfort(e: Exercise, pain: Set<Pain>): Comfort = when {
        pain.isEmpty() -> Comfort.FINE
        // The joints were only looked at for the hand-picked ones.
        e.rank < 0 -> Comfort.UNKNOWN
        pain.any { it.code !in e.safeFor } -> Comfort.BOTHERS
        else -> Comfort.FINE
    }

    /** The exercises for [aim] that fit the place and the level, best first; what may hurt goes to the end. */
    fun rank(all: List<Exercise>, aim: Aim, place: Place, level: Int, week: Map<Muscle, Double>, pain: Set<Pain> = emptySet()): List<Pair<Exercise, Score>> =
        all.filter { it.doableAt(place) && (it.own || it.level <= level) }
            .mapNotNull { e -> score(e, aim, level, week, pain)?.let { e to it } }
            .sortedWith(
                compareBy<Pair<Exercise, Score>> { it.second.comfort }.thenByDescending { it.second.total }
                    .thenBy { if (it.first.rank >= 0) it.first.rank else Int.MAX_VALUE }.thenBy { it.first.name },
            )
}
