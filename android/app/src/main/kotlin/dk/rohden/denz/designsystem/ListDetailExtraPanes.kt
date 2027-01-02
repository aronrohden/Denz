package dk.rohden.denz.designsystem

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.ThreePaneScaffoldPaneScope
import androidx.compose.material3.adaptive.layout.calculateDefaultEnterTransition
import androidx.compose.material3.adaptive.layout.calculateDefaultExitTransition
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.navigation.BackNavigationBehavior
import androidx.compose.material3.adaptive.navigation.NavigableListDetailPaneScaffold
import androidx.compose.material3.adaptive.navigation.ThreePaneScaffoldNavigator
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import dk.rohden.denz.designsystem.theme.DenzMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

private const val KEY_SEPARATOR = '/'
private const val THREE_PANES = 3

private const val LIST_OF_TWO = 0.5f
private const val LIST_OF_THREE = 0.31f
private const val EXTRA_OF_THREE = 0.35f

/** What one of the panes can do. */
@Stable
class OpenPane(
    /** Whether undo and messages are offered here, which is in one pane only. */
    val showsPrompts: Boolean,
    /** Null while what this pane was opened from is beside it. */
    val onBack: (() -> Unit)?,
    /** Closes this pane, as when what it shows is gone. */
    val close: () -> Unit,
    /** Opens the item of the pane to the right. */
    val open: (String) -> Unit,
    /** Covers the detail while the list stays beside it, so that going back leads to the detail and not up. */
    val coversDetailBesideList: Boolean = false,
)

/** The open detail and extra, which the navigator saves as one key. */
private data class PaneSelection(
    val detail: String? = null,
    val extra: String? = null,
)

private fun paneSelection(key: String?) =
    PaneSelection(
        detail = key?.substringBefore(KEY_SEPARATOR),
        extra = key?.substringAfter(KEY_SEPARATOR, "")?.ifEmpty { null },
    )

/**
 * The navigation between the panes. Its history holds at most the list, then the detail and then the extra, so that
 * going back always closes the rightmost of them.
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
private class PaneActions(
    private val navigator: ThreePaneScaffoldNavigator<String>,
    private val scope: CoroutineScope,
    private val onLeave: () -> () -> Unit,
) {
    val selection: PaneSelection
        get() = paneSelection(navigator.currentDestination?.contentKey)

    fun openDetail(id: String) {
        if (selection == PaneSelection(id)) return
        onLeave()()
        scope.launch {
            popWhile { selection.detail != null }
            navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, id)
        }
    }

    fun openExtra(id: String) {
        val detail = selection.detail
        if (detail == null || selection.extra == id) return
        onLeave()()
        scope.launch {
            popWhile { selection.extra != null }
            navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, "$detail$KEY_SEPARATOR$id")
        }
    }

    fun closeDetail(id: String) {
        onLeave()()
        scope.launch { popWhile { selection.detail == id } }
    }

    fun closeExtra(id: String) {
        onLeave()()
        scope.launch { popWhile { selection.extra == id } }
    }

    private suspend fun popWhile(condition: () -> Boolean) {
        var popped = true
        while (popped && condition()) popped = navigator.navigateBack(BackNavigationBehavior.PopLatest)
    }
}

/** The selection a pane showed last, which it keeps showing while it leaves the window. */
private class ShownSelection {
    var value = PaneSelection()
}

/**
 * A list, the detail picked in it and the extra picked in that: one at a time below 600 dp, two side by side from
 * there, where the extra opens over the detail, and all three from 1,200 dp. [onLeave] is called before what a pane
 * shows changes.
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun ListDetailExtraPanes(
    emptyDetail: String,
    emptyExtra: String,
    onLeave: () -> Unit,
    listPane: @Composable (OpenPane) -> Unit,
    detailPane: @Composable (String, OpenPane) -> Unit,
    extraPane: @Composable (String, OpenPane) -> Unit,
    modifier: Modifier = Modifier,
) {
    val directive = paneDirective()
    val panes = directive.maxHorizontalPartitions
    val navigator = rememberListDetailPaneScaffoldNavigator<String>(scaffoldDirective = directive)
    val scope = rememberCoroutineScope()
    val currentOnLeave = rememberUpdatedState(onLeave)
    val actions = remember(navigator, scope) { PaneActions(navigator, scope) { currentOnLeave.value } }
    val selection = actions.selection
    val extra: @Composable (String, Boolean) -> Unit = { id, coversDetail ->
        extraPane(
            id,
            OpenPane(
                showsPrompts = true,
                onBack = if (coversDetail) ({ actions.closeExtra(id) }) else null,
                close = { actions.closeExtra(id) },
                open = {},
                coversDetailBesideList = coversDetail && panes > 1,
            ),
        )
    }
    NavigableListDetailPaneScaffold(
        navigator = navigator,
        defaultBackBehavior = BackNavigationBehavior.PopLatest,
        // Only the outer panes lie at the window's sides.
        modifier =
            if (panes == 1) {
                modifier
            } else {
                modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            },
        listPane = {
            Pane(
                panes = panes,
                transitions = DenzMotion.BackEnter to DenzMotion.ForwardExit,
                width = if (panes == 2) LIST_OF_TWO else LIST_OF_THREE,
            ) {
                val pane =
                    OpenPane(
                        showsPrompts = selection.detail == null,
                        onBack = null,
                        close = {},
                        open = actions::openDetail,
                    )
                Prompted(pane.showsPrompts) { listPane(pane) }
            }
        },
        detailPane = {
            Pane(panes = panes, transitions = DenzMotion.ForwardEnter to DenzMotion.BackExit) {
                DetailContent(panes, actions, emptyDetail, detailPane, extra)
            }
        },
        extraPane = {
            Pane(panes = panes, width = EXTRA_OF_THREE) {
                val id = selection.extra
                if (id == null) EmptyPane(emptyExtra) else key(id) { extra(id, false) }
            }
        },
    )
}

/** The selected detail, which with fewer than three panes also shows the extra opened over it. */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
private fun DetailContent(
    panes: Int,
    actions: PaneActions,
    emptyDetail: String,
    detailPane: @Composable (String, OpenPane) -> Unit,
    extraPane: @Composable (String, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selection = actions.selection
    val shown = remember { ShownSelection() }
    if (selection.detail != null || panes > 1) shown.value = selection
    val detail = shown.value.detail
    val openExtra = shown.value.extra
    if (detail == null) {
        EmptyPane(emptyDetail, modifier)
        return
    }
    key(detail) {
        ExtraOverDetail(openExtra.takeIf { panes < THREE_PANES }, actions::closeExtra, modifier) { covering ->
            if (covering != null) {
                extraPane(covering, true)
            } else {
                val pane =
                    OpenPane(
                        showsPrompts = panes < THREE_PANES || openExtra == null,
                        onBack = if (panes == 1) ({ actions.closeDetail(detail) }) else null,
                        close = { actions.closeDetail(detail) },
                        open = actions::openExtra,
                    )
                Prompted(pane.showsPrompts) { detailPane(detail, pane) }
            }
        }
    }
}

/** Two panes from 600 dp and three from 1,200 dp, where the library's own directive would wait longer. */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
private fun paneDirective(): PaneScaffoldDirective {
    val window = currentWindowAdaptiveInfoV2()
    val size = window.windowSizeClass
    val panes =
        when {
            size.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_LARGE_LOWER_BOUND) -> THREE_PANES
            size.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND) -> 2
            else -> 1
        }
    val recommended = calculatePaneScaffoldDirective(window)
    return PaneScaffoldDirective(
        maxHorizontalPartitions = panes,
        horizontalPartitionSpacerSize = if (panes == 1) 0.dp else 24.dp,
        maxVerticalPartitions = 1,
        verticalPartitionSpacerSize = 0.dp,
        defaultPanePreferredWidth = recommended.defaultPanePreferredWidth,
        defaultPanePreferredHeight = recommended.defaultPanePreferredHeight,
        excludedBounds = recommended.excludedBounds,
        // Focus would move to the first field of an opened pane and bring up the keyboard.
        shouldAutoFocusCurrentDestination = false,
    )
}

/** A pane, which takes the app's screen transitions when it is the only one in the window. */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
private fun ThreePaneScaffoldPaneScope.Pane(
    panes: Int,
    modifier: Modifier = Modifier,
    transitions: Pair<EnterTransition, ExitTransition>? = null,
    width: Float? = null,
    content: @Composable () -> Unit,
) {
    val screen = transitions.takeIf { panes == 1 }
    AnimatedPane(
        modifier = width?.let { modifier.preferredWidth(it) } ?: modifier,
        enterTransition = screen?.first ?: motionDataProvider.calculateDefaultEnterTransition(paneRole),
        exitTransition = screen?.second ?: motionDataProvider.calculateDefaultExitTransition(paneRole),
    ) { content() }
}

/** The app's own messages belong to the pane that offers the screens' ones. */
@Composable
private fun Prompted(
    showsPrompts: Boolean,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalAppMessage provides LocalAppMessage.current.takeIf { showsPrompts },
        LocalAppUndo provides LocalAppUndo.current.takeIf { showsPrompts },
        content = content,
    )
}

/** The detail, and over it the extra [extra], which back and the back gesture close. */
@Composable
fun <T : Any> ExtraOverDetail(
    extra: T?,
    onClose: (T) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (T?) -> Unit,
) {
    val transitionState = remember { SeekableTransitionState(extra) }
    var backing by remember { mutableStateOf(false) }
    LaunchedEffect(extra) {
        transitionState.animateTo(extra)
        backing = false
    }
    PredictiveBackHandler(enabled = extra != null) { gesture ->
        try {
            gesture.collect {
                backing = true
                transitionState.seekTo(it.progress, targetState = null)
            }
            extra?.let(onClose)
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) { transitionState.animateTo(extra) }
            backing = false
            throw cancelled
        }
    }
    val states = rememberSaveableStateHolder()
    rememberTransition(transitionState).AnimatedContent(
        modifier = modifier.fillMaxSize(),
        transitionSpec = { extraTransition(backing) },
        contentKey = { it?.toString().orEmpty() },
    ) { shown ->
        states.SaveableStateProvider(shown?.toString().orEmpty()) { content(shown) }
    }
}

private fun <T : Any> AnimatedContentTransitionScope<T?>.extraTransition(backing: Boolean): ContentTransform {
    if (targetState != null) return DenzMotion.ForwardEnter togetherWith DenzMotion.ForwardExit
    val back =
        if (backing) {
            DenzMotion.PredictiveBackEnter togetherWith DenzMotion.PredictiveBackExit
        } else {
            DenzMotion.BackEnter togetherWith DenzMotion.BackExit
        }
    // The extra leaves on top of the detail.
    back.targetContentZIndex = -1f
    return back
}

@Composable
private fun EmptyPane(
    message: String,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
