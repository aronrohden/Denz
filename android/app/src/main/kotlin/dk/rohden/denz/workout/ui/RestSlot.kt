package dk.rohden.denz.workout.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.theme.withTabularFigures
import dk.rohden.denz.domain.exercise.cooldownText
import dk.rohden.denz.domain.timer.RestTimer

/** The countdown in the mini workout bar, its own scope so that the passing seconds recompose only this text. */
@Composable
fun RestSlot(
    timer: RestTimer,
    millisLeft: (RestTimer) -> Long,
    modifier: Modifier = Modifier,
) {
    val seconds by secondsLeft(timer, millisLeft)
    Text(
        text = stringResource(R.string.workout_rest_slot, cooldownText(seconds)),
        style = MaterialTheme.typography.titleSmall.withTabularFigures(),
        modifier = modifier,
    )
}
