package dk.rohden.denz.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import dk.rohden.denz.exercises.ui.ExerciseChoice
import dk.rohden.denz.exercises.ui.ExerciseEditorViewModel
import dk.rohden.denz.exercises.ui.ExercisePickerSheet
import dk.rohden.denz.exercises.ui.ExercisePickerViewModel
import dk.rohden.denz.portable.ui.rememberShareSheet
import dk.rohden.denz.exercises.ui.ExerciseEditorRoute as ExerciseEditorScreenRoute

/** Where the screen below a closed editor finds the id that the new exercise got. */
private const val CREATED_EXERCISE_ID = "createdExerciseId"

/** An exercise that does not exist closes its editor. */
internal fun NavGraphBuilder.exerciseEditorDestination(
    navController: NavHostController,
    viewModelProvider: @Composable () -> ExerciseEditorViewModel,
) {
    composable<ExerciseEditorRoute> { entry ->
        val viewModel = viewModelProvider()
        if (viewModel.createsExercise) ReportCreatedExercise(navController, entry, viewModel)
        ExerciseEditorScreenRoute(
            viewModel = viewModel,
            onNavigateUp = { navController.popBackStack() },
            onMissing = { navController.popBackStack(entry.destination.id, inclusive = true) },
            onShare = rememberShareSheet(),
        )
    }
}

@Composable
private fun ReportCreatedExercise(
    navController: NavHostController,
    editor: NavBackStackEntry,
    viewModel: ExerciseEditorViewModel,
) {
    val opener = remember(editor) { navController.previousBackStackEntry }
    DisposableEffect(editor) {
        onDispose {
            // Not when only the activity is recreated.
            if (navController.currentBackStackEntry?.id != editor.id) {
                viewModel.flush()
                opener?.savedStateHandle?.set(CREATED_EXERCISE_ID, viewModel.exerciseId)
            }
        }
    }
}

/** The exercise picker as the screen [opener] shows it, with new exercises made in the editor of the same graph. */
@Composable
internal fun ExercisePicker(
    navController: NavHostController,
    opener: NavBackStackEntry,
    viewModelProvider: @Composable () -> ExercisePickerViewModel,
    onPick: (ExerciseChoice) -> Unit,
    onDismiss: () -> Unit,
) {
    val viewModel = viewModelProvider()
    val created by
        remember(opener) { opener.savedStateHandle.getStateFlow<String?>(CREATED_EXERCISE_ID, null) }
            .collectAsStateWithLifecycle()
    LaunchedEffect(created) {
        created?.let {
            opener.savedStateHandle[CREATED_EXERCISE_ID] = null
            viewModel.onCreated(it)
        }
    }
    ExercisePickerSheet(
        viewModel = viewModel,
        onPick = onPick,
        onNewExercise = {
            navController.navigate(
                ExerciseEditorRoute(initialMovement = it),
            ) { launchSingleTop = true }
        },
        onDismiss = onDismiss,
    )
}
