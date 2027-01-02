package dk.rohden.denz.home.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dk.rohden.denz.data.workout.PendingReview
import dk.rohden.denz.designsystem.AutoFinishNote
import dk.rohden.denz.designsystem.DenzIcons

private const val NAME_LINES = 3

@Composable
internal fun ReviewNote(
    review: PendingReview,
    actions: HomeWorkoutActions,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, top = 16.dp, end = 16.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(DenzIcons.Warning.drawable), contentDescription = null, Modifier.size(24.dp))
                Text(
                    text = review.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = NAME_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            AutoFinishNote(
                skippedExercises = review.skippedExercises,
                onDismiss = { actions.onDismissReview(review.workoutId) },
                modifier = Modifier.padding(top = 4.dp),
                onReview = { actions.onReview(review.workoutId) },
                reviewButton = true,
            )
        }
    }
}
