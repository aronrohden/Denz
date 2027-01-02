package dk.rohden.denz.workout.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.theme.DenzMotion
import dk.rohden.denz.records.ui.PbBadge
import kotlinx.coroutines.delay

const val BRIEF_BADGE_TAG = "workout_brief_badge"

// How long it can be read, which is no movement and so is not shortened with the animations.
private const val BRIEF_BADGE_MILLIS = 2_000L

// The list has come to rest long before, also when it scrolls to the next set.
private const val MAX_SETTLE_FRAMES = 60
private const val IN_CELEBRATION_MILLIS = DenzMotion.CELEBRATION_MILLIS + DenzMotion.CELEBRATION_SETTLE_MILLIS
private val CornerSize = 16.dp
private val Elevation = 6.dp

/** Where the badge of the celebrated set is, and whether the brief badge takes its place. */
@Stable
class CelebratedBadge {
    private val badges = mutableMapOf<String, MutableSet<LayoutCoordinates>>()
    private var cover: LayoutCoordinates? = null

    /** The celebration that the brief badge plays. */
    internal var briefId by mutableStateOf<Long?>(null)
    internal val alpha = Animatable(1f)

    /** To be put on what covers the sets below its top edge. */
    internal val coverModifier: Modifier = Modifier.onGloballyPositioned { cover = it }

    internal fun saw(
        setId: String,
        badge: LayoutCoordinates,
    ) {
        badges.getOrPut(setId, ::mutableSetOf).add(badge)
    }

    internal fun isOnSet(
        celebration: PbCelebration?,
        setId: String,
    ): Boolean = celebration?.setId == setId && celebration.id != briefId

    private fun bounds(setId: String): List<Pair<Rect, Int>> =
        badges[setId].orEmpty().filter { it.isAttached }.map { it.boundsInRoot() to it.size.height }

    /** Returns once the badge of [setId] stays where it is. */
    internal suspend fun settle(setId: String) {
        var last = bounds(setId)
        var frames = 0
        do {
            val before = last
            withFrameNanos {}
            last = bounds(setId)
        } while (last != before && ++frames < MAX_SETTLE_FRAMES)
    }

    /** Whether at least half of a badge of [setId] is on the screen and not covered. */
    internal fun sees(setId: String): Boolean {
        val coveredFrom = cover?.takeIf { it.isAttached }?.boundsInRoot()?.top ?: Float.MAX_VALUE
        return bounds(setId).any { (shown, height) ->
            !shown.isEmpty && shown.height * 2 >= height && shown.center.y < coveredFrom
        }
    }
}

/** To be put on the badge of [setId] while it is the one to celebrate on. */
internal fun Modifier.sighted(
    badge: CelebratedBadge,
    setId: String,
): Modifier = onGloballyPositioned { badge.saw(setId, it) }

/**
 * Gives the extra haptic of a new record, decides which badge celebrates it and ends the celebration once it is over.
 */
@Composable
internal fun CelebrateNewRecord(
    state: WorkoutUiState,
    badge: CelebratedBadge,
    onEnd: (Long) -> Unit,
) {
    val view = LocalView.current
    val haptics by rememberUpdatedState(state.setDoneHaptics)
    val celebration by rememberUpdatedState(state.pbCelebration)
    val end by rememberUpdatedState(onEnd)
    val id = state.pbCelebration?.id
    LaunchedEffect(id) {
        val setId = celebration?.setId
        if (id == null || setId == null) return@LaunchedEffect
        if (haptics) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        // The list moves to the next set and the rest panel comes in.
        delay(DenzMotion.COMPONENT_MILLIS.toLong())
        badge.settle(setId)
        if (badge.sees(setId)) {
            delay((IN_CELEBRATION_MILLIS - DenzMotion.COMPONENT_MILLIS).toLong())
        } else {
            badge.alpha.snapTo(1f)
            badge.briefId = id
            delay(BRIEF_BADGE_MILLIS)
            badge.alpha.animateTo(0f, tween(DenzMotion.COMPONENT_MILLIS, easing = DenzMotion.EmphasizedAccelerate))
        }
        end(id)
    }
}

/**
 * The badge of a set that is out of view, with the name of its exercise. It takes no touches, as nothing in it asks for
 * any, and a screen reader hears of the record elsewhere.
 */
@Composable
internal fun BriefBadge(
    celebration: PbCelebration?,
    badge: CelebratedBadge,
    modifier: Modifier = Modifier,
) {
    if (celebration == null || celebration.id != badge.briefId) return
    val shape = RoundedCornerShape(CornerSize)
    key(celebration.id) {
        Column(
            modifier =
                modifier
                    .padding(horizontal = 24.dp, vertical = 8.dp)
                    .clearAndSetSemantics { testTag = BRIEF_BADGE_TAG }
                    .graphicsLayer { alpha = badge.alpha.value }
                    .shadow(Elevation, shape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest, shape)
                    .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                PbBadge(celebration.record.type, celebration.convention, celebrating = true)
                Text(
                    text = celebration.exerciseName ?: stringResource(R.string.workout_exercise_missing),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
