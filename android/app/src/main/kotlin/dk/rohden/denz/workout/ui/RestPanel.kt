package dk.rohden.denz.workout.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.window.core.layout.WindowSizeClass
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.setValuesText
import dk.rohden.denz.designsystem.theme.DenzMotion
import dk.rohden.denz.designsystem.theme.withTabularFigures
import dk.rohden.denz.designsystem.weightText
import dk.rohden.denz.domain.exercise.cooldownText
import dk.rohden.denz.domain.timer.RestClock
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.domain.units.UnitDefaults
import kotlinx.coroutines.delay
import java.time.Duration

const val REST_PANEL_TAG = "rest_panel"
const val REST_RING_TAG = "rest_ring"

/** The part of the ring that is filled, updated once a second. */
val RestRingFraction = SemanticsPropertyKey<Float>("RestRingFraction")

private const val MILLIS_PER_SECOND = 1_000L
private const val SECONDS_PER_MINUTE = 60
private const val LARGE_FONT_SCALE = 1.3f
private val RingSize = 240.dp
private val LargeFontRingSize = 168.dp
private val LowWindowRingSize = 104.dp

/** The panel while a rest runs, and on its way out after it. */
@Composable
internal fun RestPanelSlot(
    rest: RestModel?,
    units: UnitDefaults,
    callbacks: WorkoutCallbacks,
    modifier: Modifier = Modifier,
) {
    var last by remember { mutableStateOf(rest) }
    SideEffect { if (rest != null) last = rest }
    AnimatedVisibility(
        visible = rest != null,
        modifier = modifier,
        enter = EnterTransition.None,
        exit = fadeOut(DenzMotion.ComponentFloat) + shrinkVertically(tween(DenzMotion.COMPONENT_MILLIS)),
    ) {
        (rest ?: last)?.let { RestPanel(it, units, callbacks) }
    }
}

/** The ring, the time left, what comes next and the two things that can be done about a rest. */
@Composable
private fun RestPanel(
    rest: RestModel,
    units: UnitDefaults,
    callbacks: WorkoutCallbacks,
) {
    val seconds by secondsLeft(rest.timer, callbacks.restMillisLeft)
    val spokenTime = spokenDuration(seconds)
    val left = stringResource(R.string.workout_rest_left, spokenTime)
    val description =
        rest.next?.let { stringResource(R.string.workout_rest_with_next, left, spokenNext(it)) } ?: left
    val lowWindow =
        !currentWindowAdaptiveInfoV2()
            .windowSizeClass
            .isHeightAtLeastBreakpoint(WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND)
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .testTag(REST_PANEL_TAG)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(horizontal = 24.dp, vertical = 8.dp),
    ) {
        val largest =
            when {
                lowWindow -> LowWindowRingSize
                LocalDensity.current.fontScale > LARGE_FONT_SCALE -> LargeFontRingSize
                else -> RingSize
            }
        val ringSize = min(largest, maxWidth / 2)
        val ring = @Composable { RestRing(rest.timer, seconds, ringSize, callbacks.restMillisLeft) }
        val nextAlign = if (lowWindow) TextAlign.Start else TextAlign.Center
        val next = @Composable { rest.next?.let { NextLine(it, units, nextAlign) } }
        val buttons = @Composable { RestButtons(callbacks) }
        if (lowWindow) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ring()
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    buttons()
                    next()
                }
            }
        } else {
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ring()
                next()
                buttons()
            }
        }
    }
}

@Composable
private fun RestRing(
    timer: RestTimer,
    seconds: Int,
    size: Dp,
    millisLeft: (RestTimer) -> Long,
) {
    val fraction = rememberFraction(timer, millisLeft)
    val shown = seconds.toFloat() / timer.lengthSeconds
    Box(
        Modifier
            .size(size)
            .testTag(REST_RING_TAG)
            .semantics { this[RestRingFraction] = shown },
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(
            progress = { fraction.value },
            modifier = Modifier.fillMaxSize().clearAndSetSemantics {},
            strokeWidth = 8.dp,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            gapSize = 0.dp,
        )
        BasicText(
            text = cooldownText(seconds),
            modifier = Modifier.padding(horizontal = 16.dp),
            style =
                MaterialTheme.typography.displayMedium
                    .withTabularFigures()
                    .copy(color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center),
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 45.sp),
        )
    }
}

/** Follows the frames, and is read while drawing only, so that the ring moves without recomposing anything. */
@Composable
private fun rememberFraction(
    timer: RestTimer,
    millisLeft: (RestTimer) -> Long,
): State<Float> {
    val read by rememberUpdatedState(millisLeft)

    fun now() = read(timer) / (timer.lengthSeconds * MILLIS_PER_SECOND).toFloat()

    val fraction = remember(timer) { mutableFloatStateOf(now()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(timer, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                withInfiniteAnimationFrameMillis { fraction.floatValue = now() }
            }
        }
    }
    return fraction
}

/** The whole seconds left, which change exactly when a second of the rest has passed. */
@Composable
internal fun secondsLeft(
    timer: RestTimer,
    millisLeft: (RestTimer) -> Long,
): State<Int> {
    val read by rememberUpdatedState(millisLeft)
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    fun whole(millis: Long) = RestClock.wholeSeconds(Duration.ofMillis(millis))

    return produceState(whole(millisLeft(timer)), timer, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val left = read(timer)
                value = whole(left)
                delay(if (left > 0) (left - 1) % MILLIS_PER_SECOND + 1 else MILLIS_PER_SECOND)
            }
        }
    }
}

@Composable
private fun NextLine(
    next: RestNext,
    units: UnitDefaults,
    textAlign: TextAlign,
) {
    val name = next.name ?: stringResource(R.string.workout_exercise_missing)
    val position =
        next.setNumber?.let { stringResource(R.string.workout_rest_set_of, it, next.workingSets) }
            ?: stringResource(R.string.workout_warmup)
    val line =
        listOf(name, position, nextValues(next, units))
            .filter { it.isNotEmpty() }
            .joinToString(stringResource(R.string.workout_value_separator))
    Text(
        text = stringResource(R.string.workout_rest_next, line),
        style = MaterialTheme.typography.bodyLarge,
        textAlign = textAlign,
    )
}

/** Reps and weight are read as "8 × 60 kg", everything else as in the set rows. */
@Composable
private fun nextValues(
    next: RestNext,
    units: UnitDefaults,
): String {
    val values = next.values
    val reps = values.reps
    val kilograms = values.weightKg
    val onlyRepsAndWeight = values.distanceM == null && values.durationSeconds == null
    if (reps == null || kilograms == null || !onlyRepsAndWeight) return setValuesText(values, units, next.assisted)
    val measure = weightText(kilograms, units.weightUnit)
    val weight = if (next.assisted) stringResource(R.string.workout_assistance_value, measure) else measure
    return stringResource(R.string.workout_rest_reps_weight, reps, weight)
}

@Composable
private fun RestButtons(callbacks: WorkoutCallbacks) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        OutlinedButton(onClick = callbacks.onSkipRest, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.workout_rest_skip))
        }
        FilledTonalButton(onClick = callbacks.onExtendRest, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.workout_rest_extend))
        }
    }
}

/** Says once that a rest started and once that it is over, never the passing seconds. */
@Composable
internal fun RestAnnouncer(
    rest: RestModel?,
    modifier: Modifier = Modifier,
) {
    var announced by rememberSaveable { mutableStateOf<String?>(null) }
    // Not saved: a rest that ended while Denz was closed is not announced on reopening.
    var seenRunning by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    // Waits for the workout to show what comes next, which can arrive after the rest.
    val next = rest?.next?.takeIf { rest.timer.id != announced }
    val start =
        next?.let {
            stringResource(
                R.string.workout_rest_with_next,
                stringResource(R.string.workout_rest_started, spokenDuration(rest.timer.lengthSeconds)),
                spokenNext(it),
            )
        }
    val over = stringResource(R.string.workout_rest_over)
    LaunchedEffect(rest?.timer?.id, start) {
        if (rest != null) seenRunning = true
        if (rest == null && seenRunning && announced != null) {
            text = over
            announced = null
        } else if (start != null) {
            text = start
            announced = rest?.timer?.id
        }
    }
    Box(
        modifier.size(1.dp).semantics {
            liveRegion = LiveRegionMode.Polite
            if (text.isNotEmpty()) contentDescription = text
        },
    )
}

@Composable
private fun spokenDuration(seconds: Int): String {
    val minutes = seconds / SECONDS_PER_MINUTE
    val rest = seconds % SECONDS_PER_MINUTE
    val parts =
        listOfNotNull(
            minutes.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.exercise_cooldown_minutes, it, it) },
            rest.takeIf { it > 0 || minutes == 0 }?.let {
                pluralStringResource(R.plurals.exercise_cooldown_seconds, it, it)
            },
        )
    return parts.joinToString(" ")
}

@Composable
private fun spokenNext(next: RestNext): String {
    val name = next.name ?: stringResource(R.string.workout_exercise_missing)
    val position =
        next.setNumber?.let { stringResource(R.string.workout_rest_set_of_spoken, it, next.workingSets) }
            ?: stringResource(R.string.workout_warmup)
    return name + stringResource(R.string.workout_list_separator) + position
}
