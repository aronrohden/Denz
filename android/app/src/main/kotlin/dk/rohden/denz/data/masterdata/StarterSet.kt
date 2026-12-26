package dk.rohden.denz.data.masterdata

import androidx.annotation.StringRes
import dk.rohden.denz.R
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

/** The default content of a first launch. An update that adds items raises [version]. */
class StarterSet(
    val version: Int,
    val muscleGroups: List<StarterMuscleGroup>,
    val equipment: List<StarterEquipment>,
    val variations: List<StarterVariation>,
) {
    @Inject
    constructor() : this(STARTER_SET_VERSION, starterMuscleGroups, starterEquipment, starterVariations)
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
