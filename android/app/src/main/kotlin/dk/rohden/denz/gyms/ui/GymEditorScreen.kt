package dk.rohden.denz.gyms.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.cappedContentWidth
import dk.rohden.denz.domain.exercise.NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.NameError

private val Spacing = 24.dp

const val GYM_EDITOR_TAG = "gym_editor"

/** [onMissing] is called when the gym to be edited does not exist. */
@Composable
fun GymEditorRoute(
    viewModel: GymEditorViewModel,
    onNavigateUp: () -> Unit,
    onDelete: (String) -> Unit,
    onMissing: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val leave by rememberUpdatedState(onMissing)
    LaunchedEffect(uiState.missing) { if (uiState.missing) leave() }
    val delete by rememberUpdatedState(onDelete)
    val actions =
        remember(viewModel) {
            GymEditorActions(
                onNameChange = viewModel::changeName,
                onSetDefault = viewModel::setDefault,
                onDelete = {
                    viewModel.flush()
                    delete(viewModel.gymId)
                },
                onEverythingAvailableChange = viewModel::setEverythingAvailable,
                onAvailableChange = viewModel::setAvailable,
                onDetailOpen = viewModel.detail::open,
                onDetailClose = viewModel.detail::close,
                onRangeChange = viewModel.detail::changeRange,
                onBarWeightChange = viewModel.detail::changeBarWeight,
                onUseDefault = viewModel.detail::useDefault,
                onPlatesUnlimitedChange = viewModel.plates::setUnlimited,
                onPlateSheetOpen = viewModel.plates::openSheet,
                onPlateSheetClose = viewModel.plates::closeSheet,
                onPlateAdd = viewModel.plates::add,
                onPairsChange = viewModel.plates::setPairs,
                onPlateRemove = viewModel.plates::remove,
                onUndo = viewModel.plates::undoRemove,
                onUndoPromptDismiss = viewModel.plates::dismissUndo,
            )
        }
    GymEditorScreen(uiState, actions, onNavigateUp, modifier)
}

@Composable
fun GymEditorScreen(
    uiState: GymEditorUiState,
    actions: GymEditorActions,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    DenzScaffold(
        title = stringResource(if (uiState.isNew) R.string.gym_new else R.string.gym_title),
        modifier = modifier,
        navigationIcon = {
            DenzIconButton(
                icon = DenzIcons.NavigateUp.drawable,
                label = stringResource(R.string.action_navigate_up),
                onClick = onNavigateUp,
            )
        },
        undoPrompt = uiState.undo,
        onUndo = actions.onUndo,
        onUndoPromptDismiss = actions.onUndoPromptDismiss,
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            if (!uiState.loaded || uiState.missing) return@Box
            val direction = LocalLayoutDirection.current
            LazyColumn(
                modifier =
                    Modifier
                        .cappedContentWidth()
                        .align(Alignment.TopCenter)
                        .consumeWindowInsets(padding)
                        .imePadding()
                        .testTag(GYM_EDITOR_TAG),
                contentPadding =
                    PaddingValues(
                        start = padding.calculateStartPadding(direction) + Spacing,
                        top = padding.calculateTopPadding() + Spacing,
                        end = padding.calculateEndPadding(direction) + Spacing,
                        bottom = padding.calculateBottomPadding() + Spacing,
                    ),
                verticalArrangement = Arrangement.spacedBy(Spacing),
            ) {
                item(key = "name") { NameField(uiState, actions.onNameChange) }
                if (uiState.stored) {
                    item(key = "default") { DefaultSwitch(uiState.isDefault, actions.onSetDefault) }
                    item(key = "delete") { Delete(uiState.isDefault, actions.onDelete) }
                    item(key = "everything-available") {
                        SwitchRow(
                            label = stringResource(R.string.gym_everything_available),
                            checked = uiState.inventory.everythingAvailable,
                            onCheckedChange = actions.onEverythingAvailableChange,
                        )
                    }
                    inventorySections(uiState.inventory, actions)
                }
            }
        }
    }
    val inventory = uiState.inventory
    if (inventory.everythingAvailable) return
    inventory.detail?.let { GymDetailSheetContent(it, inventory.weightUnit, actions) }
    if (inventory.addingPlate) GymPlateSheet(inventory.plates, inventory.weightUnit, actions)
}

/** A new gym starts with the keyboard in this field. */
@Composable
private fun NameField(
    uiState: GymEditorUiState,
    onNameChange: (String) -> Unit,
) {
    // Typed text is shown at once, without the round trip through the view model.
    var text by rememberSaveable { mutableStateOf(uiState.name) }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(Unit) { if (uiState.isNew && text.isEmpty()) focus.requestFocus() }
    val message = uiState.nameError?.message()
    OutlinedTextField(
        value = text,
        onValueChange = {
            val input = it.take(MAX_RETAINED_GYM_NAME_LENGTH)
            if (input != text) {
                text = input
                onNameChange(input)
            }
        },
        modifier =
            Modifier
                .fillMaxWidth()
                .focusRequester(focus)
                .semantics { if (message != null) error(message) },
        label = { Text(stringResource(R.string.item_name)) },
        isError = message != null,
        supportingText = message?.let { { Text(it) } },
        singleLine = true,
        keyboardOptions =
            KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
    )
}

@Composable
private fun NameError.message(): String =
    when (this) {
        NameError.EMPTY -> {
            stringResource(R.string.item_error_empty)
        }

        NameError.TOO_LONG -> {
            pluralStringResource(R.plurals.item_error_too_long, NAME_MAX_CODE_POINTS, NAME_MAX_CODE_POINTS)
        }

        NameError.INVALID_CHARACTERS -> {
            stringResource(R.string.item_error_invalid_characters)
        }

        // No gym is ever archived.
        NameError.DUPLICATE, NameError.DUPLICATE_ARCHIVED -> {
            stringResource(R.string.item_error_duplicate)
        }
    }

/** The default is only moved by switching it on at another gym. */
@Composable
private fun DefaultSwitch(
    isDefault: Boolean,
    onSetDefault: () -> Unit,
) {
    SwitchRow(
        label = stringResource(R.string.gym_default_switch),
        checked = isDefault,
        onCheckedChange = { onSetDefault() },
        enabled = !isDefault,
        hint = R.string.gym_default_locked.takeIf { isDefault },
    )
}

@Composable
internal fun SwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    @StringRes hint: Int? = null,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
                .heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (hint != null) Hint(hint)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun Delete(
    isDefault: Boolean,
    onDelete: () -> Unit,
) {
    if (isDefault) {
        Hint(R.string.gym_delete_unavailable)
    } else {
        TextButton(onClick = onDelete) { Text(stringResource(R.string.action_delete)) }
    }
}

@Composable
private fun Hint(text: Int) {
    Text(
        text = stringResource(text),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
