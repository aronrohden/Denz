package dk.rohden.denz.data.masterdata

import androidx.annotation.StringRes
import dk.rohden.denz.R
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention.Known
import javax.inject.Inject

private const val STARTER_SET_VERSION = 1

/** A default item. Its default key decides its id. */
sealed interface StarterItem {
    val defaultKey: String
}

data class StarterMuscleGroup(
    val slug: String,
    @StringRes val name: Int,
) : StarterItem {
    override val defaultKey: String get() = "muscle.$slug"
}

data class StarterEquipment(
    val slug: String,
    @StringRes val name: Int,
    val convention: Known,
    val incrementKg: Double?,
    val showInName: Boolean = true,
) : StarterItem {
    override val defaultKey: String get() = "equipment.$slug"
}

data class StarterVariation(
    val slug: String,
    @StringRes val name: Int,
) : StarterItem {
    override val defaultKey: String get() = "variation.$slug"
}

data class StarterExercise(
    val slug: String,
    @StringRes val movement: Int,
    val trackingType: TrackingType.Known,
    /** Muscle group slugs in role order. */
    val muscles: List<String>,
    /** Equipment slugs with the convention of each option, in order. */
    val equipment: List<Pair<String, Known>>,
    /** Variation slug. */
    val variation: String? = null,
    @StringRes val alsoKnownAs: Int? = null,
) : StarterItem {
    override val defaultKey: String get() = "exercise.$slug"

    val options: List<StarterOption>
        get() =
            equipment.mapIndexed { position, (equipment, convention) ->
                StarterOption(slug, equipment, convention, position)
            }
}

data class StarterOption(
    val exercise: String,
    val equipment: String,
    val convention: Known,
    val position: Int,
) : StarterItem {
    override val defaultKey: String
        get() {
            val path = listOf(exercise, equipment, convention.code).joinToString(".")
            return "option.$path"
        }
}

/** The default content of a first launch. An update that adds items raises [version]. */
class StarterSet(
    val version: Int,
    val muscleGroups: List<StarterMuscleGroup>,
    val equipment: List<StarterEquipment>,
    val variations: List<StarterVariation>,
    val exercises: List<StarterExercise>,
) {
    @Inject
    constructor() : this(
        STARTER_SET_VERSION,
        starterMuscleGroups,
        starterEquipment,
        starterVariations,
        starterExercises,
    )
}

private val starterMuscleGroups =
    listOf(
        StarterMuscleGroup("abs", R.string.muscle_abs),
        StarterMuscleGroup("abductors", R.string.muscle_abductors),
        StarterMuscleGroup("adductors", R.string.muscle_adductors),
        StarterMuscleGroup("biceps", R.string.muscle_biceps),
        StarterMuscleGroup("calves", R.string.muscle_calves),
        StarterMuscleGroup("chest", R.string.muscle_chest),
        StarterMuscleGroup("forearms", R.string.muscle_forearms),
        StarterMuscleGroup("front_delts", R.string.muscle_front_delts),
        StarterMuscleGroup("glutes", R.string.muscle_glutes),
        StarterMuscleGroup("hamstrings", R.string.muscle_hamstrings),
        StarterMuscleGroup("lats", R.string.muscle_lats),
        StarterMuscleGroup("lower_back", R.string.muscle_lower_back),
        StarterMuscleGroup("neck", R.string.muscle_neck),
        StarterMuscleGroup("obliques", R.string.muscle_obliques),
        StarterMuscleGroup("quads", R.string.muscle_quads),
        StarterMuscleGroup("rear_delts", R.string.muscle_rear_delts),
        StarterMuscleGroup("side_delts", R.string.muscle_side_delts),
        StarterMuscleGroup("traps", R.string.muscle_traps),
        StarterMuscleGroup("triceps", R.string.muscle_triceps),
        StarterMuscleGroup("upper_back", R.string.muscle_upper_back),
    )

private val starterEquipment =
    listOf(
        StarterEquipment("barbell", R.string.equipment_barbell, Known.TOTAL_INCL_BAR, 2.5),
        StarterEquipment("dumbbell", R.string.equipment_dumbbell, Known.PER_HAND, 2.0),
        StarterEquipment("kettlebell", R.string.equipment_kettlebell, Known.SINGLE, 4.0),
        StarterEquipment("machine", R.string.equipment_machine, Known.STACK, 5.0),
        StarterEquipment("cable", R.string.equipment_cable, Known.STACK, 5.0),
        StarterEquipment("smith_machine", R.string.equipment_smith_machine, Known.TOTAL_INCL_BAR, 2.5),
        StarterEquipment("ez_bar", R.string.equipment_ez_bar, Known.TOTAL_INCL_BAR, 2.5),
        StarterEquipment("trap_bar", R.string.equipment_trap_bar, Known.TOTAL_INCL_BAR, 2.5),
        StarterEquipment("bodyweight", R.string.equipment_bodyweight, Known.BODYWEIGHT, 2.5, showInName = false),
        StarterEquipment("resistance_band", R.string.equipment_resistance_band, Known.ASSISTED, null),
        StarterEquipment("treadmill", R.string.equipment_treadmill, Known.BODYWEIGHT, null),
        StarterEquipment("exercise_bike", R.string.equipment_exercise_bike, Known.BODYWEIGHT, null),
        StarterEquipment(
            "rowing_machine",
            R.string.equipment_rowing_machine,
            Known.BODYWEIGHT,
            null,
            showInName = false,
        ),
    )

private val starterVariations =
    listOf(
        StarterVariation("close_grip", R.string.variation_close_grip),
        StarterVariation("decline", R.string.variation_decline),
        StarterVariation("eccentric", R.string.variation_eccentric),
        StarterVariation("incline", R.string.variation_incline),
        StarterVariation("neutral_grip", R.string.variation_neutral_grip),
        StarterVariation("paused", R.string.variation_paused),
        StarterVariation("reverse_grip", R.string.variation_reverse_grip),
        StarterVariation("seated", R.string.variation_seated),
        StarterVariation("single_arm", R.string.variation_single_arm),
        StarterVariation("single_leg", R.string.variation_single_leg),
        StarterVariation("standing", R.string.variation_standing),
        StarterVariation("wide_grip", R.string.variation_wide_grip),
    )

private val starterExercises =
    listOf(
        StarterExercise(
            "chest_press",
            R.string.exercise_chest_press,
            TrackingType.Known.REPS_WEIGHT,
            listOf("chest", "triceps", "front_delts"),
            listOf(
                "barbell" to Known.TOTAL_INCL_BAR,
                "dumbbell" to Known.PER_HAND,
                "smith_machine" to Known.TOTAL_INCL_BAR,
                "machine" to Known.STACK,
            ),
            alsoKnownAs = R.string.exercise_bench_press,
        ),
        StarterExercise(
            "incline_chest_press",
            R.string.exercise_chest_press,
            TrackingType.Known.REPS_WEIGHT,
            listOf("chest", "front_delts", "triceps"),
            listOf(
                "barbell" to Known.TOTAL_INCL_BAR,
                "dumbbell" to Known.PER_HAND,
                "smith_machine" to Known.TOTAL_INCL_BAR,
            ),
            variation = "incline",
            alsoKnownAs = R.string.exercise_bench_press,
        ),
        StarterExercise(
            "back_squat",
            R.string.exercise_back_squat,
            TrackingType.Known.REPS_WEIGHT,
            listOf("quads", "glutes", "adductors"),
            listOf("barbell" to Known.TOTAL_INCL_BAR, "smith_machine" to Known.TOTAL_INCL_BAR),
        ),
        StarterExercise(
            "deadlift",
            R.string.exercise_deadlift,
            TrackingType.Known.REPS_WEIGHT,
            listOf("hamstrings", "glutes", "lower_back"),
            listOf("barbell" to Known.TOTAL_INCL_BAR, "trap_bar" to Known.TOTAL_INCL_BAR),
        ),
        StarterExercise(
            "overhead_press",
            R.string.exercise_overhead_press,
            TrackingType.Known.REPS_WEIGHT,
            listOf("front_delts", "triceps", "side_delts"),
            listOf("barbell" to Known.TOTAL_INCL_BAR, "dumbbell" to Known.PER_HAND),
        ),
        StarterExercise(
            "pull_up",
            R.string.exercise_pull_up,
            TrackingType.Known.REPS_WEIGHT,
            listOf("lats", "biceps", "upper_back"),
            listOf(
                "bodyweight" to Known.BODYWEIGHT,
                "bodyweight" to Known.WEIGHTED,
                "machine" to Known.ASSISTED,
                "resistance_band" to Known.ASSISTED,
            ),
        ),
        StarterExercise(
            "lat_pulldown",
            R.string.exercise_lat_pulldown,
            TrackingType.Known.REPS_WEIGHT,
            listOf("lats", "biceps", "rear_delts"),
            listOf("cable" to Known.STACK, "machine" to Known.STACK),
        ),
        StarterExercise(
            "biceps_curl",
            R.string.exercise_biceps_curl,
            TrackingType.Known.REPS_WEIGHT,
            listOf("biceps", "forearms"),
            listOf(
                "dumbbell" to Known.PER_HAND,
                "barbell" to Known.TOTAL_INCL_BAR,
                "ez_bar" to Known.TOTAL_INCL_BAR,
                "cable" to Known.STACK,
            ),
        ),
        StarterExercise(
            "triceps_pushdown",
            R.string.exercise_triceps_pushdown,
            TrackingType.Known.REPS_WEIGHT,
            listOf("triceps"),
            listOf("cable" to Known.STACK),
        ),
        StarterExercise(
            "goblet_squat",
            R.string.exercise_goblet_squat,
            TrackingType.Known.REPS_WEIGHT,
            listOf("quads", "glutes"),
            listOf("dumbbell" to Known.SINGLE, "kettlebell" to Known.SINGLE),
        ),
        StarterExercise(
            "calf_raise",
            R.string.exercise_calf_raise,
            TrackingType.Known.REPS_WEIGHT,
            listOf("calves"),
            listOf("machine" to Known.STACK, "dumbbell" to Known.PER_HAND),
        ),
        StarterExercise(
            "push_up",
            R.string.exercise_push_up,
            TrackingType.Known.REPS_WEIGHT,
            listOf("chest", "triceps", "front_delts"),
            listOf("bodyweight" to Known.BODYWEIGHT, "bodyweight" to Known.WEIGHTED),
        ),
        StarterExercise(
            "crunch",
            R.string.exercise_crunch,
            TrackingType.Known.REPS,
            listOf("abs", "obliques"),
            listOf("bodyweight" to Known.BODYWEIGHT),
        ),
        StarterExercise(
            "plank",
            R.string.exercise_plank,
            TrackingType.Known.DURATION,
            listOf("abs", "obliques"),
            listOf("bodyweight" to Known.BODYWEIGHT),
        ),
        StarterExercise(
            "walking",
            R.string.exercise_walking,
            TrackingType.Known.DISTANCE,
            listOf("calves", "glutes"),
            listOf("bodyweight" to Known.BODYWEIGHT, "treadmill" to Known.BODYWEIGHT),
        ),
        StarterExercise(
            "running",
            R.string.exercise_running,
            TrackingType.Known.DISTANCE_DURATION,
            listOf("quads", "hamstrings", "calves"),
            listOf("bodyweight" to Known.BODYWEIGHT, "treadmill" to Known.BODYWEIGHT),
        ),
        StarterExercise(
            "rowing",
            R.string.exercise_rowing,
            TrackingType.Known.DISTANCE_DURATION,
            listOf("upper_back", "lats", "quads"),
            listOf("rowing_machine" to Known.BODYWEIGHT),
        ),
        StarterExercise(
            "farmers_carry",
            R.string.exercise_farmers_carry,
            TrackingType.Known.WEIGHT_DISTANCE,
            listOf("forearms", "traps", "abs"),
            listOf(
                "dumbbell" to Known.PER_HAND,
                "kettlebell" to Known.PER_HAND,
                "trap_bar" to Known.TOTAL_INCL_BAR,
            ),
        ),
    )
