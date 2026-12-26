package dk.rohden.denz.exercises.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import dk.rohden.denz.domain.exercise.ExerciseName

/**
 * An exercise's name where there is room for it: the variations and equipment above the more prominent movement, both
 * wrapping. A screen reader reads the full name as one text.
 */
@Composable
fun ExerciseTitle(
    name: ExerciseName,
    modifier: Modifier = Modifier,
) {
    Column(modifier.clearAndSetSemantics { contentDescription = name.full }) {
        if (name.setup.isNotEmpty()) {
            Text(
                text = name.setup,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Text(
            text = name.movement,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** An exercise's name where only one line fits. It is only ever shortened at its end, so the equipment stays. */
@Composable
fun ExerciseNameLine(
    name: ExerciseName,
    modifier: Modifier = Modifier,
) {
    Text(
        text = name.full,
        modifier = modifier,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
