package dk.rohden.denz.home.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.AutoFinishNote

@Composable
fun WorkoutEntryRoute(
    viewModel: WorkoutEntryViewModel,
    onOpenWorkout: (String) -> Unit,
    onOpenLog: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    WorkoutEntryCard(
        state = state,
        onResume = onOpenWorkout,
        modifier = modifier,
        onReview = {
            viewModel.markReviewed(it)
            onOpenLog(it)
        },
        onDismissReview = viewModel::markReviewed,
    )
}

/** Home's way back into a workout and its review notes until `home-current` replaces it. */
@Composable
fun WorkoutEntryCard(
    state: WorkoutEntryUiState,
    onResume: (String) -> Unit,
    modifier: Modifier = Modifier,
    onReview: (String) -> Unit = {},
    onDismissReview: (String) -> Unit = {},
) {
    val resume = state.resume
    if (!state.loaded || (resume == null && state.reviews.isEmpty())) return
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
        if (resume != null) {
            val what =
                resume.currentExercise?.let { stringResource(R.string.workout_name_and_exercise, resume.name, it) }
                    ?: resume.name
            Button(onClick = { onResume(resume.id) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.workout_resume, what))
            }
        }
        state.reviews.forEach { review ->
            AutoFinishNote(
                skippedExercises = review.skippedExercises,
                onDismiss = { onDismissReview(review.workoutId) },
                modifier = Modifier.padding(top = 12.dp),
                onReview = { onReview(review.workoutId) },
            )
        }
    }
}
