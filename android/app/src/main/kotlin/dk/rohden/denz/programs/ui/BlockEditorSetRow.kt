package dk.rohden.denz.programs.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DurationEntry
import dk.rohden.denz.designsystem.DurationStepper
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.decimalErrorMessage
import dk.rohden.denz.designsystem.theme.withTabularFigures
import dk.rohden.denz.domain.exercise.COOLDOWN_SECONDS
import dk.rohden.denz.domain.exercise.COOLDOWN_STEP_SECONDS
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.cooldownText
import dk.rohden.denz.domain.exercise.parseCooldown
import dk.rohden.denz.domain.program.TargetField
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import kotlin.math.roundToInt

private const val SECONDS_PER_MINUTE = 60
private const val SHARED_ROW = "all"

fun setRowTag(setId: String?): String = "set_row_${setId ?: SHARED_ROW}"

@Composable
internal fun setTitle(row: SetRowItem): String? =
    when {
        row.setId == null -> null
        row.warmup -> stringResource(R.string.program_warmup_number, row.number)
        else -> stringResource(R.string.program_set_number, row.number)
    }

/** The targets and cooldown of one set, or of all working sets. */
@Composable
internal fun SetRow(
    uiState: BlockEditorUiState,
    row: SetRowItem,
    callbacks: BlockEditorCallbacks,
    modifier: Modifier = Modifier,
) {
    val title = setTitle(row)

    Column(modifier.testTag(setRowTag(row.setId)).padding(vertical = 8.dp)) {
        if (title != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                if (row.canRemove) {
                    DenzIconButton(
                        icon = DenzIcons.Delete.drawable,
                        label = stringResource(R.string.program_remove_set, title),
                        onClick = { callbacks.onRemoveSet(uiState.blockId, row.setId.orEmpty()) },
                    )
                }
            }
        }
        // A field grows with the font, as a label that wraps would be drawn over what is above the field.
        val maxFieldWidth = 280.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            row.targets.forEach { target ->
                TargetTextField(
                    ref = SetFieldRef(uiState.blockId, row.setId, target.field),
                    target = target,
                    label = targetLabel(target.field, uiState),
                    revision = uiState.revision,
                    callbacks = callbacks,
                    modifier = Modifier.widthIn(min = 140.dp, max = maxFieldWidth),
                )
            }
        }
        Cooldown(
            label =
                title?.let { stringResource(R.string.program_cooldown_of, it) }
                    ?: stringResource(R.string.exercise_cooldown),
            row = row,
            onChange = { callbacks.onCooldown(uiState.blockId, row.setId, it) },
        )
    }
}

@Composable
internal fun targetLabel(
    field: TargetField,
    uiState: BlockEditorUiState,
): String {
    val weightUnit = stringResource(if (uiState.weightUnit == WeightUnit.KG) R.string.unit_kg else R.string.unit_lb)
    return when (field) {
        TargetField.REPS -> {
            stringResource(R.string.program_reps)
        }

        TargetField.WEIGHT -> {
            val label =
                when (uiState.convention) {
                    WeightConvention.Known.PER_HAND -> R.string.program_weight_per_hand_in
                    WeightConvention.Known.ASSISTED -> R.string.program_assistance_in
                    else -> R.string.program_weight_in
                }
            stringResource(label, weightUnit)
        }

        TargetField.DISTANCE -> {
            val unit = if (uiState.distanceUnit == DistanceUnit.KM) R.string.unit_km else R.string.unit_mi
            stringResource(R.string.program_distance_in, stringResource(unit))
        }

        TargetField.DURATION -> {
            stringResource(R.string.program_time)
        }

        TargetField.COOLDOWN -> {
            stringResource(R.string.exercise_cooldown)
        }
    }
}

// What is typed shows at once. A field without the focus always shows the plan.
@Composable
private fun TargetTextField(
    ref: SetFieldRef,
    target: TargetItem,
    label: String,
    revision: Int,
    callbacks: BlockEditorCallbacks,
    modifier: Modifier = Modifier,
) {
    var value by
        rememberSaveable(ref.blockId, ref.setId, ref.field, revision, stateSaver = TextFieldValue.Saver) {
            mutableStateOf(TextFieldValue(target.text))
        }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(target.text, focused) {
        if (!focused && value.text != target.text) value = TextFieldValue(target.text)
    }
    val focusManager = LocalFocusManager.current
    val error = target.error?.let { targetErrorMessage(it) }
    OutlinedTextField(
        value = value,
        onValueChange = {
            val typed = it.text != value.text
            value = it
            if (typed) callbacks.onType(ref, it.text)
        },
        modifier =
            modifier.onFocusChanged {
                if (focused && !it.isFocused) callbacks.onFieldLeave(ref)
                focused = it.isFocused
            },
        textStyle = LocalTextStyle.current.withTabularFigures(),
        label = { Text(label) },
        supportingText = error?.let { { Text(it) } },
        isError = error != null,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType(ref.field), imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        singleLine = true,
    )
}

private fun keyboardType(field: TargetField): KeyboardType =
    when (field) {
        TargetField.REPS -> KeyboardType.Number

        TargetField.WEIGHT, TargetField.DISTANCE -> KeyboardType.Decimal

        // Number keyboards have no colon.
        TargetField.DURATION, TargetField.COOLDOWN -> KeyboardType.Text
    }

@Composable
private fun targetErrorMessage(error: TargetError): String =
    when (error) {
        is TargetError.Number -> {
            val number = error.error
            val locale = LocalRegionalSettings.current.locale
            decimalErrorMessage(number.reason, locale, number.min..number.max, number.fractionDigits)
        }

        TargetError.Time -> {
            stringResource(R.string.program_time_invalid)
        }
    }

@Composable
private fun Cooldown(
    label: String,
    row: SetRowItem,
    onChange: (Int?) -> Unit,
) {
    val seconds = row.cooldownSeconds
    val mark =
        stringResource(
            if (row.followsExercise) R.string.program_cooldown_default else R.string.program_cooldown_overridden,
        )
    val minutes = seconds / SECONDS_PER_MINUTE
    val rest = seconds % SECONDS_PER_MINUTE
    val spoken =
        stringResource(
            R.string.exercise_cooldown_spoken,
            pluralStringResource(R.plurals.exercise_cooldown_minutes, minutes, minutes),
            pluralStringResource(R.plurals.exercise_cooldown_seconds, rest, rest),
        )
    Column {
        DurationStepper(
            label = label,
            value = seconds,
            min = COOLDOWN_SECONDS.first,
            max = COOLDOWN_SECONDS.last,
            valueText = cooldownText(seconds),
            spokenValue = stringResource(R.string.program_joined, spoken, mark),
            onValueChange = {
                // An exercise's cooldown from another app version may lie between two steps.
                onChange((it.toDouble() / COOLDOWN_STEP_SECONDS).roundToInt() * COOLDOWN_STEP_SECONDS)
            },
            modifier = Modifier.fillMaxWidth(),
            supportingText = mark,
            step = COOLDOWN_STEP_SECONDS,
            entry =
                DurationEntry(
                    label = stringResource(R.string.stepper_enter_minutes_seconds),
                    format = ::cooldownText,
                    parse = ::parseCooldown,
                    keyboardType = KeyboardType.Text,
                ),
        )
        if (!row.followsExercise) {
            TextButton(onClick = { onChange(null) }) { Text(stringResource(R.string.program_cooldown_use_default)) }
        }
    }
}
