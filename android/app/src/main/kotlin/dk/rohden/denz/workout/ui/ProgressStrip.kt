package dk.rohden.denz.workout.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.ExerciseStatusIcon
import dk.rohden.denz.designsystem.exerciseStatusColor
import dk.rohden.denz.domain.workout.ExerciseStatus

const val PROGRESS_STRIP_TAG = "workout_progress_strip"

internal val ProgressStripHeight = 48.dp

private val IconHeight = 16.dp
private val BarHeight = 6.dp
private val CurrentBarHeight = 12.dp

/**
 * One segment per exercise, each told apart by its icon and the shape of its bar, the current one by the taller bar.
 * A screen reader reads it as one summary.
 */
@Composable
internal fun ProgressStrip(
    exercises: List<WorkoutExerciseModel>,
    toggleLabel: String,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val summary = progressSummary(exercises)
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .testTag(PROGRESS_STRIP_TAG)
                .clickable(onClickLabel = toggleLabel, onClick = onToggle)
                .semantics { contentDescription = summary }
                .height(ProgressStripHeight)
                .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        exercises.forEachIndexed { index, exercise ->
            Column(
                modifier = Modifier.weight(1f).testTag("progress_segment_${index}_${exercise.status.name}"),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ExerciseStatusIcon(exercise.status, Modifier.fillMaxWidth().height(IconHeight), decorative = true)
                SegmentBar(exercise.status)
            }
        }
    }
}

@Composable
private fun SegmentBar(status: ExerciseStatus) {
    val color = exerciseStatusColor(status)
    val height = if (status == ExerciseStatus.CURRENT) CurrentBarHeight else BarHeight
    Canvas(Modifier.fillMaxWidth().height(height)) {
        val corner = CornerRadius(2.dp.toPx())
        val line = 1.dp.toPx()
        val inset = Offset(line / 2, line / 2)
        val inner = Size(size.width - line, size.height - line)
        when (status) {
            ExerciseStatus.CURRENT, ExerciseStatus.COMPLETED -> {
                drawRoundRect(color, cornerRadius = corner)
            }

            ExerciseStatus.PARTIAL -> {
                drawRoundRect(color, inset, inner, corner, Stroke(line))
                drawRect(color, size = Size(size.width / 2, size.height))
            }

            ExerciseStatus.SKIPPED -> {
                val dash = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx()))
                val middle = size.height / 2
                drawLine(color, Offset(0f, middle), Offset(size.width, middle), 2.dp.toPx(), pathEffect = dash)
            }

            ExerciseStatus.PENDING -> {
                drawRoundRect(color, inset, inner, corner, Stroke(line))
            }
        }
    }
}

@Composable
private fun progressSummary(exercises: List<WorkoutExerciseModel>): String {
    val counts = exercises.groupingBy { it.status }.eachCount()
    val summary =
        stringResource(
            R.string.workout_progress_summary,
            counts[ExerciseStatus.COMPLETED] ?: 0,
            counts[ExerciseStatus.PARTIAL] ?: 0,
            counts[ExerciseStatus.SKIPPED] ?: 0,
            counts[ExerciseStatus.PENDING] ?: 0,
        )
    val current = exercises.firstOrNull { it.status == ExerciseStatus.CURRENT } ?: return summary
    val name = current.name?.full ?: stringResource(R.string.workout_exercise_missing)
    return stringResource(R.string.workout_progress_current, summary, name)
}
