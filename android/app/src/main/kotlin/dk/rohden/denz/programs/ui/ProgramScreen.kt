package dk.rohden.denz.programs.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.OverflowAction
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.designsystem.cappedContentWidth

const val PROGRAM_ITEMS_TAG = "program_items"

private const val NAME_KEY = "name"
private const val TIMELINE_KEY = "timeline"

// The name field and the timeline come before the items.
private const val ITEMS_BEFORE_PHASES = 2

@Composable
fun ProgramRoute(
    viewModel: ProgramEditorViewModel,
    onNavigateUp: () -> Unit,
    onMissing: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val currentOnMissing by rememberUpdatedState(onMissing)
    LaunchedEffect(uiState.missing) { if (uiState.missing) currentOnMissing() }
    DisposableEffect(viewModel) { onDispose { viewModel.flush() } }
    ProgramScreen(uiState, onNavigateUp, viewModel.callbacks, modifier)
}

/** A program with its phases, or with its days listed directly when it has one phase. */
@Composable
fun ProgramScreen(
    uiState: ProgramUiState,
    onNavigateUp: () -> Unit,
    callbacks: ProgramCallbacks,
    modifier: Modifier = Modifier,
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
        overflowActions = overflowActions(uiState, callbacks.phases),
        // Under a sheet the offer could not be seen, so it waits until the sheet is closed.
        undoPrompt = uiState.undo?.takeIf { uiState.settings == null }?.let { undoPrompt(it) },
        onUndo = callbacks.onUndo,
        onUndoPromptDismiss = callbacks.onUndoDismiss,
        messagePrompt = uiState.message,
        onMessageDismiss = callbacks.onMessageDismiss,
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            if (!uiState.loaded || uiState.missing) return@Box
            ProgramList(uiState, callbacks, padding, Modifier.cappedContentWidth().align(Alignment.TopCenter))
        }
    }
    uiState.settings?.let { PhaseSettingsSheet(it, callbacks.phases) }
}

@Composable
private fun ProgramList(
    uiState: ProgramUiState,
    callbacks: ProgramCallbacks,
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
            listState.animateScrollToItem(index + ITEMS_BEFORE_PHASES)
            scrollTo = null
        }
    }
    LazyColumn(
        modifier = modifier.testTag(PROGRAM_ITEMS_TAG),
        state = listState,
        contentPadding = contentPadding,
    ) {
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
        items(uiState.items, key = ProgramItem::key, contentType = { it::class }) {
            when (it) {
                is ProgramItem.PhaseHeader -> PhaseHeader(it, callbacks.phases)
                is ProgramItem.Day -> DayHeading(it)
                is ProgramItem.Session -> SessionRow(it)
            }
        }
    }
}

@Composable
private fun overflowActions(
    uiState: ProgramUiState,
    callbacks: PhaseCallbacks,
): List<OverflowAction> {
    val addPhase = stringResource(R.string.program_add_phase)
    val lengthAndGap = stringResource(R.string.program_length_and_gap)
    return listOfNotNull(
        OverflowAction(addPhase, callbacks.onAdd).takeIf { uiState.canAddPhase },
        uiState.singlePhaseId?.let { id -> OverflowAction(lengthAndGap) { callbacks.onSettingsOpen(id) } },
    )
}

@Composable
private fun undoPrompt(undo: PhaseUndo): UndoPrompt {
    val name = phaseName(undo.name, undo.number)
    return UndoPrompt(undo.id, R.string.program_undo_message, stringResource(undo.message, name, undo.position))
}

@Composable
internal fun phaseName(
    name: String?,
    number: Int,
): String = name ?: stringResource(R.string.program_phase, number)

@Composable
private fun DayHeading(day: ProgramItem.Day) {
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 4.dp)) {
        Text(
            text = stringResource(R.string.program_day, day.number),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.semantics { heading() },
        )
        if (day.rest) {
            Text(
                text = stringResource(R.string.program_rest_day),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SessionRow(session: ProgramItem.Session) {
    Column(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = 24.dp, vertical = 8.dp),
    ) {
        Text(
            text = session.name ?: stringResource(R.string.program_session, session.number),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text =
                if (session.exercises == 0) {
                    stringResource(R.string.program_no_exercises)
                } else {
                    pluralStringResource(R.plurals.program_exercises, session.exercises, session.exercises)
                },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
