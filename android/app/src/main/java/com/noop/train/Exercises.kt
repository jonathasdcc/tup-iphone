package com.noop.train

import android.content.Context
import androidx.annotation.StringRes
import com.noop.R
import com.noop.data.LiftMuscle
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** A muscle group as the Training tab shows it: the unit sets are counted in. */
enum class MuscleGroup(@StringRes val label: Int, val filter: Boolean = true) {
    CHEST(R.string.tuup_gym_g_chest),
    BACK(R.string.tuup_gym_g_back),
    SHOULDERS(R.string.tuup_gym_g_shoulders),
    BICEPS(R.string.tuup_gym_g_biceps),
    TRICEPS(R.string.tuup_gym_g_triceps),
    ABS(R.string.tuup_gym_g_abs),
    GLUTES(R.string.tuup_gym_g_glutes),
    QUADS(R.string.tuup_gym_g_quads),
    HAMSTRINGS(R.string.tuup_gym_g_hamstrings),
    CALVES(R.string.tuup_gym_g_calves),
    TRAPS(R.string.tuup_gym_g_traps),
    LOWER_BACK(R.string.tuup_gym_g_lower_back),
    FOREARMS(R.string.tuup_gym_g_forearms),
    ADDUCTORS(R.string.tuup_gym_g_adductors),
    HIPS(R.string.tuup_gym_g_hips, false),
    SHINS(R.string.tuup_gym_g_shins, false),
    ;

    companion object {
        /** The ten groups the weekly goal is set for. The rest is counted and shown, but never "missing". */
        val WITH_GOAL = listOf(CHEST, BACK, SHOULDERS, BICEPS, TRICEPS, ABS, GLUTES, QUADS, HAMSTRINGS, CALVES)
    }
}

/** The exercise database's own muscle names, and where each one goes on screen, on the body and in storage. */
enum class Muscle(val raw: String, val group: MuscleGroup, val region: String, @StringRes val label: Int, val stored: LiftMuscle?) {
    PECS("pectoralis_major", MuscleGroup.CHEST, "chest", R.string.tuup_gym_g_chest, LiftMuscle.chest),
    LATS("latissimus_dorsi", MuscleGroup.BACK, "upperBack", R.string.tuup_gym_g_back, LiftMuscle.lats),
    RHOMBOIDS("rhomboids", MuscleGroup.BACK, "upperBack", R.string.tuup_gym_g_back, LiftMuscle.upperBack),
    CUFF("infraspinatus_teres_minor", MuscleGroup.BACK, "upperBack", R.string.tuup_gym_g_back, LiftMuscle.upperBack),
    TRAPEZIUS("trapezius", MuscleGroup.TRAPS, "traps", R.string.tuup_gym_g_traps, LiftMuscle.traps),
    FRONT_DELT("anterior_deltoid", MuscleGroup.SHOULDERS, "shoulders", R.string.tuup_gym_m_delt_front, LiftMuscle.frontDelts),
    SIDE_DELT("lateral_deltoid", MuscleGroup.SHOULDERS, "shoulders", R.string.tuup_gym_m_delt_side, LiftMuscle.sideDelts),
    SUPRASPINATUS("supraspinatus", MuscleGroup.SHOULDERS, "shoulders", R.string.tuup_gym_m_delt_side, LiftMuscle.sideDelts),
    REAR_DELT("posterior_deltoid", MuscleGroup.SHOULDERS, "shoulders", R.string.tuup_gym_m_delt_rear, LiftMuscle.rearDelts),
    BICEPS("biceps_brachii", MuscleGroup.BICEPS, "biceps", R.string.tuup_gym_g_biceps, LiftMuscle.biceps),
    BRACHIALIS("brachialis", MuscleGroup.BICEPS, "biceps", R.string.tuup_gym_g_biceps, LiftMuscle.biceps),
    TRICEPS("triceps_brachii", MuscleGroup.TRICEPS, "triceps", R.string.tuup_gym_g_triceps, LiftMuscle.triceps),
    FOREARM_FLEXORS("forearm_flexors", MuscleGroup.FOREARMS, "forearms", R.string.tuup_gym_g_forearms, LiftMuscle.forearms),
    FOREARM_EXTENSORS("forearm_extensors", MuscleGroup.FOREARMS, "forearms", R.string.tuup_gym_g_forearms, LiftMuscle.forearms),
    BRACHIORADIALIS("brachioradialis", MuscleGroup.FOREARMS, "forearms", R.string.tuup_gym_g_forearms, LiftMuscle.forearms),
    FOREARMS("forearms", MuscleGroup.FOREARMS, "forearms", R.string.tuup_gym_g_forearms, LiftMuscle.forearms),
    RECTUS("rectus_abdominis", MuscleGroup.ABS, "abdominals", R.string.tuup_gym_g_abs, LiftMuscle.abs),
    TRANSVERSE("transverse_abdominis", MuscleGroup.ABS, "abdominals", R.string.tuup_gym_g_abs, LiftMuscle.abs),
    OBLIQUES("obliques", MuscleGroup.ABS, "obliques", R.string.tuup_gym_m_obliques, LiftMuscle.obliques),
    ERECTORS("erector_spinae", MuscleGroup.LOWER_BACK, "lowerBack", R.string.tuup_gym_g_lower_back, LiftMuscle.lowerBack),
    QUADRATUS("quadratus_lumborum", MuscleGroup.LOWER_BACK, "lowerBack", R.string.tuup_gym_g_lower_back, LiftMuscle.lowerBack),
    GLUTE_MAX("gluteus_maximus", MuscleGroup.GLUTES, "glutes", R.string.tuup_gym_g_glutes, LiftMuscle.glutes),
    GLUTE_MED("gluteus_medius", MuscleGroup.GLUTES, "glutes", R.string.tuup_gym_g_glutes, LiftMuscle.glutes),
    ABDUCTORS("abductors", MuscleGroup.GLUTES, "glutes", R.string.tuup_gym_g_glutes, LiftMuscle.abductors),
    QUADRICEPS("quadriceps", MuscleGroup.QUADS, "quadriceps", R.string.tuup_gym_g_quads, LiftMuscle.quads),
    HAMSTRINGS("hamstrings", MuscleGroup.HAMSTRINGS, "hamstrings", R.string.tuup_gym_g_hamstrings, LiftMuscle.hamstrings),
    ADDUCTORS("adductors", MuscleGroup.ADDUCTORS, "adductors", R.string.tuup_gym_g_adductors, LiftMuscle.adductors),
    GASTROCNEMIUS("gastrocnemius", MuscleGroup.CALVES, "calves", R.string.tuup_gym_g_calves, LiftMuscle.calves),
    SOLEUS("soleus", MuscleGroup.CALVES, "calves", R.string.tuup_gym_g_calves, LiftMuscle.calves),
    HIP_FLEXORS("hip_flexors", MuscleGroup.HIPS, "adductors", R.string.tuup_gym_g_hips, null),
    TIBIALIS("tibialis_anterior", MuscleGroup.SHINS, "shins", R.string.tuup_gym_g_shins, null),
    ;

    companion object {
        private val byRaw = entries.associateBy { it.raw }
        fun of(raw: String): Muscle? = byRaw[raw]
    }
}

/** Where someone can train. [code] is the letter the exercise file uses. */
enum class Place(val code: Char, @StringRes val label: Int) {
    GYM('A', R.string.tuup_gym_place_gym),
    DUMBBELLS('H', R.string.tuup_gym_place_dumbbells),
    BAR('B', R.string.tuup_gym_place_bar),
    FLOOR('N', R.string.tuup_gym_place_floor),
}

enum class ExerciseKind(val code: String) { STRENGTH("F"), STRETCH("A"), CARDIO("C") }

data class Exercise(
    val id: String,
    val namePt: String,
    val nameEn: String,
    val stepsPt: List<String>,
    val stepsEn: List<String>,
    val primary: List<Muscle>,
    val secondary: List<Muscle>,
    val equipment: String,
    /** 1 easy, 2 medium, 3 hard. */
    val level: Int,
    val kind: ExerciseKind,
    /** Joints it does not load: J knee, O shoulder, L lower back. Known only for the ones plans are built from. */
    val safeFor: String,
    val oneSide: Boolean,
    /** Counted in seconds instead of repetitions. */
    val timed: Boolean,
    /** Has a start and an end picture, shown as a two-frame animation. */
    val moves: Boolean,
    val calisthenics: Boolean,
    /** Movement pattern and places, for the exercises plans are built from; null for the others. */
    val pattern: String?,
    val places: String,
    /** Position in the hand-picked list; -1 outside it. */
    val rank: Int,
    /** Made by the person: no picture, no steps, and nothing known about the joints it loads. */
    val own: Boolean = false,
) {
    val name: String get() = if (Exercises.portuguese) namePt else nameEn
    val steps: List<String> get() = if (Exercises.portuguese) stepsPt else stepsEn
    val groups: List<MuscleGroup> = primary.map { it.group }.distinct()
    val alsoGroups: List<MuscleGroup> = secondary.map { it.group }.distinct() - groups.toSet()
    val regions: Set<String> = primary.mapTo(LinkedHashSet()) { it.region }
    val alsoRegions: Set<String> = secondary.mapTo(LinkedHashSet()) { it.region } - regions

    /** No weight to pick up: the weight box starts at zero and means "extra weight". */
    val bodyweight: Boolean get() = equipment in BODYWEIGHT || kind != ExerciseKind.STRENGTH

    fun doableAt(place: Place): Boolean = own || when (place) {
        Place.GYM -> true
        Place.DUMBBELLS -> equipment in FLOOR_ONLY || equipment == "dumbbell" || equipment == "flat_bench"
        Place.BAR -> equipment in FLOOR_ONLY || equipment == "pull_up_bar" || equipment == "rings" || equipment == "dip_station"
        Place.FLOOR -> equipment in FLOOR_ONLY
    }

    fun picture(end: Boolean): String = "file:///android_asset/train/img/${id}_${if (end && moves) 'b' else 'a'}.webp"
    fun asset(end: Boolean): String = "train/img/${id}_${if (end && moves) 'b' else 'a'}.webp"

    private companion object {
        val FLOOR_ONLY = setOf("none")
        val BODYWEIGHT = setOf(
            "none", "pull_up_bar", "rings", "dip_station", "suspension_trainer", "stability_ball", "bosu_ball",
            "ab_wheel", "loop_band", "resistance_band", "plyo_box", "climbing_rope", "glute_ham_developer",
            "back_extension_machine", "assisted_pullup_machine",
        )
    }
}

/**
 * The exercise list, read once from the app's own files. Data and pictures: RepDB (repdb.co), names and steps
 * in Portuguese are ours. Nothing is downloaded.
 */
object Exercises {
    private const val FILE = "train/exercises.json"

    @Volatile private var loaded: Catalog? = null

    val portuguese: Boolean get() = Locale.getDefault().language == "pt"

    /** @param hidden still found by id, for past workouts, but never offered. */
    class Catalog(val all: List<Exercise>, hidden: List<Exercise> = emptyList()) {
        private val byId = (hidden + all).associateBy { it.id }
        /** The hand-picked ones, in the order plans choose from. */
        val picked: List<Exercise> = all.filter { it.rank >= 0 && it.pattern != null }.sortedBy { it.rank }
        operator fun get(id: String): Exercise? = byId[id]

        /** The list with the person's own exercises in place of any it already had. */
        fun with(own: List<OwnExercise>): Catalog {
            val (gone, here) = own.partition { it.gone }
            return Catalog(all.filterNot { it.own } + here.map(OwnExercise::exercise), gone.map(OwnExercise::exercise))
        }
    }

    /** The person's own exercises, kept by [TrainStore]. */
    @Volatile var own: List<OwnExercise> = emptyList()
        set(value) {
            if (field == value) return
            synchronized(this) { field = value; loaded = loaded?.with(value) }
        }

    /** Null until [load] ran. Reading the file takes a moment, so screens ask off the main thread. */
    val catalog: Catalog? get() = loaded

    fun load(context: Context): Catalog = loaded ?: synchronized(this) {
        loaded ?: Catalog(parse(context.applicationContext.assets.open(FILE).bufferedReader().use { it.readText() }))
            .with(own)
            .also { loaded = it }
    }

    fun name(id: String): String = loaded?.get(id)?.name ?: id.replace('-', ' ').replaceFirstChar { it.uppercase() }

    internal fun parse(text: String): List<Exercise> {
        val list = JSONArray(text)
        return List(list.length()) { read(list.getJSONObject(it)) }
    }

    private fun read(o: JSONObject): Exercise = Exercise(
        id = o.getString("k"),
        namePt = o.getString("n"),
        nameEn = o.getString("e"),
        stepsPt = strings(o.optJSONArray("s")),
        stepsEn = strings(o.optJSONArray("t")),
        primary = strings(o.optJSONArray("a")).mapNotNull(Muscle::of),
        secondary = strings(o.optJSONArray("b")).mapNotNull(Muscle::of),
        equipment = o.optString("q", "none"),
        level = o.optInt("l", 2),
        kind = ExerciseKind.entries.firstOrNull { it.code == o.optString("c") } ?: ExerciseKind.STRENGTH,
        safeFor = o.optString("d", ""),
        oneSide = o.optInt("u") == 1,
        timed = o.optInt("f") == 1,
        moves = o.optInt("i") == 2,
        calisthenics = o.optInt("y") == 1,
        pattern = if (o.has("p")) o.getString("p") else null,
        places = o.optString("w", ""),
        rank = o.optInt("r", -1),
    )

    private fun strings(a: JSONArray?): List<String> = if (a == null) emptyList() else List(a.length()) { a.getString(it) }
}
