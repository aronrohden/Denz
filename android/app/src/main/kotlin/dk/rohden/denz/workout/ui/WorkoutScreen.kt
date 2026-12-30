package dk.rohden.denz.workout.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.OverflowAction
import dk.rohden.denz.designsystem.labelResourceId
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.format.formatNumber
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.program.formatSetTime
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.WorkoutSet
import java.math.BigDecimal
import java.util.Locale

private const val WEIGHT_DIGITS = 2
private const val DISTANCE_DIGITS = 3
private const val METRES_PER_KILOMETRE = 1_000

@Composable
fun WorkoutRoute(
    viewModel: WorkoutViewModel,
    onNavigateUp: () -> Unit,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val leave by rememberUpdatedState(onNavigateUp)
    LaunchedEffect(state.gone) { if (state.gone) leave() }
    WorkoutScreen(
        state = state,
        onNavigateUp = onNavigateUp,
        onRename = viewModel::rename,
        exerciseTitle = exerciseTitle,
        modifier = modifier,
    )
}

@Composable
fun WorkoutScreen(
    state: WorkoutUiState,
    onNavigateUp: () -> Unit,
    onRename: (String) -> Unit,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
    modifier: Modifier = Modifier,
) {
    var renaming by rememberSaveable { mutableStateOf(false) }
    val rename = OverflowAction(stringResource(R.string.workout_rename)) { renaming = true }
    DenzScaffold(
        title = state.name,
        modifier = modifier,
        navigationIcon = {
            DenzIconButton(
                icon = DenzIcons.NavigateUp.drawable,
                label = stringResource(R.string.action_navigate_up),
                onClick = onNavigateUp,
            )
        },
        overflowActions = listOfNotNull(rename.takeIf { state.canRename }),
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxWidth(), contentPadding = padding) {
            if (state.loaded && state.exercises.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.workout_no_exercises),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                    )
                }
            }
            items(state.exercises, key = { it.id }) { exercise ->
                ExerciseSets(exercise, state, exerciseTitle)
            }
        }
        if (renaming) {
            RenameSheet(name = state.name, onRename = onRename, onDismiss = { renaming = false })
        }
    }
}

@Composable
private fun ExerciseSets(
    exercise: WorkoutExerciseModel,
    state: WorkoutUiState,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
        Column(Modifier.semantics { heading() }) {
            exercise.name?.let { exerciseTitle(it) }
                ?: Text(stringResource(R.string.workout_exercise_missing), style = MaterialTheme.typography.titleMedium)
        }
        var working = 0
        exercise.sets.forEach { set ->
            val label =
                if (set.kind == SetKind.Known.WARMUP) {
                    stringResource(R.string.workout_warmup)
                } else {
                    stringResource(R.string.workout_set_number, ++working)
                }
            SetLine(label, set, state)
        }
    }
}

/** The logged or typed values, and the plan's target where there is none. */
@Composable
private fun SetLine(
    label: String,
    set: WorkoutSet,
    state: WorkoutUiState,
) {
    val shown =
        SetValues(
            set.values.reps ?: set.targets.reps,
            set.values.weightKg ?: set.targets.weightKg,
            set.values.durationSeconds ?: set.targets.durationSeconds,
            set.values.distanceM ?: set.targets.distanceM,
        )
    val status =
        when (set.status) {
            SetStatus.Known.COMPLETED -> stringResource(R.string.workout_set_completed)
            SetStatus.Known.SKIPPED -> stringResource(R.string.workout_set_skipped)
            else -> null
        }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) {}) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        val values = valueTexts(shown, state, LocalRegionalSettings.current.locale) + listOfNotNull(status)
        if (values.isNotEmpty()) {
            Text(
                text = values.joinToString(stringResource(R.string.workout_value_separator)),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

@Composable
private fun valueTexts(
    values: SetValues,
    state: WorkoutUiState,
    locale: Locale,
): List<String> {
    val reps = values.reps?.let { pluralStringResource(R.plurals.workout_reps, it, it) }
    val weight =
        values.weightKg?.let {
            stringResource(
                R.string.program_measure,
                state.weightUnit.format(it, locale, WEIGHT_DIGITS),
                stringResource(state.weightUnit.labelResourceId),
            )
        }
    val distance = values.distanceM?.let { distanceText(it, state.distanceUnit, locale) }
    return listOfNotNull(reps, weight, distance, values.durationSeconds?.let(::formatSetTime))
}

/** Short distances are read in metres where the unit is kilometres. */
@Composable
private fun distanceText(
    metres: Double,
    unit: DistanceUnit,
    locale: Locale,
): String =
    if (unit == DistanceUnit.KM && metres < METRES_PER_KILOMETRE) {
        stringResource(
            R.string.program_measure,
            formatNumber(BigDecimal.valueOf(metres), locale, WEIGHT_DIGITS),
            stringResource(R.string.unit_m),
        )
    } else {
        stringResource(
            R.string.program_measure,
            unit.format(metres, locale, DISTANCE_DIGITS),
            stringResource(unit.labelResourceId),
        )
    }
