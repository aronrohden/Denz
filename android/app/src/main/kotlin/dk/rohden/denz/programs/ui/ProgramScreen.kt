package dk.rohden.denz.programs.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.OverflowAction
import dk.rohden.denz.designsystem.PinnedActionBar
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.designsystem.cappedContentWidth
import dk.rohden.denz.designsystem.rememberReorderState
import dk.rohden.denz.portable.data.ImportTarget
import dk.rohden.denz.portable.data.TargetKind
import dk.rohden.denz.recovery.ui.RecoveryWarningRow
import dk.rohden.denz.schedule.ui.StartDateSheet
import java.time.LocalDate
import java.time.ZoneId

const val PROGRAM_ITEMS_TAG = "program_items"

private const val NAME_KEY = "name"
private const val GYMS_KEY = "gyms"

private const val CREDIT_KEY = "credit"

/** Where the program screen leads. Copy and delete are done by the screen below, which is left to show them. */
data class ProgramNavigation(
    val onNavigateUp: () -> Unit = {},
    val onMissing: () -> Unit = {},
    val onOpenSession: (String) -> Unit = {},
    val onChangeRecovery: (String) -> Unit = {},
    val onCopy: () -> Unit = {},
    val onStartCopy: () -> Unit = {},
    val onDelete: () -> Unit = {},
    val onAddFromFile: (ImportTarget) -> Unit = {},
)

@Composable
fun ProgramRoute(
    viewModel: ProgramEditorViewModel,
    navigation: ProgramNavigation,
    modifier: Modifier = Modifier,
    showsPrompts: Boolean = true,
) {
    val regional = LocalRegionalSettings.current
    LaunchedEffect(viewModel, regional) { viewModel.formatTimesIn(regional) }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val currentNavigation by rememberUpdatedState(navigation)
    LaunchedEffect(uiState.missing) { if (uiState.missing) currentNavigation.onMissing() }
    DisposableEffect(viewModel) { onDispose { viewModel.flush() } }
    val callbacks =
        remember(viewModel) {
            // What is still being typed is part of what is copied or deleted.
            viewModel.callbacks.copy(
                onCopy = {
                    viewModel.flush()
                    currentNavigation.onCopy()
                },
                onDelete = {
                    viewModel.flush()
                    currentNavigation.onDelete()
                },
                onStartCopy = { currentNavigation.onStartCopy() },
                onAddFromFile = { currentNavigation.onAddFromFile(it) },
            )
        }
    val shown =
        if (showsPrompts) {
            uiState
        } else {
            uiState.copy(undo = null, message = null, schedule = uiState.schedule.copy(undoPrompt = null))
        }
    ProgramScreen(
        shown,
        navigation.onNavigateUp,
        callbacks,
        modifier,
        navigation.onOpenSession,
        navigation.onChangeRecovery,
        viewModel::todayIn,
    )
}

/** A program with its phases, or with its days listed directly when it has one phase. */
@Composable
fun ProgramScreen(
    uiState: ProgramUiState,
    onNavigateUp: () -> Unit,
    callbacks: ProgramCallbacks,
    modifier: Modifier = Modifier,
    onOpenSession: (String) -> Unit = {},
    onChangeRecovery: (String) -> Unit = {},
    todayInZone: (ZoneId) -> LocalDate,
) {
    val regional = LocalRegionalSettings.current
    var startDateAction by rememberSaveable { mutableStateOf<ProgramAction?>(null) }
    var todayEpochDay by rememberSaveable { mutableStateOf(todayInZone(regional.zone).toEpochDay()) }
    val undo = programUndoState(uiState, callbacks)
    DenzScaffold(
        title = uiState.title,
        modifier = modifier,
        navigationIcon = {
            DenzIconButton(
                icon = DenzIcons.NavigateUp.drawable,
                label = stringResource(R.string.action_navigate_up),
                onClick = onNavigateUp,
            )
        },
        overflowActions = overflowActions(uiState, callbacks),
        pinnedActions = {
            uiState.action?.let { action ->
                LifecycleBar(action, callbacks) {
                    todayEpochDay = todayInZone(regional.zone).toEpochDay()
                    startDateAction = action
                }
            }
        },
        // Under a sheet the offer could not be seen, so it waits until the sheet is closed.
        undoPrompt = undo.prompt,
        onUndo = undo.onUndo,
        onUndoPromptDismiss = undo.onDismiss,
        messagePrompt = uiState.message,
        onMessageDismiss = callbacks.onMessageDismiss,
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            if (!uiState.loaded || uiState.missing) return@Box
            val list = Modifier.cappedContentWidth().align(Alignment.TopCenter)
            ProgramList(uiState, callbacks, onOpenSession, onChangeRecovery, padding, list)
        }
    }
    uiState.settings?.let { PhaseSettingsSheet(it, callbacks.phases) }
    uiState.rename?.let { SessionRenameSheet(it, callbacks.sessions) }
    uiState.time?.let { SessionTimeSheet(it, callbacks.sessions) }
    startDateAction?.let { action ->
        StartDateSheet(
            today = LocalDate.ofEpochDay(todayEpochDay),
            onConfirm = { date ->
                when (action) {
                    ProgramAction.START -> callbacks.onStartWithDate(date)
                    ProgramAction.RESTART -> callbacks.onRestartWithDate(date)
                    ProgramAction.CHOOSE -> Unit
                }
                startDateAction = null
            },
            onDismiss = { startDateAction = null },
        )
    }
}

@Composable
private fun ProgramList(
    uiState: ProgramUiState,
    callbacks: ProgramCallbacks,
    onOpenSession: (String) -> Unit,
    onChangeRecovery: (String) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    ShowBarsAtContentTop(listState)
    var scrollToPhase by rememberSaveable { mutableStateOf<String?>(null) }
    var scrollToSession by rememberSaveable { mutableStateOf<String?>(null) }
    ProgramListScrollEffects(
        uiState = uiState,
        listState = listState,
        scrollToPhase = scrollToPhase,
        onPhaseScroll = { scrollToPhase = null },
        scrollToSession = scrollToSession,
        onSessionScroll = { scrollToSession = null },
    )
    val reorder = rememberReorderState(listState, callbacks.days.onReorder)
    val refusalId = uiState.refusal?.id
    LaunchedEffect(refusalId) {
        if (refusalId != null) reorder.reset()
    }
    val items =
        reorder.ordered(uiState.items, ProgramItem::key) {
            (it as? ProgramItem.Day)?.phaseId.takeUnless { uiState.readOnly }
        }
    LazyColumn(
        modifier = modifier.testTag(PROGRAM_ITEMS_TAG),
        state = listState,
        contentPadding = contentPadding,
    ) {
        programItems(
            uiState = uiState,
            callbacks = callbacks,
            items = items,
            reorder = reorder,
            onOpenSession = onOpenSession,
            onChangeRecovery = onChangeRecovery,
            onRecoveryWarning = { warning ->
                scrollToSession = warning.sessionId
                if (uiState.timeline.isNotEmpty()) callbacks.phases.onOpen(warning.phaseId)
            },
            onSelectPhase = { phaseId ->
                scrollToPhase = phaseId
                callbacks.phases.onOpen(phaseId)
            },
        )
    }
}

internal fun LazyListScope.nameItem(
    uiState: ProgramUiState,
    callbacks: ProgramCallbacks,
) {
    // The top bar names a program that cannot be changed.
    if (uiState.readOnly) return
    item(key = NAME_KEY, contentType = NAME_KEY) {
        TypedNameField(
            label = R.string.program_name,
            value = uiState.name,
            resets = uiState.nameResets,
            error = uiState.nameError?.let { programNameError(it) },
            onValueChange = callbacks.onNameChange,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        )
    }
}

internal fun LazyListScope.creditItem(credit: String?) {
    if (credit == null) return
    item(key = CREDIT_KEY, contentType = CREDIT_KEY) {
        Text(
            text = stringResource(R.string.import_credit, credit),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
    }
}

internal fun LazyListScope.gymItem(
    uiState: ProgramUiState,
    onSelectWarning: (RecoveryWarningRow) -> Unit,
) {
    if (uiState.gyms.isEmpty() && uiState.recoveryCount == 0) return
    item(key = GYMS_KEY, contentType = GYMS_KEY) {
        GymSupportRow(
            gyms = uiState.gyms,
            modifier = Modifier.padding(horizontal = 24.dp),
            recoveryCount = uiState.recoveryCount,
            recoveryWarnings = uiState.recoveryWarnings,
            onSelectRecoveryWarning = onSelectWarning,
        )
    }
}

@Composable
private fun overflowActions(
    uiState: ProgramUiState,
    callbacks: ProgramCallbacks,
): List<OverflowAction> {
    if (!uiState.loaded || uiState.missing || uiState.readOnly) return emptyList()
    val copy = stringResource(R.string.action_copy)
    val addPhase = stringResource(R.string.program_add_phase)
    val lengthAndGap = stringResource(R.string.program_length_and_gap)
    val delete = stringResource(R.string.action_delete)
    val share = stringResource(R.string.action_share)
    val addFromFile = stringResource(R.string.program_add_from_file)
    val programId = uiState.programId
    val singlePhaseActions =
        uiState.singlePhaseId
            ?.let { phaseId ->
                uiState.schedule.actionsByPhase[phaseId]?.let { availability ->
                    phaseActionOverflowActions(phaseId, availability, callbacks)
                }
            }.orEmpty()
    return listOfNotNull(
        OverflowAction(share) { callbacks.onShare(programId) },
        OverflowAction(copy, callbacks.onCopy),
        OverflowAction(addPhase, callbacks.phases.onAdd).takeIf { uiState.canAddPhase },
        OverflowAction(addFromFile) { callbacks.onAddFromFile(ImportTarget(TargetKind.PROGRAM, programId)) }
            .takeIf { uiState.canAddPhase },
        uiState.singlePhaseId?.let { id -> OverflowAction(lengthAndGap) { callbacks.phases.onSettingsOpen(id) } },
    ) + singlePhaseActions + listOf(OverflowAction(delete, callbacks.onDelete))
}

@Composable
private fun LifecycleBar(
    action: ProgramAction,
    callbacks: ProgramCallbacks,
    onChooseStartDate: () -> Unit,
) {
    val (label, onClick) =
        when (action) {
            ProgramAction.START -> R.string.program_start to onChooseStartDate
            ProgramAction.RESTART -> R.string.program_restart to onChooseStartDate
            ProgramAction.CHOOSE -> R.string.program_start to callbacks.onStartCopy
        }
    PinnedActionBar {
        if (action == ProgramAction.CHOOSE) {
            OutlinedButton(onClick = callbacks.onCopy) { Text(stringResource(R.string.program_use)) }
        }
        Button(onClick = onClick) { Text(stringResource(label)) }
    }
}

@Composable
internal fun undoPrompt(undo: PlanUndo): UndoPrompt {
    val name =
        when (undo.subject) {
            PlanSubject.PHASE -> phaseName(undo.name, undo.number)
            PlanSubject.DAY -> stringResource(R.string.program_day, undo.number)
            PlanSubject.SESSION -> sessionName(undo.name, undo.number)
            PlanSubject.BLOCK -> undo.name ?: stringResource(R.string.program_missing_exercise)
            PlanSubject.SET -> stringResource(R.string.program_set_number, undo.number)
            PlanSubject.WARMUP -> stringResource(R.string.program_warmup_number, undo.number)
        }
    return UndoPrompt(undo.id, R.string.program_undo_message, stringResource(undo.message, name, undo.position))
}

@Composable
internal fun phaseName(
    name: String?,
    number: Int,
): String = name ?: stringResource(R.string.program_phase, number)

@Composable
internal fun AddDayRow(
    row: ProgramItem.AddDay,
    callbacks: DayCallbacks,
    modifier: Modifier = Modifier,
) {
    val description =
        row.phaseNumber?.let { stringResource(R.string.program_add_day_to, phaseName(row.phaseName, it)) }
    TextButton(
        onClick = { callbacks.onAdd(row.phaseId) },
        modifier =
            modifier
                .padding(start = 12.dp, top = 8.dp)
                .semantics { description?.let { contentDescription = it } },
    ) {
        Text(stringResource(R.string.program_add_day))
    }
}
