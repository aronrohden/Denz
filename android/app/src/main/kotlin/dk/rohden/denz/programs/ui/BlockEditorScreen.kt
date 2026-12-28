package dk.rohden.denz.programs.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import dk.rohden.denz.designsystem.IntStepper
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.cappedContentWidth
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.NOTES_MAX_CODE_POINTS

const val BLOCK_EDITOR_ITEMS_TAG = "block_editor_items"

/** Where the block editor leads. */
data class BlockEditorNavigation(
    /** Null while the session is beside the editor. */
    val onNavigateUp: (() -> Unit)? = {},
    /** What the arrow is called, which is not the same as that of a pane beside this one. */
    @StringRes val upLabel: Int = R.string.action_navigate_up,
    val onMissing: () -> Unit = {},
    val onSwapExercise: () -> Unit = {},
)

@Composable
fun BlockEditorRoute(
    viewModel: ProgramEditorViewModel,
    blockId: String,
    navigation: BlockEditorNavigation,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
    conventionLabel: @Composable (WeightConvention) -> String,
    modifier: Modifier = Modifier,
    showsPrompts: Boolean = true,
) {
    val locale = LocalRegionalSettings.current.locale
    LaunchedEffect(viewModel, locale) { viewModel.formatIn(locale) }
    val uiState by remember(viewModel, blockId) { viewModel.block(blockId) }.collectAsStateWithLifecycle()
    val currentOnMissing by rememberUpdatedState(navigation.onMissing)
    LaunchedEffect(uiState.missing) { if (uiState.missing) currentOnMissing() }
    DisposableEffect(viewModel) { onDispose { viewModel.flush() } }
    val shown = if (showsPrompts) uiState else uiState.copy(undo = null, message = null)
    BlockEditorScreen(shown, navigation, viewModel.callbacks, exerciseTitle, conventionLabel, modifier)
}

/** The editor of one block, where its sets are edited together or one by one. */
@Composable
fun BlockEditorScreen(
    uiState: BlockEditorUiState,
    navigation: BlockEditorNavigation,
    callbacks: ProgramCallbacks,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
    conventionLabel: @Composable (WeightConvention) -> String,
    modifier: Modifier = Modifier,
) {
    DenzScaffold(
        title =
            stringResource(if (uiState.readOnly) R.string.program_block_preview else R.string.program_block_editor),
        modifier = modifier,
        navigationIcon = {
            navigation.onNavigateUp?.let {
                DenzIconButton(
                    icon = DenzIcons.NavigateUp.drawable,
                    label = stringResource(navigation.upLabel),
                    onClick = it,
                )
            }
        },
        undoPrompt = uiState.undo?.let { undoPrompt(it) },
        onUndo = callbacks.onUndo,
        onUndoPromptDismiss = callbacks.onUndoDismiss,
        messagePrompt = uiState.message,
        onMessageDismiss = callbacks.onMessageDismiss,
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            if (!uiState.loaded || uiState.missing) return@Box
            BlockEditorList(
                uiState,
                navigation,
                callbacks.editor,
                exerciseTitle,
                conventionLabel,
                padding,
                Modifier
                    .consumeWindowInsets(padding)
                    .imePadding()
                    .cappedContentWidth()
                    .align(Alignment.TopCenter),
            )
        }
    }
}

@Composable
private fun BlockEditorList(
    uiState: BlockEditorUiState,
    navigation: BlockEditorNavigation,
    callbacks: BlockEditorCallbacks,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
    conventionLabel: @Composable (WeightConvention) -> String,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    ShowBarsAtContentTop(listState)
    val inset = Modifier.fillMaxWidth().padding(horizontal = 24.dp)
    LazyColumn(
        modifier = modifier.testTag(BLOCK_EDITOR_ITEMS_TAG),
        state = listState,
        contentPadding = contentPadding,
    ) {
        item(key = "exercise") {
            val swap = navigation.onSwapExercise.takeUnless { uiState.readOnly }
            ExerciseSection(uiState.name, swap, exerciseTitle, inset)
        }
        if (uiState.readOnly) {
            previewItems(uiState, conventionLabel, inset)
            return@LazyColumn
        }
        if (uiState.options.isNotEmpty()) {
            item(key = "options") {
                OptionChips(uiState.options, conventionLabel, { callbacks.onOption(uiState.blockId, it) }, inset)
            }
        }
        item(key = "notes") {
            NotesField(uiState, { callbacks.onNotesChange(uiState.blockId, it) }, inset)
        }
        warmupItems(uiState, callbacks, inset)
        workingItems(uiState, callbacks, inset)
    }
}

private fun LazyListScope.warmupItems(
    uiState: BlockEditorUiState,
    callbacks: BlockEditorCallbacks,
    modifier: Modifier,
) {
    item(key = "warmups") { SectionHeading(R.string.program_warmup_sets, modifier) }
    items(uiState.warmups, key = { it.setId.orEmpty() }) { SetRow(uiState, it, callbacks, modifier) }
    if (uiState.canAddSet) {
        item(key = "addWarmup") {
            Box(modifier) {
                TextButton(onClick = { callbacks.onAddWarmup(uiState.blockId) }) {
                    Text(stringResource(R.string.program_add_warmup))
                }
            }
        }
    }
}

private fun LazyListScope.workingItems(
    uiState: BlockEditorUiState,
    callbacks: BlockEditorCallbacks,
    modifier: Modifier,
) {
    item(key = "working") { SectionHeading(R.string.program_working_sets, modifier) }
    val shared = uiState.shared
    if (shared != null) {
        item(key = "count") {
            IntStepper(
                label = stringResource(R.string.program_sets),
                value = uiState.setCount,
                min = 1,
                max = uiState.maxSetCount,
                valueText = uiState.setCount.toString(),
                onValueChange = { callbacks.onSetCount(uiState.blockId, it) },
                modifier = modifier,
            )
        }
        item(key = "shared") { SetRow(uiState, shared, callbacks, modifier) }
    } else {
        items(uiState.working, key = { it.setId.orEmpty() }) { SetRow(uiState, it, callbacks, modifier) }
    }
    if (uiState.unknown.isNotEmpty()) {
        item(key = "unknown") {
            Text(
                text =
                    pluralStringResource(
                        R.plurals.program_unknown_sets,
                        uiState.unknown.size,
                        uiState.unknown.size,
                    ),
                style = MaterialTheme.typography.bodyMedium,
                modifier = modifier.padding(vertical = 8.dp),
            )
        }
        items(uiState.unknown, key = { it.setId.orEmpty() }) { PreviewSetRow(uiState, it, modifier) }
    }
    item(key = "mode") { ModeActions(uiState, callbacks, modifier) }
}

@Composable
private fun ModeActions(
    uiState: BlockEditorUiState,
    callbacks: BlockEditorCallbacks,
    modifier: Modifier = Modifier,
) {
    FlowRow(modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (uiState.customised) {
            if (uiState.canAddSet) {
                OutlinedButton(onClick = { callbacks.onAddSet(uiState.blockId) }) {
                    Text(stringResource(R.string.program_add_set))
                }
            }
            OutlinedButton(onClick = { callbacks.onSameForAll(uiState.blockId) }) {
                Text(stringResource(R.string.program_same_for_all))
            }
        } else {
            OutlinedButton(onClick = { callbacks.onCustomise(uiState.blockId) }) {
                Text(stringResource(R.string.program_customise))
            }
        }
    }
}

@Composable
internal fun SectionHeading(
    @StringRes title: Int,
    modifier: Modifier = Modifier,
) {
    Text(
        text = stringResource(title),
        style = MaterialTheme.typography.titleLarge,
        modifier = modifier.padding(top = 16.dp, bottom = 8.dp).semantics { heading() },
    )
}

@Composable
private fun ExerciseSection(
    name: ExerciseName?,
    onSwap: (() -> Unit)?,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.semantics(mergeDescendants = true) { heading() }) {
            if (name != null) {
                exerciseTitle(name)
            } else {
                Text(
                    text = stringResource(R.string.program_missing_exercise),
                    style = MaterialTheme.typography.titleLarge,
                )
            }
        }
        onSwap?.let { TextButton(onClick = it) { Text(stringResource(R.string.program_swap_exercise)) } }
    }
}

@Composable
private fun OptionChips(
    options: List<OptionItem>,
    conventionLabel: @Composable (WeightConvention) -> String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            val label = optionLabel(option, conventionLabel)
            FilterChip(
                selected = option.selected,
                onClick = { onSelect(option.id) },
                label = { Text(label) },
            )
        }
    }
}

@Composable
private fun NotesField(
    uiState: BlockEditorUiState,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    TypedNameField(
        label = R.string.program_notes,
        value = uiState.notes,
        resets = uiState.notesResets,
        error =
            uiState.notesError?.let {
                if (it == NameError.TOO_LONG) {
                    pluralStringResource(R.plurals.program_notes_too_long, NOTES_MAX_CODE_POINTS, NOTES_MAX_CODE_POINTS)
                } else {
                    stringResource(R.string.program_notes_invalid)
                }
            },
        onValueChange = onChange,
        modifier = modifier.padding(vertical = 8.dp),
        id = uiState.blockId,
        multiline = true,
    )
}
