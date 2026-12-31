package dk.rohden.denz.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.dp

private val HideThreshold = 16.dp
private const val TOP_BAR_TRAVERSAL_INDEX = -1f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DenzScaffold(
    title: String,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable () -> Unit = {},
    actions: List<TopBarAction> = emptyList(),
    overflowActions: List<OverflowAction> = emptyList(),
    pinnedActions: @Composable () -> Unit = {},
    undoPrompt: UndoPrompt? = null,
    onUndo: (Long) -> Unit = {},
    onUndoPromptDismiss: (Long) -> Unit = {},
    messagePrompt: MessagePrompt? = null,
    onMessageAction: (Long) -> Unit = {},
    onMessageDismiss: (Long) -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val serviceOn by rememberSpokenOrSwitchServiceOn()
    val topBarBehavior =
        TopAppBarDefaults.enterAlwaysScrollBehavior(
            canScroll = { !serviceOn },
            snapAnimationSpec = null,
        )
    val bottomBar = LocalBottomBarControl.current
    val thresholdPx = with(LocalDensity.current) { HideThreshold.toPx() }
    val scope = rememberCoroutineScope()
    val coordinator =
        remember(topBarBehavior, bottomBar, scope, thresholdPx) {
            BarsScrollCoordinator(topBarBehavior.state, bottomBar, scope, thresholdPx) { serviceOn }
        }
    LaunchedEffect(Unit) { coordinator.showBarsAtOnce() }
    LaunchedEffect(serviceOn) { if (serviceOn) coordinator.showBarsAtOnce() }
    val showBarsIfHidden = remember(coordinator) { coordinator::showBarsIfHidden }
    val snackbarHostState = remember { SnackbarHostState() }
    UndoSnackbarEffect(undoPrompt, snackbarHostState, onUndo, onUndoPromptDismiss)
    AppUndoSnackbarEffect(LocalAppUndo.current, snackbarHostState)
    MessageSnackbarEffect(messagePrompt, snackbarHostState, onMessageAction, onMessageDismiss)
    AppMessageSnackbarEffect(LocalAppMessage.current, snackbarHostState)
    Scaffold(
        modifier =
            modifier
                .semantics {
                    isTraversalGroup = true
                }.nestedScroll(coordinator)
                .nestedScroll(topBarBehavior.nestedScrollConnection),
        topBar = {
            DenzTopAppBar(
                modifier = Modifier.semantics { traversalIndex = TOP_BAR_TRAVERSAL_INDEX },
                title = title,
                scrollBehavior = topBarBehavior,
                navigationIcon = navigationIcon,
                actions = actions,
                overflowActions = overflowActions,
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            Box(
                Modifier.windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                ),
            ) {
                pinnedActions()
            }
        },
        content = { padding ->
            val contentPadding by rememberUpdatedState(padding)
            Box(Modifier.fillMaxSize().observeContentTaps({ contentPadding }, showBarsIfHidden)) {
                CompositionLocalProvider(LocalBarsScrollCoordinator provides coordinator) { content(padding) }
            }
        },
    )
}
