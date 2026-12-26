package dk.rohden.denz.data.masterdata

import androidx.annotation.StringRes
import dk.rohden.denz.R
import javax.inject.Inject

private const val STARTER_SET_VERSION = 1

data class StarterMuscleGroup(
    val slug: String,
    @StringRes val name: Int,
) {
    val defaultKey: String get() = "muscle.$slug"
}

/** The default content of a first launch. An update that adds items raises [version]. */
class StarterSet(
    val version: Int,
    val muscleGroups: List<StarterMuscleGroup>,
) {
    @Inject
    constructor() : this(STARTER_SET_VERSION, starterMuscleGroups)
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
