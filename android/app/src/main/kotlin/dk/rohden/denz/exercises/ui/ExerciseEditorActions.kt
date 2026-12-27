package dk.rohden.denz.exercises.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import java.util.Locale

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
    val onEquipmentAdd: (String) -> Unit = {},
    val onOptionOpen: (String) -> Unit = {},
    val onOptionClose: () -> Unit = {},
    val onConventionChoose: (WeightConvention.Known) -> Unit = {},
    val onPbMinRepsChange: (Int?) -> Unit = {},
    val onPbDistanceChange: (String, Locale) -> Unit = { _, _ -> },
    val onPbDistanceClear: () -> Unit = {},
    val onOptionRemove: (String) -> Unit = {},
    val onOptionArchive: (String) -> Unit = {},
    val onArchiveInstead: (Long) -> Unit = {},
    val onRefusalDismiss: (Long) -> Unit = {},
    val onUndo: (Long) -> Unit = {},
    val onUndoPromptDismiss: (Long) -> Unit = {},
    val onTrackingTypeChoose: (TrackingType.Known) -> Unit = {},
    val onIconChoose: (ExerciseIcon) -> Unit = {},
    val onCooldownChange: (Int) -> Unit = {},
    val onShare: () -> Unit = {},
)
