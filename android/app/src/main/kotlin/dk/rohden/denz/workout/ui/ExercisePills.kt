package dk.rohden.denz.workout.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.FitnessMeaning
import dk.rohden.denz.designsystem.PillDetail
import dk.rohden.denz.designsystem.PillRow
import dk.rohden.denz.designsystem.PillSpec
import dk.rohden.denz.designsystem.weightText
import dk.rohden.denz.recovery.ui.RecoveryWarningPill
import kotlin.math.abs

internal val WorkoutExerciseModel.hasPills: Boolean
    get() = firstTime || suggestion != null || missingEquipment != null || recovery != null

/** What the user should know about the current exercise. */
@Composable
internal fun ExercisePills(
    exercise: WorkoutExerciseModel,
    state: WorkoutUiState,
    callbacks: WorkoutCallbacks,
    modifier: Modifier = Modifier,
) {
    val firstTime = if (exercise.firstTime) firstTimePill() else null
    val suggestion =
        exercise.suggestion?.let { suggestionPill(it, exercise, state) { callbacks.onApplySuggestion(exercise.id) } }
    val missing =
        exercise.missingEquipment?.let { missing ->
            missingEquipmentPill(
                missing = missing,
                gym = state.gym.name.orEmpty(),
                onSwitch = { callbacks.onSwitchOption(exercise.id, it) },
                onReplace = { callbacks.onReplaceExercise(exercise.id) },
            )
        }
    Column(modifier) {
        PillRow(listOfNotNull(firstTime, suggestion, missing))
        exercise.recovery?.let { RecoveryWarningPill(it, readOnly = true) }
    }
}

@Composable
private fun firstTimePill(): PillSpec {
    val name = stringResource(R.string.workout_first_time)
    return PillSpec(
        meaning = FitnessMeaning.ProgressOnTrack,
        icon = DenzIcons.Help,
        name = name,
        detail = PillDetail(name, stringResource(R.string.workout_first_time_detail)),
        text = name,
    )
}

/** A tap applies it. */
@Composable
private fun suggestionPill(
    suggestion: SuggestionModel,
    exercise: WorkoutExerciseModel,
    state: WorkoutUiState,
    onApply: () -> Unit,
): PillSpec {
    val measure = weightText(suggestion.weightKg, state.weightUnit)
    val weight = if (exercise.assisted) stringResource(R.string.workout_assistance_value, measure) else measure
    val name =
        stringResource(
            if (suggestion.changeKg < 0) R.string.workout_suggestion_less else R.string.workout_suggestion_more,
            weightText(abs(suggestion.changeKg), state.weightUnit),
            weight,
        )
    return PillSpec(
        meaning = FitnessMeaning.ProgressOnTrack,
        icon = DenzIcons.StatusProgress,
        name = name,
        detail = PillDetail(name, stringResource(R.string.workout_suggestion_detail)),
        text = name,
        onClick = onApply,
    )
}
