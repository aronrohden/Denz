package dk.rohden.denz.calendar.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.OverflowAction
import dk.rohden.denz.designsystem.PinnedActionBar
import dk.rohden.denz.designsystem.TopBarAction
import dk.rohden.denz.designsystem.cappedContentWidth
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.program.BlockSummary
import dk.rohden.denz.domain.schedule.ScheduleScope
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.domain.schedule.StartAheadChoice
import dk.rohden.denz.recovery.ui.RecoveryWarningPill
import dk.rohden.denz.schedule.ui.PushScopeSheet
import dk.rohden.denz.schedule.ui.StartAheadSheet
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@Composable
fun SessionPreviewRoute(
    viewModel: SessionPreviewViewModel,
    onNavigateUp: () -> Unit,
    onOpenInProgram: (String) -> Unit,
    onOpenWorkout: (String) -> Unit,
    blockTitleContent: @Composable (ExerciseName) -> Unit,
    blockSummaryContent: @Composable (BlockSummary) -> Unit,
    modifier: Modifier = Modifier,
) {
    val regional = LocalRegionalSettings.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel, regional.locale) { viewModel.formatIn(regional.locale) }
    LaunchedEffect(state.loaded, state.missing, onNavigateUp) {
        if (state.loaded && state.missing) onNavigateUp()
    }
    val openWorkout by rememberUpdatedState(onOpenWorkout)
    LaunchedEffect(viewModel) { viewModel.startedWorkouts.collect { openWorkout(it) } }
    SessionPreviewScreen(
        state = state,
        contentPadding = PaddingValues(0.dp),
        onNavigateUp = onNavigateUp,
        onOpenInProgram = { state.programId?.let(onOpenInProgram) },
        onStart = viewModel::requestStart,
        onPush = { viewModel.requestScheduleAction(push = true) },
        onSkip = { viewModel.requestScheduleAction(push = false) },
        onScopeSelect = viewModel::applyScope,
        onScopeDismiss = viewModel::dismissScopeRequest,
        onStartAhead = viewModel::confirmStartAhead,
        onStartAheadDismiss = viewModel::dismissStartAhead,
        onUndo = viewModel::undoScheduleAction,
        onUndoDismiss = viewModel::dismissSchedulePrompt,
        blockTitleContent = blockTitleContent,
        blockSummaryContent = blockSummaryContent,
        modifier = modifier,
    )
}

@Composable
fun SessionPreviewScreen(
    state: SessionPreviewUiState,
    contentPadding: PaddingValues,
    onNavigateUp: () -> Unit,
    onOpenInProgram: () -> Unit,
    onStart: () -> Unit,
    onPush: () -> Unit,
    onSkip: () -> Unit,
    onScopeSelect: (ScheduleScope) -> Unit,
    onScopeDismiss: () -> Unit,
    onStartAhead: (StartAheadChoice) -> Unit,
    onStartAheadDismiss: () -> Unit,
    onUndo: (Long) -> Unit,
    onUndoDismiss: (Long) -> Unit,
    blockTitleContent: @Composable (ExerciseName) -> Unit,
    blockSummaryContent: @Composable (BlockSummary) -> Unit,
    modifier: Modifier = Modifier,
) {
    val regional = LocalRegionalSettings.current
    val dateFormatter =
        remember(regional.locale, regional.datePattern) {
            DateTimeFormatter.ofPattern(regional.datePattern, regional.locale)
        }
    val timeFormatter =
        remember(regional.locale, regional.timePattern) {
            DateTimeFormatter.ofPattern(regional.timePattern, regional.locale)
        }
    DenzScaffold(
        title =
            if (state.loaded) {
                state.sessionName ?: stringResource(R.string.program_session, state.sessionNumber)
            } else {
                ""
            },
        modifier = modifier.testTag("session_preview_screen"),
        navigationIcon = {
            DenzIconButton(
                icon = DenzIcons.NavigateUp.drawable,
                label = stringResource(R.string.action_navigate_up),
                onClick = onNavigateUp,
            )
        },
        actions = sessionPreviewActions(state, onPush, onSkip),
        overflowActions = sessionPreviewOverflowActions(state, onOpenInProgram),
        pinnedActions = { SessionPreviewStartAction(state, onStart) },
        undoPrompt = state.undoPrompt,
        onUndo = onUndo,
        onUndoPromptDismiss = onUndoDismiss,
    ) { scaffoldPadding ->
        SessionPreviewContent(
            state = state,
            contentPadding =
                PaddingValues(
                    start = scaffoldPadding.calculateStartPadding(LocalLayoutDirection.current),
                    top = scaffoldPadding.calculateTopPadding() + contentPadding.calculateTopPadding(),
                    end = scaffoldPadding.calculateEndPadding(LocalLayoutDirection.current),
                    bottom = scaffoldPadding.calculateBottomPadding() + contentPadding.calculateBottomPadding(),
                ),
            dateFormatter = dateFormatter,
            timeFormatter = timeFormatter,
            blockTitleContent = blockTitleContent,
            blockSummaryContent = blockSummaryContent,
        )
    }
    SessionPreviewSheets(state, onScopeSelect, onScopeDismiss, onStartAhead, onStartAheadDismiss)
}

@Composable
private fun sessionPreviewActions(
    state: SessionPreviewUiState,
    onPush: () -> Unit,
    onSkip: () -> Unit,
): List<TopBarAction> =
    buildList {
        if (state.canPush) {
            add(TopBarAction(DenzIcons.CalendarNextMonth, stringResource(R.string.schedule_missed_push), onPush))
        }
        if (state.canSkip) {
            add(
                TopBarAction(DenzIcons.ScheduleSkipped, stringResource(R.string.home_detail_skip), onSkip),
            )
        }
    }

@Composable
private fun sessionPreviewOverflowActions(
    state: SessionPreviewUiState,
    onOpenInProgram: () -> Unit,
): List<OverflowAction> =
    if (state.programId != null) {
        listOf(OverflowAction(stringResource(R.string.schedule_open_in_program), onOpenInProgram))
    } else {
        emptyList()
    }

@Composable
private fun SessionPreviewStartAction(
    state: SessionPreviewUiState,
    onStart: () -> Unit,
) {
    if (state.canStart) {
        PinnedActionBar {
            state.recoveryWarning?.let { warning ->
                RecoveryWarningPill(warning, Modifier.weight(1f), readOnly = true)
            }
            Button(onClick = onStart, enabled = !state.startInProgress) {
                Text(stringResource(if (state.isFuture) R.string.schedule_start_early else R.string.program_start))
            }
        }
    }
}

@Composable
private fun SessionPreviewSheets(
    state: SessionPreviewUiState,
    onScopeSelect: (ScheduleScope) -> Unit,
    onScopeDismiss: () -> Unit,
    onStartAhead: (StartAheadChoice) -> Unit,
    onStartAheadDismiss: () -> Unit,
) {
    state.scopeRequest?.let { request ->
        PushScopeSheet(request.scopes, onScopeSelect, onScopeDismiss)
    }
    state.startAheadSheet?.let { sheet ->
        StartAheadSheet(sheet, onStartAhead, onStartAheadDismiss)
    }
}

@Composable
private fun SessionPreviewContent(
    state: SessionPreviewUiState,
    contentPadding: PaddingValues,
    dateFormatter: DateTimeFormatter,
    timeFormatter: DateTimeFormatter,
    blockTitleContent: @Composable (ExerciseName) -> Unit,
    blockSummaryContent: @Composable (BlockSummary) -> Unit,
) {
    if (!state.loaded || state.missing) return
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding)
            .cappedContentWidth()
            .padding(horizontal = 24.dp, vertical = 16.dp)
            .testTag("session_preview_content"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SessionPreviewDetails(state, dateFormatter, timeFormatter)
        SessionPreviewBlocks(state, blockTitleContent, blockSummaryContent)
    }
}

@Composable
private fun SessionPreviewDetails(
    state: SessionPreviewUiState,
    dateFormatter: DateTimeFormatter,
    timeFormatter: DateTimeFormatter,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(state.programName, style = MaterialTheme.typography.titleMedium)
        val phase = state.phaseName ?: state.phaseNumber?.let { stringResource(R.string.program_phase, it) }
        if (phase != null && state.dayNumber != null && state.dayCount != null) {
            Text(
                stringResource(R.string.calendar_phase_day, phase, state.dayNumber, state.dayCount),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        state.date?.let { date ->
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(date.format(dateFormatter), style = MaterialTheme.typography.bodyLarge)
                state.timeOfDayMinutes?.let { minutes ->
                    val time = LocalTime.of(minutes / MINUTES_PER_HOUR, minutes % MINUTES_PER_HOUR)
                    Text(time.format(timeFormatter), style = MaterialTheme.typography.bodyLarge)
                }
                state.estimateMinutes?.let { minutes ->
                    Text(
                        stringResource(R.string.program_estimate, minutes),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (state.blocks.isEmpty()) {
            Text(
                stringResource(R.string.program_no_exercises),
                modifier = Modifier.heightIn(min = 48.dp).wrapContentHeight(Alignment.CenterVertically),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(
                pluralStringResource(R.plurals.program_exercises, state.blocks.size, state.blocks.size),
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

@Composable
private fun SessionPreviewBlocks(
    state: SessionPreviewUiState,
    blockTitleContent: @Composable (ExerciseName) -> Unit,
    blockSummaryContent: @Composable (BlockSummary) -> Unit,
) {
    state.blocks.forEach { block ->
        Column(
            Modifier.fillMaxWidth().testTag("session_preview_block_${block.id}"),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (block.name != null) {
                blockTitleContent(block.name)
            } else {
                Text(stringResource(R.string.program_missing_exercise), style = MaterialTheme.typography.titleLarge)
            }
            blockSummaryContent(block.summary)
        }
    }
}

private const val MINUTES_PER_HOUR = 60
