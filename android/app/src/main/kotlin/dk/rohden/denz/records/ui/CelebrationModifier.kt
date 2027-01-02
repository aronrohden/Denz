package dk.rohden.denz.records.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dk.rohden.denz.designsystem.theme.DenzMotion
import kotlinx.coroutines.launch

private val PulseWidth = 4.dp

/** How far the celebration of a new record has come. */
@Stable
class Celebration internal constructor(
    playing: Boolean,
) {
    internal val scale = Animatable(if (playing) DenzMotion.CELEBRATION_SCALE else 1f)
    internal val pulse = Animatable(0f)
}

/** One scale-up and then one pulse of the outline, when [playing] becomes true. */
@Composable
fun rememberCelebration(
    playing: Boolean,
    pulseInMillis: Int = DenzMotion.CELEBRATION_SETTLE_MILLIS / 2,
    pulseOutMillis: Int = DenzMotion.CELEBRATION_SETTLE_MILLIS / 2,
): Celebration {
    val celebration = remember { Celebration(playing) }
    LaunchedEffect(playing) {
        // Also what ends a celebration that is cut short.
        celebration.scale.snapTo(if (playing) DenzMotion.CELEBRATION_SCALE else 1f)
        celebration.pulse.snapTo(0f)
        if (!playing) return@LaunchedEffect
        // Both are started at once and the pulse waits for the scale-up, so that they are seen one after the other
        // and no frame between them adds to the time.
        launch {
            celebration.scale.animateTo(
                1f,
                tween(DenzMotion.CELEBRATION_MILLIS, easing = DenzMotion.EmphasizedDecelerate),
            )
        }
        celebration.pulse.animateTo(
            0f,
            keyframes {
                durationMillis = DenzMotion.CELEBRATION_MILLIS + pulseInMillis + pulseOutMillis
                0f at DenzMotion.CELEBRATION_MILLIS using DenzMotion.EmphasizedDecelerate
                1f at DenzMotion.CELEBRATION_MILLIS + pulseInMillis using DenzMotion.EmphasizedAccelerate
            },
        )
    }
    return celebration
}

/** The scale-up of [celebration] without its outline. */
fun Modifier.celebrationScale(celebration: Celebration): Modifier =
    graphicsLayer {
        scaleX = celebration.scale.value
        scaleY = celebration.scale.value
    }

/** Draws [celebration] in [color]. Nothing is composed or laid out again for it. */
fun Modifier.celebration(
    celebration: Celebration,
    color: Color,
    cornerRadius: Dp,
): Modifier =
    celebrationScale(celebration).drawWithContent {
        drawContent()
        val pulse = celebration.pulse.value
        if (pulse > 0f) {
            drawRoundRect(
                color = color,
                alpha = pulse,
                cornerRadius = CornerRadius(cornerRadius.toPx()),
                style = Stroke(PulseWidth.toPx()),
            )
        }
    }
