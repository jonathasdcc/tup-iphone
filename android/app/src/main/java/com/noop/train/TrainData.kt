package com.noop.train

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** One finished set, as stored. Times are epoch seconds. */
data class DoneSet(
    val exercise: String,
    val index: Int,
    val weight: Double,
    val reps: Int,
    val start: Long,
    val end: Long,
    val rest: Int?,
)

data class DoneWorkout(
    val id: String,
    val planId: String?,
    val name: String,
    val start: Long,
    val end: Long,
    val sets: List<DoneSet>,
) {
    fun day(zone: ZoneId = ZoneId.systemDefault()): LocalDate = Instant.ofEpochSecond(start).atZone(zone).toLocalDate()
}

/** What is marked for a day. */
sealed interface DayMark {
    data object Rest : DayMark
    /** Training, without saying which workout. */
    data object Train : DayMark
    data class Workout(val planId: String) : DayMark

    companion object {
        internal fun read(text: String?): DayMark? = when {
            text.isNullOrEmpty() -> null
            text == "rest" -> Rest
            text == "train" -> Train
            text.startsWith("p:") -> Workout(text.drop(2))
            else -> null
        }

        internal fun write(mark: DayMark?): String = when (mark) {
            null -> ""
            Rest -> "rest"
            Train -> "train"
            is Workout -> "p:" + mark.planId
        }
    }
}

data class TrainSettings(
    /** Monday first. Null = nothing marked. */
    val week: List<DayMark?> = List(7) { null },
    /** Days marked one by one; they win over [week]. */
    val dates: Map<LocalDate, DayMark> = emptyMap(),
    val doubleTap: Boolean = true,
    val rest: Int = 90,
    val buzzStrap: Boolean = true,
    val buzzPhone: Boolean = true,
    val weightStep: Double = 2.5,
    val countReps: Boolean = true,
    /** Calisthenics: how far along each ladder, by ladder key. */
    val ladders: Map<String, Int> = emptyMap(),
    /** What the exercise scores go by. The questions fill these in, and the catalogue changes them. */
    val place: Place = Place.GYM,
    val level: Int = 2,
    val pain: Set<Pain> = emptySet(),
    val favorites: List<String> = emptyList(),
    val own: List<OwnExercise> = emptyList(),
) {
    fun mark(day: LocalDate): DayMark? = dates[day] ?: week[day.dayOfWeek.value - 1]
    val anyMark: Boolean get() = week.any { it != null }

    fun toJson(): String = JSONObject().apply {
        put("week", JSONArray(week.map(DayMark::write)))
        put("dates", JSONObject().also { o -> dates.forEach { (d, m) -> o.put(d.toString(), DayMark.write(m)) } })
        put("tap", doubleTap); put("rest", rest); put("strap", buzzStrap); put("phone", buzzPhone)
        put("step", weightStep); put("reps", countReps)
        put("ladders", JSONObject().also { o -> ladders.forEach { (k, v) -> o.put(k, v) } })
        put("place", place.name); put("level", level); put("pain", JSONArray(pain.map { it.name }))
        put("liked", JSONArray(favorites)); put("own", JSONArray(own.map { it.toJson() }))
    }.toString()

    companion object {
        fun fromJson(text: String?): TrainSettings = runCatching {
            val o = JSONObject(text ?: return TrainSettings())
            val base = TrainSettings()
            val week = o.optJSONArray("week")
            val dates = o.optJSONObject("dates") ?: JSONObject()
            val ladders = o.optJSONObject("ladders") ?: JSONObject()
            TrainSettings(
                week = List(7) { DayMark.read(week?.optString(it)) },
                dates = dates.keys().asSequence().mapNotNull { k ->
                    val day = runCatching { LocalDate.parse(k) }.getOrNull() ?: return@mapNotNull null
                    DayMark.read(dates.getString(k))?.let { day to it }
                }.toMap(),
                doubleTap = o.optBoolean("tap", base.doubleTap),
                rest = o.optInt("rest", base.rest),
                buzzStrap = o.optBoolean("strap", base.buzzStrap),
                buzzPhone = o.optBoolean("phone", base.buzzPhone),
                weightStep = o.optDouble("step", base.weightStep),
                countReps = o.optBoolean("reps", base.countReps),
                ladders = ladders.keys().asSequence().associateWith { ladders.getInt(it) },
                place = Place.entries.firstOrNull { it.name == o.optString("place") } ?: base.place,
                level = o.optInt("level", base.level).coerceIn(1, 3),
                pain = o.optJSONArray("pain").strings().mapNotNull { p -> Pain.entries.firstOrNull { it.name == p } }.toSet(),
                favorites = o.optJSONArray("liked").strings(),
                own = o.optJSONArray("own")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(OwnExercise::read) } }.orEmpty(),
            )
        }.getOrDefault(TrainSettings())
    }
}

internal fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else List(length()) { optString(it) }

/** An exercise the person made. A deleted one is kept as [gone], so past workouts still show its name and muscles. */
data class OwnExercise(
    val id: String,
    val name: String,
    val main: Muscle,
    val helps: List<Muscle> = emptyList(),
    val weighted: Boolean = true,
    val timed: Boolean = false,
    val gone: Boolean = false,
) {
    fun exercise(): Exercise = Exercise(
        id, name, name, emptyList(), emptyList(), listOf(main), helps - main, if (weighted) WEIGHT else "none", level = 2, kind = ExerciseKind.STRENGTH,
        safeFor = "", oneSide = false, timed = timed, moves = false, calisthenics = false, pattern = null, places = "", rank = -1, own = true,
    )

    internal fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("main", main.raw)
        .put("helps", JSONArray(helps.map { it.raw })).put("weight", weighted).put("timed", timed).put("gone", gone)

    companion object {
        const val WEIGHT = "own_weight"
        internal fun read(o: JSONObject): OwnExercise? {
            return OwnExercise(
                o.optString("id").ifEmpty { return null }, o.optString("name"), Muscle.of(o.optString("main")) ?: return null,
                o.optJSONArray("helps").strings().mapNotNull(Muscle::of), o.optBoolean("weight", true), o.optBoolean("timed"), o.optBoolean("gone"),
            )
        }
    }
}

/** Everything the Training tab shows, in one value. Workouts are newest first. */
data class TrainData(
    val plans: List<Plan> = emptyList(),
    val workouts: List<DoneWorkout> = emptyList(),
    val settings: TrainSettings = TrainSettings(),
    val ready: Boolean = false,
) {
    fun plan(id: String?): Plan? = plans.firstOrNull { it.id == id }

    /** The mark for a day, ignoring a workout that was deleted since. */
    fun mark(day: LocalDate): DayMark? = when (val m = settings.mark(day)) {
        is DayMark.Workout -> if (plan(m.planId) != null) m else DayMark.Train
        else -> m
    }

    /** What to offer for [day]: the marked workout, else the one done longest ago. */
    fun planFor(day: LocalDate): Plan? = when (val m = mark(day)) {
        is DayMark.Workout -> plan(m.planId)
        else -> nextPlan()
    }

    /** Next in turn: never done first, then the one whose last time is the oldest. */
    fun nextPlan(): Plan? = plans.minByOrNull { p -> workouts.firstOrNull { it.planId == p.id }?.start ?: Long.MIN_VALUE }

    fun workoutsOn(day: LocalDate): List<DoneWorkout> = workouts.filter { it.day() == day }
}

/** One set's worth of credit per muscle group: 1 for the main ones, a half for the ones that help. */
data class MuscleSets(val main: Double = 0.0, val helped: Double = 0.0) {
    val total: Double get() = main + helped
}

data class LastTime(val workout: DoneWorkout, val sets: List<DoneSet>) {
    val best: DoneSet get() = sets.maxWith(compareBy({ it.weight }, { it.reps }))
}

enum class RecordKind { WEIGHT, REPS }
data class NewRecord(val exercise: String, val kind: RecordKind, val value: Double)

/** The next set's starting point, and why. */
data class Suggestion(val weight: Double, val reps: Int, val wentUp: Boolean, val last: LastTime?)

object TrainMath {
    const val WEEK_GOAL = 10.0

    fun weekStart(day: LocalDate): LocalDate = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    fun inWeek(all: List<DoneWorkout>, day: LocalDate): List<DoneWorkout> {
        val from = weekStart(day)
        return all.filter { it.day().let { d -> !d.isBefore(from) && d.isBefore(from.plusDays(7)) } }
    }

    fun credit(pairs: Iterable<Pair<Exercise, Number>>): Map<MuscleGroup, MuscleSets> {
        val out = LinkedHashMap<MuscleGroup, MuscleSets>()
        for ((e, sets) in pairs) {
            if (e.kind != ExerciseKind.STRENGTH) continue
            val n = sets.toDouble()
            e.groups.forEach { g -> out[g] = (out[g] ?: MuscleSets()).let { it.copy(main = it.main + n) } }
            e.alsoGroups.forEach { g -> out[g] = (out[g] ?: MuscleSets()).let { it.copy(helped = it.helped + n / 2) } }
        }
        return out
    }

    /** The same credit by drawn body part, for the heat map. */
    fun regions(pairs: Iterable<Pair<Exercise, Number>>): Map<String, Double> {
        val out = HashMap<String, Double>()
        for ((e, sets) in pairs) {
            if (e.kind != ExerciseKind.STRENGTH) continue
            e.regions.forEach { out.merge(it, sets.toDouble(), Double::plus) }
            e.alsoRegions.forEach { out.merge(it, sets.toDouble() / 2, Double::plus) }
        }
        return out
    }

    fun pairs(workouts: List<DoneWorkout>, catalog: Exercises.Catalog): List<Pair<Exercise, Int>> =
        workouts.flatMap { it.sets }.groupingBy { it.exercise }.eachCount().mapNotNull { (id, n) -> catalog[id]?.let { it to n } }

    fun planPairs(items: List<PlanItem>, catalog: Exercises.Catalog): List<Pair<Exercise, Int>> =
        items.mapNotNull { i -> catalog[i.exercise]?.let { it to i.sets } }

    fun history(all: List<DoneWorkout>, exercise: String): List<LastTime> =
        all.mapNotNull { w -> w.sets.filter { it.exercise == exercise }.takeIf { it.isNotEmpty() }?.let { LastTime(w, it) } }

    /**
     * Weight goes up one step once every planned set reached the top of the range at the same weight.
     * Otherwise the same weight again, with the repetitions of last time.
     */
    fun suggest(all: List<DoneWorkout>, exercise: Exercise, item: PlanItem, step: Double): Suggestion {
        val last = history(all, exercise.id).firstOrNull()
            ?: return Suggestion(0.0, if (exercise.timed) item.high else item.low, false, null)
        val weight = last.best.weight
        val atWeight = last.sets.filter { it.weight == weight }
        val earned = !exercise.timed && weight > 0 && last.sets.size >= item.sets &&
            atWeight.size == last.sets.size && atWeight.all { it.reps >= item.high }
        return if (earned) {
            Suggestion(weight + step, item.low, true, last)
        } else {
            Suggestion(weight, atWeight.first().reps.coerceAtLeast(1), false, last)
        }
    }

    /** Heaviest weight, or most repetitions where there is no weight. The first time an exercise is done is not a record. */
    fun records(before: List<DoneWorkout>, now: List<DoneSet>, catalog: Exercises.Catalog): List<NewRecord> =
        now.groupBy { it.exercise }.mapNotNull { (id, sets) ->
            val old = before.flatMap { it.sets }.filter { it.exercise == id }
            if (old.isEmpty() || catalog[id]?.kind == ExerciseKind.CARDIO) return@mapNotNull null
            val weight = sets.maxOf { it.weight }
            val oldWeight = old.maxOf { it.weight }
            val reps = sets.maxOf { it.reps }
            when {
                weight > oldWeight -> NewRecord(id, RecordKind.WEIGHT, weight)
                weight == 0.0 && oldWeight == 0.0 && reps > old.maxOf { it.reps } -> NewRecord(id, RecordKind.REPS, reps.toDouble())
                else -> null
            }
        }

    fun volume(w: DoneWorkout, catalog: Exercises.Catalog?): Double =
        w.sets.sumOf { if (catalog?.get(it.exercise)?.timed == true) 0.0 else it.weight * it.reps }
}

/** Calisthenics ladders, easy to hard. */
enum class Ladder(val key: String, val label: Int, val steps: List<String>) {
    PUSH("push", com.noop.R.string.tuup_gym_l_push, listOf("wall-push-ups", "incline-push-ups", "knee-push-ups", "push-up", "diamond-push-ups", "archer-push-ups", "pseudo-planche-push-ups", "planche")),
    PULL("pull", com.noop.R.string.tuup_gym_l_pull, listOf("dead-hang", "scapular-pull-ups", "negative-pull-ups", "chin-ups", "pull-up", "archer-pull-ups", "muscle-ups")),
    LEGS("legs", com.noop.R.string.tuup_gym_l_legs, listOf("bodyweight-squat", "bodyweight-reverse-lunge", "bulgarian-split-squat", "single-leg-box-squat", "pistol-squat")),
    ABS("abs", com.noop.R.string.tuup_gym_l_abs, listOf("plank", "dead-bug", "hollow-body-hold", "hanging-knee-raise", "l-sit", "dragon-flag")),
    HANDSTAND("hand", com.noop.R.string.tuup_gym_l_hand, listOf("pike-push-ups", "handstand-hold", "handstand-push-ups")),
    ;

    companion object {
        /** Three sets of this, and the next step is open. */
        fun goal(e: Exercise): Int = when {
            e.id == "negative-pull-ups" -> 5
            e.timed -> 30
            e.level > 1 -> 8
            else -> 12
        }

        /** Reached when one workout had three sets at the goal. */
        fun reached(e: Exercise, workouts: List<DoneWorkout>): Boolean =
            workouts.any { w -> w.sets.count { it.exercise == e.id && it.reps >= goal(e) } >= 3 }
    }
}
