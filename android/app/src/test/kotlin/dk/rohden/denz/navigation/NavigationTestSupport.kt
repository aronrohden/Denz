package dk.rohden.denz.navigation

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.SemanticsNodeInteractionCollection
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DENZ_TAB_ROW_TAG
import dk.rohden.denz.exercises.ui.EXERCISE_FILTERS_TAG
import dk.rohden.denz.home.ui.HOME_VIEW_TOGGLE_TAG
import dk.rohden.denz.testing.string

// A screen's own tabs, filters and view picker are selectable too, and are not navigation items.
private val isNavigationItem =
    isSelectable() and
        !hasTestTag("calendar_view_month") and
        !hasTestTag("calendar_view_list") and
        !hasAnyAncestor(hasTestTag(DENZ_TAB_ROW_TAG)) and
        !hasAnyAncestor(hasTestTag(EXERCISE_FILTERS_TAG)) and
        !hasAnyAncestor(hasTestTag(HOME_VIEW_TOGGLE_TAG))

fun SemanticsNodeInteractionsProvider.navigationItems(): SemanticsNodeInteractionCollection =
    onAllNodes(isNavigationItem)

fun SemanticsNodeInteractionsProvider.navigationItem(
    @StringRes label: Int,
): SemanticsNodeInteraction = onNode(isNavigationItem and hasText(string(label)))

fun SemanticsNodeInteractionsProvider.planTab(
    @StringRes label: Int,
): SemanticsNodeInteraction =
    onNode(isSelectable() and hasText(string(label)) and hasAnyAncestor(hasTestTag(DENZ_TAB_ROW_TAG)))

/** The tab, scrolled into view when the tab row scrolls. */
fun SemanticsNodeInteractionsProvider.showPlanTab(
    @StringRes label: Int,
): SemanticsNodeInteraction {
    val scrolls =
        onAllNodes(
            hasScrollAction() and hasAnyAncestor(hasTestTag(DENZ_TAB_ROW_TAG)),
        ).fetchSemanticsNodes().isNotEmpty()
    return planTab(label).also { if (scrolls) it.performScrollTo() }
}

/** Opens Plan, which starts on Calendar, and goes to its Exercises tab. */
fun SemanticsNodeInteractionsProvider.openPlanExercises() {
    navigationItem(R.string.plan_title).performSemanticsAction(SemanticsActions.OnClick)
    showPlanTab(R.string.plan_tab_exercises).performClick()
}

inline fun <reified T : Any> NavHostController.countInBackStack(): Int =
    currentBackStack.value.count { it.destination.hasRoute<T>() }

enum class NavigationLayout { Bar, Rail }

const val NAVIGATION_WINDOW_TAG = "navigation-window"

fun SemanticsNodeInteractionsProvider.navigationLayout(): NavigationLayout {
    val items = navigationItems().fetchSemanticsNodes().map { it.boundsInRoot }
    val sameTop = items.all { it.top == items.first().top }
    val sameLeft = items.all { it.left == items.first().left }
    return when {
        sameTop && !sameLeft -> NavigationLayout.Bar
        sameLeft && !sameTop -> NavigationLayout.Rail
        else -> error("Navigation items form neither a row nor a column: $items")
    }
}

@Composable
fun WithWindowSize(
    widthDp: Int,
    heightDp: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val windowInfo = LocalWindowInfo.current
    val density = LocalDensity.current
    val resized =
        object : WindowInfo by windowInfo {
            override val containerSize =
                IntSize(
                    with(density) { widthDp.dp.roundToPx() },
                    with(density) { heightDp.dp.roundToPx() },
                )
        }
    CompositionLocalProvider(LocalWindowInfo provides resized) {
        Box(modifier.size(widthDp.dp, heightDp.dp).testTag(NAVIGATION_WINDOW_TAG)) {
            content()
        }
    }
}

@Composable
fun WithWindowWidth(
    widthDp: Int,
    content: @Composable () -> Unit,
) {
    val windowInfo = LocalWindowInfo.current
    val density = LocalDensity.current
    val resized =
        object : WindowInfo by windowInfo {
            override val containerSize =
                IntSize(with(density) { widthDp.dp.roundToPx() }, windowInfo.containerSize.height)
        }
    CompositionLocalProvider(LocalWindowInfo provides resized, content = content)
}
