package dk.rohden.denz.workout.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.PeekSheetScaffold
import dk.rohden.denz.designsystem.ProgressStrip
import dk.rohden.denz.designsystem.ProgressStripHeight
import dk.rohden.denz.designsystem.StripToggle
import dk.rohden.denz.domain.exercise.ExerciseName

/**
 * [content] with the progress strip below it, which expands into the exercise list on a tap or a swipe. Back
 * collapses the list first. [content] is given the room the strip takes.
 */
@Composable
internal fun ExerciseSheet(
    state: WorkoutUiState,
    callbacks: WorkoutCallbacks,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
    editing: String?,
    onToggleSet: (String) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (PaddingValues) -> Unit,
) {
    val shown = state.exercises.isNotEmpty()
    PeekSheetScaffold(
        peekHeight = if (shown) ProgressStripHeight else 0.dp,
        sheetContent = { sheet ->
            if (shown) {
                Column(Modifier.fillMaxSize()) {
                    ProgressStrip(
                        statuses = state.exercises.map { it.status },
                        modifier = callbacks.celebratedBadge.coverModifier,
                        description = progressSummary(state.exercises),
                        toggle =
                            StripToggle(
                                stringResource(
                                    if (sheet.expanded) {
                                        R.string.workout_hide_exercises
                                    } else {
                                        R.string.workout_show_exercises
                                    },
                                ),
                                if (sheet.expanded) sheet.collapse else sheet.expand,
                            ),
                    )
                    // Below the screen while collapsed, where a screen reader must not find it.
                    ExerciseList(
                        state = state,
                        callbacks = callbacks,
                        exerciseTitle = exerciseTitle,
                        editing = editing,
                        onToggleSet = onToggleSet,
                        onLeave = sheet.collapse,
                        modifier = if (sheet.expanded) Modifier else Modifier.clearAndSetSemantics {},
                    )
                }
            }
        },
        modifier = modifier,
        content = content,
    )
}
