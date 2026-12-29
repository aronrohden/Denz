package dk.rohden.denz.programs.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.DragHandle
import dk.rohden.denz.designsystem.ItemMenu
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.OverflowAction
import dk.rohden.denz.designsystem.PinnedActionBar
import dk.rohden.denz.designsystem.ReorderableItem
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.cappedContentWidth
import dk.rohden.denz.designsystem.moveActions
import dk.rohden.denz.designsystem.rememberReorderState
import dk.rohden.denz.designsystem.screenReaderActions
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.recovery.ui.RecoveryWarningPill

const val SESSION_ITEMS_TAG = "session_items"

private const val HEADER_KEY = "header"
private const val ADD_KEY = "add"

/** What opens beside a session: the picker and the block editor. */
data class SessionNavigation(
    /** Null while the program is beside the session. */
    val onNavigateUp: (() -> Unit)? = {},
    val onMissing: () -> Unit = {},
    val onAddExercise: () -> Unit = {},
    val onSwapExercise: (String) -> Unit = {},
    val onOpenBlock: (String) -> Unit = {},
    val onAddFromFile: () -> Unit = {},
    val onChangeRecovery: (String) -> Unit = {},
)

@Composable
fun SessionRoute(
    viewModel: ProgramEditorViewModel,
    sessionId: String,
    navigation: SessionNavigation,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
    modifier: Modifier = Modifier,
    showsPrompts: Boolean = true,
    showsTimeSheet: Boolean = true,
) {
    val locale = LocalRegionalSettings.current.locale
    LaunchedEffect(viewModel, locale) { viewModel.formatIn(locale) }
    val uiState by remember(viewModel, sessionId) { viewModel.session(sessionId) }.collectAsStateWithLifecycle()
    val currentOnMissing by rememberUpdatedState(navigation.onMissing)
    LaunchedEffect(uiState.missing) { if (uiState.missing) currentOnMissing() }
    DisposableEffect(viewModel) { onDispose { viewModel.flush() } }
    val prompted = if (showsPrompts) uiState else uiState.copy(undo = null, message = null)
    val shown = if (showsTimeSheet) prompted else prompted.copy(time = null)
    SessionScreen(sessionId, shown, navigation, viewModel.callbacks, exerciseTitle, modifier)
}

/** A session with one summary line for each of its blocks, each headed by [exerciseTitle]. */
@Composable
fun SessionScreen(
    sessionId: String,
    uiState: SessionUiState,
    navigation: SessionNavigation,
    callbacks: ProgramCallbacks,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(enabled = uiState.inline != null) { callbacks.blocks.onInlineClose() }
    DenzScaffold(
        title = if (uiState.number == 0) "" else sessionName(uiState.name, uiState.number),
        modifier = modifier,
        navigationIcon = {
            navigation.onNavigateUp?.let { onNavigateUp ->
                DenzIconButton(
                    icon = DenzIcons.NavigateUp.drawable,
                    label = stringResource(R.string.action_navigate_up),
                    onClick = {
                        callbacks.blocks.onInlineClose()
                        onNavigateUp()
                    },
                )
            }
        },
        pinnedActions = {
            if (uiState.canAddBlock) {
                PinnedActionBar {
                    Button(onClick = navigation.onAddExercise) { Text(stringResource(R.string.program_add_exercise)) }
                }
            }
        },
        undoPrompt = uiState.undo?.takeIf { uiState.time == null }?.let { undoPrompt(it) },
        onUndo = callbacks.onUndo,
        onUndoPromptDismiss = callbacks.onUndoDismiss,
        messagePrompt = uiState.message,
        onMessageDismiss = callbacks.onMessageDismiss,
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            if (!uiState.loaded || uiState.missing) return@Box
            BlockList(
                sessionId,
                uiState,
                navigation,
                callbacks,
                exerciseTitle,
                padding,
                Modifier
                    .consumeWindowInsets(padding)
                    .imePadding()
                    .cappedContentWidth()
                    .align(Alignment.TopCenter),
            )
        }
    }
    uiState.time?.let { SessionTimeSheet(it, callbacks.sessions) }
}

@Composable
private fun BlockList(
    sessionId: String,
    uiState: SessionUiState,
    navigation: SessionNavigation,
    callbacks: ProgramCallbacks,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    ShowBarsAtContentTop(listState)
    val reorder = rememberReorderState(listState, callbacks.blocks.onReorder)
    val blocks = reorder.ordered(uiState.blocks, BlockItem::id) { sessionId.takeUnless { uiState.readOnly } }
    LazyColumn(
        modifier = modifier.testTag(SESSION_ITEMS_TAG),
        state = listState,
        contentPadding = contentPadding,
    ) {
        item(key = HEADER_KEY, contentType = HEADER_KEY) {
            SessionHeader(uiState) { callbacks.sessions.onTimeOpen(sessionId) }
        }
        items(blocks, key = BlockItem::id, contentType = { BlockItem::class }) { block ->
            ReorderableItem(reorder, block.id) { handle ->
                BlockRow(
                    block = block,
                    inline = uiState.inline?.takeIf { it.blockId == block.id },
                    navigation = navigation,
                    callbacks = callbacks.blocks,
                    recovery = callbacks.recovery,
                    exerciseTitle = exerciseTitle,
                    onShare = { callbacks.onShare(block.id) },
                    handleModifier = handle,
                    readOnly = uiState.readOnly,
                )
            }
        }
        if (uiState.canAddBlock) {
            item(key = ADD_KEY, contentType = ADD_KEY) {
                // The pinned button reads the same, so this one says where it adds.
                val description =
                    stringResource(R.string.program_add_exercise_to, sessionName(uiState.name, uiState.number))
                FlowRow(Modifier.padding(start = 12.dp)) {
                    TextButton(
                        onClick = navigation.onAddExercise,
                        modifier = Modifier.semantics { contentDescription = description },
                    ) {
                        Text(stringResource(R.string.program_add_exercise))
                    }
                    TextButton(onClick = navigation.onAddFromFile) {
                        Text(stringResource(R.string.program_add_from_file))
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionHeader(
    uiState: SessionUiState,
    onTimeOpen: () -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (uiState.readOnly) {
            uiState.timeOfDayMinutes?.let {
                Text(
                    text = clockTime(it),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            AssistChip(
                onClick = onTimeOpen,
                label = {
                    Text(
                        uiState.timeOfDayMinutes?.let { clockTime(it) }
                            ?: stringResource(R.string.program_session_set_time),
                    )
                },
            )
        }
        uiState.estimateMinutes?.let {
            Text(
                text = stringResource(R.string.program_estimate, it),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (uiState.blocks.isEmpty()) {
            Text(
                text = stringResource(R.string.program_no_exercises),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BlockRow(
    block: BlockItem,
    inline: InlineEdit?,
    navigation: SessionNavigation,
    callbacks: BlockCallbacks,
    recovery: RecoveryCallbacks,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier,
    handleModifier: Modifier = Modifier,
    readOnly: Boolean = false,
) {
    val name = block.name?.full ?: stringResource(R.string.program_missing_exercise)
    val moves =
        moveActions(!readOnly && block.canMoveUp, !readOnly && block.canMoveDown, { callbacks.onMoveUp(block.id) }) {
            callbacks.onMoveDown(block.id)
        }
    val swap = OverflowAction(stringResource(R.string.program_swap_exercise)) { navigation.onSwapExercise(block.id) }
    val duplicate = OverflowAction(stringResource(R.string.action_duplicate)) { callbacks.onDuplicate(block.id) }
    val remove = OverflowAction(stringResource(R.string.action_remove)) { callbacks.onRemove(block.id) }
    val share = OverflowAction(stringResource(R.string.action_share), onShare)
    val menu = listOfNotNull(swap, share, duplicate.takeIf { block.canDuplicate }, remove) + moves
    Column(modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (readOnly) {
                Spacer(Modifier.width(48.dp))
            } else {
                DragHandle(stringResource(R.string.program_reorder, name), handleModifier)
            }
            Column(
                Modifier
                    .weight(1f)
                    .clickable(onClickLabel = stringResource(R.string.program_open_block)) {
                        navigation.onOpenBlock(block.id)
                    }.heightIn(min = 48.dp)
                    .semantics(mergeDescendants = true) { heading() }
                    .screenReaderActions(moves)
                    .padding(vertical = 4.dp),
            ) {
                if (block.name != null) {
                    exerciseTitle(block.name)
                } else {
                    Text(text = name, style = MaterialTheme.typography.titleLarge)
                }
            }
            if (!readOnly) ItemMenu(stringResource(R.string.item_actions, name), menu)
        }
        Column(Modifier.padding(start = 60.dp, end = 16.dp)) {
            BlockSummaryLine(block, inline, callbacks, { navigation.onOpenBlock(block.id) }, readOnly = readOnly)
            block.recoveryPill?.let {
                RecoveryWarningPill(
                    model = it,
                    modifier = Modifier.padding(bottom = 4.dp),
                    readOnly = readOnly,
                    onMoveDay = recovery.onMoveDay,
                    onSwapExercise = { navigation.onSwapExercise(block.id) },
                    onChangeRecovery = navigation.onChangeRecovery,
                )
            }
            if (block.name == null && !readOnly) {
                TextButton(onClick = swap.onClick) { Text(swap.label) }
            }
        }
    }
}
