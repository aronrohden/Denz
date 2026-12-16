package dk.rohden.denz.designsystem

import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Velocity
import dk.rohden.denz.designsystem.theme.DenzMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

interface BottomBarControl {
    val hidden: Boolean

    fun hide()

    fun show()
}

// Design D9: each screen's DenzScaffold reports scrolling to the navigation scaffold that wraps the NavHost.
@Suppress("CompositionLocalAllowlist")
val LocalBottomBarControl =
    staticCompositionLocalOf<BottomBarControl> {
        object : BottomBarControl {
            override val hidden = false

            override fun hide() = Unit

            override fun show() = Unit
        }
    }

// Design D9: scrollable content inside a DenzScaffold shows its bars when it reaches its top.
@Suppress("CompositionLocalAllowlist")
internal val LocalBarsScrollCoordinator = staticCompositionLocalOf<BarsScrollCoordinator?> { null }

@Composable
internal fun ShowBarsAtContentTop(state: ScrollableState) {
    val coordinator = LocalBarsScrollCoordinator.current ?: return
    LaunchedEffect(state, coordinator) {
        snapshotFlow { state.canScrollBackward }.collect { canScrollBackward ->
            if (!canScrollBackward) coordinator.showBarsIfHidden()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
internal class BarsScrollCoordinator(
    private val topBar: TopAppBarState,
    private val bottomBar: BottomBarControl,
    private val scope: CoroutineScope,
    private val thresholdPx: Float,
    private val isSuppressed: () -> Boolean,
) : NestedScrollConnection {
    private var downwardDistance = 0f
    private var topBarAnimation: Job? = null

    override fun onPreScroll(
        available: Offset,
        source: NestedScrollSource,
    ): Offset {
        if (isSuppressed()) return Offset.Zero
        topBarAnimation?.cancel()
        if (available.y < 0f) {
            downwardDistance -= available.y
            if (downwardDistance > thresholdPx && !bottomBar.hidden) bottomBar.hide()
        } else if (available.y > 0f) {
            downwardDistance = 0f
            if (bottomBar.hidden) bottomBar.show()
        }
        return Offset.Zero
    }

    override suspend fun onPostFling(
        consumed: Velocity,
        available: Velocity,
    ): Velocity {
        val partlyHidden = topBar.heightOffset < 0f && topBar.heightOffset > topBar.heightOffsetLimit
        if (!isSuppressed() && partlyHidden) {
            animateTopBarTo(if (topBar.heightOffset < topBar.heightOffsetLimit / 2f) topBar.heightOffsetLimit else 0f)
        }
        return Velocity.Zero
    }

    fun showBarsIfHidden() {
        if (topBar.heightOffset < 0f || bottomBar.hidden) showBars()
    }

    fun showBars() {
        animateTopBarTo(0f)
        bottomBar.show()
    }

    fun showBarsAtOnce() {
        topBarAnimation?.cancel()
        topBar.heightOffset = 0f
        bottomBar.show()
    }

    private fun animateTopBarTo(target: Float) {
        topBarAnimation?.cancel()
        topBarAnimation =
            scope.launch {
                animate(topBar.heightOffset, target, animationSpec = DenzMotion.ComponentFloat) { offset, _ ->
                    topBar.heightOffset = offset
                }
            }
    }
}

internal fun Modifier.observeContentTaps(
    contentPadding: () -> PaddingValues,
    onTap: () -> Unit,
): Modifier =
    pointerInput(onTap) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (isInContentArea(down.position, contentPadding()) && awaitUpWithinTouchSlop(down)) onTap()
        }
    }

private fun AwaitPointerEventScope.isInContentArea(
    position: Offset,
    contentPadding: PaddingValues,
): Boolean =
    position.y in
        contentPadding.calculateTopPadding().toPx()..(size.height - contentPadding.calculateBottomPadding().toPx())

private suspend fun AwaitPointerEventScope.awaitUpWithinTouchSlop(down: PointerInputChange): Boolean {
    var change: PointerInputChange? = down
    while (change != null && !change.changedToUpIgnoreConsumed()) {
        if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) return false
        change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
    }
    return change != null
}
