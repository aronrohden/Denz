package dk.rohden.denz.designsystem.theme

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally

object DenzMotion {
    const val NAVIGATION_MILLIS = 250
    const val TOP_LEVEL_SWITCH_MILLIS = 200
    const val COMPONENT_MILLIS = 150
    const val PREDICTIVE_BACK_SCALE = 0.9f
    const val CELEBRATION_MILLIS = 300
    const val CELEBRATION_SETTLE_MILLIS = 200
    const val CELEBRATION_SCALE = 0.92f

    private const val SLIDE_DIVISOR = 10
    private const val FADE_THROUGH_OUT_MILLIS = TOP_LEVEL_SWITCH_MILLIS * 2 / 5
    private const val FADE_THROUGH_IN_MILLIS = TOP_LEVEL_SWITCH_MILLIS - FADE_THROUGH_OUT_MILLIS

    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    val ComponentFloat: TweenSpec<Float> = tween(COMPONENT_MILLIS, easing = EmphasizedDecelerate)

    val ForwardEnter: EnterTransition = fadeAndSlideIn(from = 1)
    val ForwardExit: ExitTransition = fadeAndSlideOut(to = -1)
    val BackEnter: EnterTransition = fadeAndSlideIn(from = -1)
    val BackExit: ExitTransition = fadeAndSlideOut(to = 1)

    val PredictiveBackEnter: EnterTransition = EnterTransition.None
    val PredictiveBackExit: ExitTransition =
        scaleOut(tween(NAVIGATION_MILLIS, easing = EmphasizedAccelerate), targetScale = PREDICTIVE_BACK_SCALE) +
            slideOutHorizontally(tween(NAVIGATION_MILLIS, easing = EmphasizedAccelerate)) { it / SLIDE_DIVISOR }

    val TopLevelEnter: EnterTransition =
        fadeIn(tween(FADE_THROUGH_IN_MILLIS, delayMillis = FADE_THROUGH_OUT_MILLIS, easing = EmphasizedDecelerate))
    val TopLevelExit: ExitTransition = fadeOut(tween(FADE_THROUGH_OUT_MILLIS, easing = EmphasizedAccelerate))

    private fun fadeAndSlideIn(from: Int): EnterTransition =
        fadeIn(tween(NAVIGATION_MILLIS, easing = EmphasizedDecelerate)) +
            slideInHorizontally(tween(NAVIGATION_MILLIS, easing = EmphasizedDecelerate)) { from * it / SLIDE_DIVISOR }

    private fun fadeAndSlideOut(to: Int): ExitTransition =
        fadeOut(tween(NAVIGATION_MILLIS, easing = EmphasizedAccelerate)) +
            slideOutHorizontally(tween(NAVIGATION_MILLIS, easing = EmphasizedAccelerate)) { to * it / SLIDE_DIVISOR }
}
