package dk.rohden.denz.exercises.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.HandOverSharedFile
import dk.rohden.denz.designsystem.OverflowAction
import dk.rohden.denz.designsystem.SelectOption
import dk.rohden.denz.domain.exercise.ALTERNATE_NAMES_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.ALTERNATE_NAMES_MAX_COUNT
import dk.rohden.denz.domain.exercise.AlternateNamesError
import dk.rohden.denz.domain.exercise.MOVEMENT_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.domain.exercise.NamingHint

private enum class MuscleRole(
    @StringRes val label: Int,
) {
    PRIMARY(R.string.exercise_muscle_primary),
    SECONDARY(R.string.exercise_muscle_secondary),
    TERTIARY(R.string.exercise_muscle_tertiary),
}

/** [onMissing] is called when the exercise to be edited does not exist. */
@Composable
fun ExerciseEditorRoute(
    viewModel: ExerciseEditorViewModel,
    onNavigateUp: () -> Unit,
    onMissing: () -> Unit,
    onShare: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    HandOverSharedFile(uiState.sharedFile, onShare, viewModel::onShared)
    val leave by rememberUpdatedState(onMissing)
    LaunchedEffect(uiState.missing) { if (uiState.missing) leave() }
    ExerciseEditorScreen(
        uiState = uiState,
        actions =
            ExerciseEditorActions(
                onMovementChange = viewModel::changeMovement,
                onAlternateNamesChange = viewModel::changeAlternateNames,
                onVariationChoose = { viewModel.variations.choose(it) },
                onVariationRemove = { viewModel.variations.remove(it) },
                onVariationAdd = { viewModel.variations.addNew(it) },
                onMuscleChoose = { role, muscleId -> viewModel.muscles.choose(muscleId, role) },
                onMuscleRemove = { viewModel.muscles.remove(it) },
                onMuscleAdd = { role, name -> viewModel.muscles.addNew(name, role) },
                onEquipmentAdd = { viewModel.options.add(it) },
                onOptionOpen = { viewModel.options.showDetails(it) },
                onOptionClose = { viewModel.options.showDetails(null) },
                onConventionChoose = { viewModel.options.chooseConvention(it) },
                onPbMinRepsChange = { viewModel.options.thresholds.setMinReps(it) },
                onPbDistanceChange = { input, locale -> viewModel.options.thresholds.changeDistance(input, locale) },
                onPbDistanceClear = { viewModel.options.thresholds.clearDistance() },
                onOptionRemove = { viewModel.removeOption(it) },
                onOptionArchive = { viewModel.options.removals.archive(it) },
                onArchiveInstead = { viewModel.options.removals.archiveInstead(it) },
                onRefusalDismiss = { viewModel.dismissRefusal(it) },
                onUndo = { viewModel.options.removals.undo(it) },
                onUndoPromptDismiss = { viewModel.options.removals.promptHandled(it) },
                onTrackingTypeChoose = { viewModel.settings.setTrackingType(it) },
                onIconChoose = { viewModel.settings.setIcon(it) },
                onCooldownChange = { viewModel.settings.setCooldown(it) },
                onShare = viewModel::share,
            ),
        onNavigateUp = onNavigateUp,
        modifier = modifier,
    )
}

/** The essentials first; the rest is under "More". */
@Composable
fun ExerciseEditorScreen(
    uiState: ExerciseEditorUiState,
    actions: ExerciseEditorActions,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var pickingVariation by rememberSaveable { mutableStateOf(false) }
    var pickingMuscle by rememberSaveable { mutableStateOf<MuscleRole?>(null) }
    var more by rememberSaveable { mutableStateOf(false) }
    var pickingEquipment by rememberSaveable { mutableStateOf(false) }
    val title = if (uiState.isNew) R.string.exercise_new_title else R.string.exercise_title
    val share = OverflowAction(stringResource(R.string.action_share), actions.onShare)
    EditorScreen(
        title = stringResource(title),
        ready = uiState.loaded && !uiState.missing,
        onNavigateUp = onNavigateUp,
        modifier = modifier,
        overflowActions = if (uiState.shareable) listOf(share) else emptyList(),
        undoPrompt = uiState.undoPrompt,
        onUndo = actions.onUndo,
        onUndoPromptDismiss = actions.onUndoPromptDismiss,
        messagePrompt = uiState.refusedPrompt,
        onMessageAction = actions.onArchiveInstead,
        onMessageDismiss = actions.onRefusalDismiss,
    ) {
        if (uiState.name.full.isNotEmpty()) ExerciseTitle(uiState.name)
        EditorPills(uiState)
        MovementField(uiState, actions.onMovementChange)
        Variations(uiState.variations, { pickingVariation = true }, actions.onVariationRemove)
        EquipmentOptions(uiState, actions) { pickingEquipment = true }
        TrackingTypeChoice(uiState, actions.onTrackingTypeChoose)
        MuscleField(MuscleRole.PRIMARY, uiState.muscles, { pickingMuscle = it }, actions.onMuscleRemove)
        MoreToggle(more) { more = !more }
        if (more) {
            AlternateNamesField(uiState, actions.onAlternateNamesChange)
            MuscleField(MuscleRole.SECONDARY, uiState.muscles, { pickingMuscle = it }, actions.onMuscleRemove)
            MuscleField(MuscleRole.TERTIARY, uiState.muscles, { pickingMuscle = it }, actions.onMuscleRemove)
            IconChoice(uiState.icon, actions.onIconChoose)
            CooldownStepper(uiState.cooldownSeconds, actions.onCooldownChange)
        }
    }
    if (pickingVariation) {
        VariationPicker(
            uiState = uiState,
            onChoose = actions.onVariationChoose,
            onAdd = actions.onVariationAdd,
            onDismiss = { pickingVariation = false },
        )
    }
    if (pickingEquipment) {
        EquipmentPicker(uiState, actions.onEquipmentAdd) { pickingEquipment = false }
    }
    uiState.optionSheet?.let { OptionDetails(it, actions) }
    pickingMuscle?.let { role ->
        MusclePicker(
            title = stringResource(role.label),
            uiState = uiState,
            onChoose = { actions.onMuscleChoose(role.ordinal, it) },
            onAdd = { actions.onMuscleAdd(role.ordinal, it) },
            onDismiss = { pickingMuscle = null },
        )
    }
}

@Composable
private fun MovementField(
    uiState: ExerciseEditorUiState,
    onMovementChange: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DraftField(
            storedText = uiState.movement,
            label = stringResource(R.string.exercise_movement),
            message = uiState.movementError?.movementMessage(),
            maxLength = MAX_RETAINED_MOVEMENT_LENGTH,
            onTextChange = onMovementChange,
            focusWhenEmpty = uiState.isNew,
            capitalization = KeyboardCapitalization.Words,
        )
        uiState.hints.forEach {
            Text(
                text = it.message(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NameError.movementMessage(): String =
    when (this) {
        NameError.TOO_LONG -> {
            pluralStringResource(
                R.plurals.exercise_movement_error_too_long,
                MOVEMENT_MAX_CODE_POINTS,
                MOVEMENT_MAX_CODE_POINTS,
            )
        }

        NameError.INVALID_CHARACTERS -> {
            stringResource(R.string.exercise_movement_error_invalid_characters)
        }

        // A movement can be shared, so it is never a duplicate.
        NameError.EMPTY, NameError.DUPLICATE, NameError.DUPLICATE_ARCHIVED -> {
            stringResource(R.string.exercise_movement_error_empty)
        }
    }

@Composable
private fun NamingHint.message(): String =
    when (this) {
        NamingHint.SameName -> stringResource(R.string.exercise_hint_same_name)
        is NamingHint.KnownAs -> stringResource(R.string.exercise_hint_known_as, exercise, alternateName)
        is NamingHint.StartsWithVariation -> stringResource(R.string.exercise_hint_variation, variation)
        is NamingHint.StartsWithEquipment -> stringResource(R.string.exercise_hint_equipment, equipment)
    }

@Composable
private fun Variations(
    chosen: List<SelectOption>,
    onAdd: () -> Unit,
    onRemove: (String) -> Unit,
) {
    Column {
        Text(
            text = stringResource(R.string.exercise_variations),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        chosen.forEach {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = it.label,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                RemoveButton(it.label) { onRemove(it.id) }
            }
        }
        TextButton(onClick = onAdd) { Text(stringResource(R.string.variation_add)) }
    }
}

@Composable
private fun MuscleField(
    role: MuscleRole,
    muscles: List<SelectOption>,
    onPick: (MuscleRole) -> Unit,
    onRemove: (String) -> Unit,
) {
    val muscle = muscles.getOrNull(role.ordinal)
    val available = role.ordinal <= muscles.size
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier
                    .weight(1f)
                    .clickable(enabled = available, role = Role.Button) { onPick(role) }
                    .heightIn(min = 48.dp)
                    .padding(vertical = 4.dp),
            ) {
                Text(
                    text = stringResource(role.label),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = muscle?.label ?: stringResource(R.string.exercise_muscle_none),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (muscle != null) RemoveButton(muscle.label) { onRemove(muscle.id) }
        }
        if (role == MuscleRole.PRIMARY && muscle == null) {
            Text(
                text = stringResource(R.string.exercise_no_muscles_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun RemoveButton(
    name: String,
    onClick: () -> Unit,
) {
    DenzIconButton(
        icon = DenzIcons.Close.drawable,
        label = stringResource(R.string.exercise_remove, name),
        onClick = onClick,
    )
}

@Composable
private fun MoreToggle(
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    TextButton(
        onClick = onToggle,
        modifier =
            Modifier.semantics {
                val toggle = {
                    onToggle()
                    true
                }
                if (expanded) collapse(action = toggle) else expand(action = toggle)
            },
    ) {
        Text(stringResource(if (expanded) R.string.exercise_less else R.string.exercise_more))
    }
}

@Composable
private fun AlternateNamesField(
    uiState: ExerciseEditorUiState,
    onAlternateNamesChange: (String) -> Unit,
) {
    DraftField(
        storedText = uiState.alternateNames,
        label = stringResource(R.string.exercise_alternate_names),
        message = uiState.alternateNamesError?.message(),
        maxLength = MAX_RETAINED_ALTERNATE_NAMES_LENGTH,
        onTextChange = onAlternateNamesChange,
        hint = stringResource(R.string.exercise_alternate_names_hint),
        capitalization = KeyboardCapitalization.Words,
    )
}

@Composable
private fun AlternateNamesError.message(): String =
    when (this) {
        AlternateNamesError.TOO_MANY -> {
            pluralStringResource(
                R.plurals.exercise_alternate_names_error_too_many,
                ALTERNATE_NAMES_MAX_COUNT,
                ALTERNATE_NAMES_MAX_COUNT,
            )
        }

        AlternateNamesError.NAME_TOO_LONG -> {
            pluralStringResource(
                R.plurals.exercise_alternate_names_error_name_too_long,
                MOVEMENT_MAX_CODE_POINTS,
                MOVEMENT_MAX_CODE_POINTS,
            )
        }

        AlternateNamesError.TOTAL_TOO_LONG -> {
            pluralStringResource(
                R.plurals.exercise_alternate_names_error_total_too_long,
                ALTERNATE_NAMES_MAX_CODE_POINTS,
                ALTERNATE_NAMES_MAX_CODE_POINTS,
            )
        }

        AlternateNamesError.INVALID_CHARACTERS -> {
            stringResource(R.string.exercise_alternate_names_error_invalid_characters)
        }
    }
