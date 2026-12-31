package dk.rohden.denz.designsystem

import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.domain.workout.SetProgress

/** Each status has its own shape, so it never depends on the colour. */
@Composable
fun SetStatusIcon(
    status: SetProgress,
    modifier: Modifier = Modifier,
) = when (status) {
    SetProgress.PENDING -> StatusShape(ExerciseStatus.PENDING, modifier)
    SetProgress.CURRENT -> StatusShape(ExerciseStatus.CURRENT, modifier)
    SetProgress.COMPLETED -> StatusShape(ExerciseStatus.COMPLETED, modifier)
    SetProgress.SKIPPED -> StatusShape(ExerciseStatus.SKIPPED, modifier)
}

@Composable
fun ExerciseStatusIcon(
    status: ExerciseStatus,
    modifier: Modifier = Modifier,
) = StatusShape(status, modifier)

@Composable
private fun StatusShape(
    status: ExerciseStatus,
    modifier: Modifier = Modifier,
) {
    val (icon, label) =
        when (status) {
            ExerciseStatus.PENDING -> DenzIcons.SchedulePlanned to R.string.workout_status_pending
            ExerciseStatus.CURRENT -> DenzIcons.ScheduleToday to R.string.workout_status_current
            ExerciseStatus.COMPLETED -> DenzIcons.StatusGoalAchieved to R.string.workout_status_completed
            ExerciseStatus.PARTIAL -> DenzIcons.StatusPartial to R.string.workout_status_partial
            ExerciseStatus.SKIPPED -> DenzIcons.ScheduleSkipped to R.string.workout_status_skipped
        }
    val tint =
        when (status) {
            ExerciseStatus.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant
            ExerciseStatus.CURRENT -> MaterialTheme.colorScheme.primary
            ExerciseStatus.COMPLETED -> DenzTheme.semanticColors.goalAchieved
            ExerciseStatus.PARTIAL -> MaterialTheme.colorScheme.tertiary
            ExerciseStatus.SKIPPED -> DenzTheme.semanticColors.missed
        }
    Icon(painterResource(icon.drawable), contentDescription = stringResource(label), modifier = modifier, tint = tint)
}
