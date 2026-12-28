package dk.rohden.denz.programs.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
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
import dk.rohden.denz.designsystem.ReorderableItem
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.designsystem.cappedContentWidth
import dk.rohden.denz.designsystem.rememberReorderState
import dk.rohden.denz.portable.data.ImportTarget
import dk.rohden.denz.portable.data.TargetKind

const val PROGRAM_ITEMS_TAG = "program_items"

private const val NAME_KEY = "name"
private const val TIMELINE_KEY = "timeline"

private const val GYMS_KEY = "gyms"

private const val CREDIT_KEY = "credit"

/** Where the program screen leads. Copy and delete are done by the screen below, which is left to show them. */
data class ProgramNavigation(
    val onNavigateUp: () -> Unit = {},
    val onMissing: () -> Unit = {},
    val onOpenSession: (String) -> Unit = {},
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
    val shown = if (showsPrompts) uiState else uiState.copy(undo = null, message = null)
    ProgramScreen(shown, navigation.onNavigateUp, callbacks, modifier, navigation.onOpenSession)
}

/** A program with its phases, or with its days listed directly when it has one phase. */
@Composable
fun ProgramScreen(
    uiState: ProgramUiState,
    onNavigateUp: () -> Unit,
    callbacks: ProgramCallbacks,
    modifier: Modifier = Modifier,
    onOpenSession: (String) -> Unit = {},
) {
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
        pinnedActions = { uiState.action?.let { LifecycleBar(it, callbacks) } },
        // Under a sheet the offer could not be seen, so it waits until the sheet is closed.
        undoPrompt = uiState.undo?.takeUnless { uiState.sheetShown }?.let { undoPrompt(it) },
        onUndo = callbacks.onUndo,
        onUndoPromptDismiss = callbacks.onUndoDismiss,
        messagePrompt = uiState.message,
        onMessageDismiss = callbacks.onMessageDismiss,
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            if (!uiState.loaded || uiState.missing) return@Box
            val list = Modifier.cappedContentWidth().align(Alignment.TopCenter)
            ProgramList(uiState, callbacks, onOpenSession, padding, list)
        }
    }
    uiState.settings?.let { PhaseSettingsSheet(it, callbacks.phases) }
    uiState.rename?.let { SessionRenameSheet(it, callbacks.sessions) }
    uiState.time?.let { SessionTimeSheet(it, callbacks.sessions) }
}

private val ProgramUiState.sheetShown: Boolean
    get() = settings != null || rename != null || time != null

@Composable
private fun ProgramList(
    uiState: ProgramUiState,
    callbacks: ProgramCallbacks,
    onOpenSession: (String) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    ShowBarsAtContentTop(listState)
    var scrollTo by rememberSaveable { mutableStateOf<String?>(null) }
    // The phase's days may not be listed yet, and until then the list can be too short to scroll that far.
    LaunchedEffect(scrollTo, uiState.items) {
        val index =
            uiState.items.indexOfFirst { it is ProgramItem.PhaseHeader && it.key == scrollTo && it.open }
        if (index >= 0) {
            val before = uiState.itemsBeforePhases
            listState.animateScrollToItem(index + before)
            scrollTo = null
        }
    }
    val reorder = rememberReorderState(listState, callbacks.days.onReorder)
    val items =
        reorder.ordered(uiState.items, ProgramItem::key) {
            (it as? ProgramItem.Day)?.phaseId.takeUnless { uiState.readOnly }
        }
    LazyColumn(
        modifier = modifier.testTag(PROGRAM_ITEMS_TAG),
        state = listState,
        contentPadding = contentPadding,
    ) {
        nameItem(uiState, callbacks)
        creditItem(uiState.credit)
        gymItem(uiState.gyms, uiState.recoveryCount)
        if (uiState.timeline.isNotEmpty()) {
            item(key = TIMELINE_KEY, contentType = TIMELINE_KEY) {
                PhaseTimeline(
                    phases = uiState.timeline,
                    onSelect = {
                        scrollTo = it
                        callbacks.phases.onOpen(it)
                    },
                )
            }
        }
        items(items, key = ProgramItem::key, contentType = { it::class }) { item ->
            when (item) {
                is ProgramItem.PhaseHeader -> {
                    PhaseHeader(item, callbacks.phases, onShare = callbacks.onShare, readOnly = uiState.readOnly)
                }

                is ProgramItem.Day -> {
                    ReorderableItem(reorder, item.key) { handle ->
                        DayRow(
                            item,
                            callbacks,
                            onOpenSession,
                            handleModifier = handle,
                            readOnly = uiState.readOnly,
                        )
                    }
                }

                is ProgramItem.AddDay -> {
                    AddDayRow(item, callbacks.days)
                }
            }
        }
    }
}

private fun LazyListScope.nameItem(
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

private fun LazyListScope.creditItem(credit: String?) {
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

private fun LazyListScope.gymItem(
    gyms: List<GymItem>,
    recoveryCount: Int,
) {
    if (gyms.isEmpty() && recoveryCount == 0) return
    item(key = GYMS_KEY, contentType = GYMS_KEY) {
        GymSupportRow(
            gyms = gyms,
            modifier = Modifier.padding(horizontal = 24.dp),
            recoveryCount = recoveryCount,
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
    return listOfNotNull(
        OverflowAction(share) { callbacks.onShare(programId) },
        OverflowAction(copy, callbacks.onCopy),
        OverflowAction(addPhase, callbacks.phases.onAdd).takeIf { uiState.canAddPhase },
        OverflowAction(addFromFile) { callbacks.onAddFromFile(ImportTarget(TargetKind.PROGRAM, programId)) }
            .takeIf { uiState.canAddPhase },
        uiState.singlePhaseId?.let { id -> OverflowAction(lengthAndGap) { callbacks.phases.onSettingsOpen(id) } },
        OverflowAction(delete, callbacks.onDelete),
    )
}

@Composable
private fun LifecycleBar(
    action: ProgramAction,
    callbacks: ProgramCallbacks,
) {
    val (label, onClick) =
        when (action) {
            ProgramAction.START -> R.string.program_start to callbacks.onStart
            ProgramAction.RESTART -> R.string.program_restart to callbacks.onRestart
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
private fun AddDayRow(
    row: ProgramItem.AddDay,
    callbacks: DayCallbacks,
) {
    val description =
        row.phaseNumber?.let { stringResource(R.string.program_add_day_to, phaseName(row.phaseName, it)) }
    TextButton(
        onClick = { callbacks.onAdd(row.phaseId) },
        modifier =
            Modifier
                .padding(start = 12.dp, top = 8.dp)
                .semantics { description?.let { contentDescription = it } },
    ) {
        Text(stringResource(R.string.program_add_day))
    }
}
