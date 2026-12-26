package dk.rohden.denz.exercises.ui

import androidx.compose.runtime.Immutable

@Immutable
data class ExerciseEditorActions(
    val onMovementChange: (String) -> Unit = {},
    val onAlternateNamesChange: (String) -> Unit = {},
    val onVariationChoose: (String) -> Unit = {},
    val onVariationRemove: (String) -> Unit = {},
    val onVariationAdd: (String) -> Unit = {},
    val onMuscleChoose: (role: Int, muscleId: String) -> Unit = { _, _ -> },
    val onMuscleRemove: (String) -> Unit = {},
    val onMuscleAdd: (role: Int, name: String) -> Unit = { _, _ -> },
)
