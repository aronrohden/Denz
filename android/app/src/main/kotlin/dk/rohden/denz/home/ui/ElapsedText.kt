package dk.rohden.denz.home.ui

import android.text.format.DateUtils
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.spokenDuration
import dk.rohden.denz.designsystem.theme.withTabularFigures
import dk.rohden.denz.domain.exercise.cooldownText
import dk.rohden.denz.domain.timer.RestClock
import dk.rohden.denz.domain.timer.RestTimer
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant

private const val MILLIS_PER_SECOND = 1_000L
private const val SECONDS_PER_MINUTE = 60
private const val SPOKEN_REST_STEP_SECONDS = 15

/** The time since [startedAt], its own scope so that the passing seconds recompose only this text. */
@Composable
internal fun ElapsedText(
    startedAt: Instant,
    elapsedMillis: (Instant) -> Long,
    modifier: Modifier = Modifier,
) {
    val seconds by everySecond(startedAt) {
        val millis = elapsedMillis(startedAt)
        millis / MILLIS_PER_SECOND to MILLIS_PER_SECOND - millis % MILLIS_PER_SECOND
    }
    // Only whole minutes are spoken, so that a screen reader has nothing new to say every second.
    val minutes = (seconds - seconds % SECONDS_PER_MINUTE).toInt()
    val description = stringResource(R.string.home_active_elapsed, LocalResources.current.spokenDuration(minutes))
    Text(
        text = DateUtils.formatElapsedTime(seconds),
        style = MaterialTheme.typography.displaySmall.withTabularFigures(),
        modifier = modifier.semantics { contentDescription = description },
    )
}

/** What is left of [timer], and nothing once it is over. Its own scope, as [ElapsedText]. */
@Composable
internal fun RestCountdown(
    timer: RestTimer,
    millisLeft: (RestTimer) -> Long,
    modifier: Modifier = Modifier,
) {
    val seconds by everySecond(timer) {
        val left = millisLeft(timer)
        val wait = if (left > 0) (left - 1) % MILLIS_PER_SECOND + 1 else MILLIS_PER_SECOND
        RestClock.wholeSeconds(Duration.ofMillis(left)).toLong() to wait
    }
    if (seconds <= 0) return
    val spoken = (seconds.toInt() + SPOKEN_REST_STEP_SECONDS - 1) / SPOKEN_REST_STEP_SECONDS * SPOKEN_REST_STEP_SECONDS
    val description = stringResource(R.string.workout_rest_left, LocalResources.current.spokenDuration(spoken))
    Text(
        text = stringResource(R.string.workout_rest_slot, cooldownText(seconds.toInt())),
        style = MaterialTheme.typography.titleLarge.withTabularFigures(),
        modifier = modifier.semantics { contentDescription = description },
    )
}

/** Follows [read], which gives a number of seconds and the milliseconds until it changes, while on screen. */
@Composable
private fun everySecond(
    key: Any,
    read: () -> Pair<Long, Long>,
): State<Long> {
    val latest by rememberUpdatedState(read)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return produceState(read().first, key, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val (seconds, wait) = latest()
                value = seconds
                delay(wait)
            }
        }
    }
}
