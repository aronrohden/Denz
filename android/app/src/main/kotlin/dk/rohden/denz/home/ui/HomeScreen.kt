package dk.rohden.denz.home.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Button
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.MessagePrompt
import dk.rohden.denz.designsystem.PinnedActionBar
import dk.rohden.denz.designsystem.theme.DenzMotion
import dk.rohden.denz.schedule.ui.PushScopeSheet
import dk.rohden.denz.schedule.ui.StartAheadSheet
import kotlinx.coroutines.flow.drop

const val HOME_VIEW_TOGGLE_TAG = "home_view_toggle"

@Composable
fun HomeScreen(
    uiState: HomeUiState,
    expanded: Boolean,
    onSelectView: (HomeView) -> Unit,
    onStartEmpty: () -> Unit,
    welcomeActions: WelcomeActions,
    workoutActions: HomeWorkoutActions,
    modifier: Modifier = Modifier,
    onWriteFailureDismiss: () -> Unit = {},
    progressContent: @Composable (PaddingValues) -> Unit = { ProgressPlaceholder(it) },
) {
    var welcomeSheetOpen by rememberSaveable { mutableStateOf(false) }
    DenzScaffold(
        title = stringResource(R.string.home_title),
        modifier = modifier,
        pinnedActions = { StartEmptyBar(uiState.workoutLive, onStartEmpty) },
        undoPrompt = uiState.undoPrompt,
        onUndo = workoutActions.schedule.onUndo,
        onUndoPromptDismiss = workoutActions.schedule.onUndoPromptDismiss,
        messagePrompt = writeFailureMessage(uiState),
        onMessageDismiss = { onWriteFailureDismiss() },
    ) { padding ->
        val layoutDirection = LocalLayoutDirection.current
        val listPadding = PaddingValues(bottom = padding.calculateBottomPadding())
        val view: @Composable (HomeView, Modifier) -> Unit = { view, viewModifier ->
            when (view) {
                HomeView.CURRENT -> {
                    CurrentView(
                        uiState = uiState,
                        workoutActions = workoutActions,
                        onSetWelcome = { welcomeSheetOpen = true },
                        onWelcomeLater = welcomeActions.onHandled,
                        contentPadding = listPadding,
                        modifier = viewModifier,
                    )
                }

                HomeView.PROGRESS -> {
                    ProgressHost(viewModifier) { progressContent(listPadding) }
                }
            }
        }
        Column(
            Modifier.padding(
                start = padding.calculateStartPadding(layoutDirection),
                top = padding.calculateTopPadding(),
                end = padding.calculateEndPadding(layoutDirection),
            ),
        ) {
            if (expanded) {
                Row {
                    HomeView.entries.forEach { view(it, Modifier.weight(1f)) }
                }
            } else {
                PagedViews(uiState.selectedView, onSelectView) { view(it, Modifier) }
            }
        }
        ScheduleSheets(uiState, workoutActions)
        if (welcomeSheetOpen) {
            WelcomeSheet(
                welcome = uiState.welcome,
                actions = welcomeActions,
                onClose = {
                    welcomeSheetOpen = false
                    welcomeActions.onHandled()
                },
            )
        }
    }
}

private fun writeFailureMessage(uiState: HomeUiState): MessagePrompt? =
    when {
        uiState.writeFailed -> MessagePrompt(0, R.string.workout_write_failed)
        uiState.scheduleWriteFailed -> MessagePrompt(0, R.string.program_save_failed)
        else -> null
    }

@Composable
private fun ScheduleSheets(
    uiState: HomeUiState,
    actions: HomeWorkoutActions,
) {
    uiState.startAheadSheet?.let {
        StartAheadSheet(it, actions.onStartAhead, actions.onStartAheadDismiss)
    }
    if (uiState.pushScopes.isNotEmpty()) {
        PushScopeSheet(
            scopes = uiState.pushScopes,
            onSelect = actions.schedule.onPushScope,
            onDismiss = actions.schedule.onPushScopeDismiss,
        )
    }
}

@Composable
private fun ColumnScope.PagedViews(
    selectedView: HomeView,
    onSelectView: (HomeView) -> Unit,
    page: @Composable (HomeView) -> Unit,
) {
    val pagerState = rememberPagerState(initialPage = selectedView.ordinal) { HomeView.entries.size }
    val selectView by rememberUpdatedState(onSelectView)
    LaunchedEffect(selectedView) {
        pagerState.animateScrollToPage(selectedView.ordinal, animationSpec = DenzMotion.ComponentFloat)
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.drop(1).collect { selectView(HomeView.entries[it]) }
    }
    ViewToggle(selectedView, onSelectView)
    HorizontalPager(state = pagerState, modifier = Modifier.weight(1f).fillMaxWidth()) { page(HomeView.entries[it]) }
}

@Composable
private fun ViewToggle(
    selectedView: HomeView,
    onSelectView: (HomeView) -> Unit,
) {
    SingleChoiceSegmentedButtonRow(
        Modifier
            .testTag(HOME_VIEW_TOGGLE_TAG)
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 8.dp)
            .semantics { isTraversalGroup = true },
    ) {
        HomeView.entries.forEach { view ->
            SegmentedButton(
                selected = view == selectedView,
                onClick = { onSelectView(view) },
                shape = SegmentedButtonDefaults.itemShape(view.ordinal, HomeView.entries.size),
                // The selected segment is placed last, which must not make it read last.
                modifier = Modifier.semantics { traversalIndex = view.ordinal.toFloat() },
            ) {
                Text(
                    stringResource(
                        when (view) {
                            HomeView.CURRENT -> R.string.home_view_current
                            HomeView.PROGRESS -> R.string.home_view_progress
                        },
                    ),
                )
            }
        }
    }
}

/** Keeps its place while it is not known whether a workout is live, so that nothing moves when it is. */
@Composable
private fun StartEmptyBar(
    workoutLive: Boolean?,
    onStartEmpty: () -> Unit,
) {
    if (workoutLive == true) return
    val known = workoutLive != null
    PinnedActionBar {
        Button(
            onClick = onStartEmpty,
            enabled = known,
            modifier = if (known) Modifier else Modifier.drawWithContent {}.clearAndSetSemantics {},
        ) {
            Text(stringResource(R.string.workout_start_empty))
        }
    }
}
