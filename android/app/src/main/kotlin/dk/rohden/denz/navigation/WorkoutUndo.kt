package dk.rohden.denz.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.data.workout.ClosedWorkouts
import dk.rohden.denz.designsystem.AppUndo
import dk.rohden.denz.designsystem.LocalAppUndo
import dk.rohden.denz.designsystem.UndoPrompt

/** Offers every screen below to undo the workout finished or discarded last. */
@Composable
fun ProvideWorkoutUndo(
    closedWorkouts: ClosedWorkouts,
    content: @Composable () -> Unit,
) {
    val closed by closedWorkouts.undoable.collectAsStateWithLifecycle()
    val undo =
        closed?.let {
            val message = if (it.discarded) R.string.workout_discarded else R.string.workout_finished
            AppUndo(UndoPrompt(it.id, message, it.name), closedWorkouts::undo, closedWorkouts::dismiss)
        }
    CompositionLocalProvider(LocalAppUndo provides undo, content = content)
}
