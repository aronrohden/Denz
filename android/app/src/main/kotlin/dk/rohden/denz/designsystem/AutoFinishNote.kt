package dk.rohden.denz.designsystem

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R

/** The note on an auto-finished workout, until it is reviewed or dismissed. [onReview] is null on its own log. */
@Composable
fun AutoFinishNote(
    skippedExercises: Int,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onReview: (() -> Unit)? = null,
    /** Gives Review a button of its own, beside Dismiss, where the text is not what is tapped. */
    reviewButton: Boolean = false,
) {
    Column(modifier.fillMaxWidth()) {
        Text(
            text =
                pluralStringResource(R.plurals.workout_auto_finished_review, skippedExercises, skippedExercises),
            style = MaterialTheme.typography.bodyLarge,
            modifier =
                if (onReview == null || reviewButton) {
                    Modifier
                } else {
                    Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button, onClick = onReview)
                        .heightIn(min = 48.dp)
                        .wrapContentHeight()
                },
        )
        FlowRow(Modifier.align(Alignment.End)) {
            if (reviewButton && onReview != null) {
                TextButton(onClick = onReview) { Text(stringResource(R.string.workout_auto_finished_review_action)) }
            }
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.workout_auto_finished_dismiss)) }
        }
    }
}
