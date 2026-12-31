package dk.rohden.denz.workout.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.SetStatusIcon
import dk.rohden.denz.designsystem.StepButton
import dk.rohden.denz.designsystem.decimalErrorMessage
import dk.rohden.denz.designsystem.labelResourceId
import dk.rohden.denz.designsystem.setValuesText
import dk.rohden.denz.designsystem.theme.withTabularFigures
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetProgress
import java.util.Locale

private val StepButtonSize = 56.dp

/** What the value fields of a set do. */
@Immutable
internal data class ValueInput(
    val onType: (String, SetField, String, Locale) -> Unit,
    val onStep: (String, SetField, Boolean) -> Unit,
)

/**
 * One set with its status and values. The current set has value fields; a completed one opens them on a tap while
 * [onToggle] is given.
 */
@Composable
internal fun SetRow(
    set: WorkoutSetModel,
    assisted: Boolean,
    units: UnitDefaults,
    editing: Boolean,
    onToggle: () -> Unit,
    input: ValueInput,
    modifier: Modifier = Modifier,
) {
    val editable = set.status == SetProgress.COMPLETED && set.fields.isNotEmpty()
    val label =
        set.number?.let { stringResource(R.string.workout_set_number, it) } ?: stringResource(R.string.workout_warmup)
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .then(if (editable) Modifier.clickable(onClick = onToggle) else Modifier)
                    .semantics(mergeDescendants = true) {}
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 24.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SetStatusIcon(set.status, Modifier.size(24.dp))
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelLarge)
                val values = setValuesText(set.values, units, assisted)
                if (values.isNotEmpty()) Text(values, style = MaterialTheme.typography.bodyLarge)
            }
        }
        val showsFields = set.status == SetProgress.CURRENT || (editable && editing)
        if (set.fields.isNotEmpty() && showsFields) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                set.fields.forEach { field -> ValueField(set, field, assisted, units, input) }
            }
        }
    }
}

/** A value with its − and + buttons. Screen readers can also step it from the value, and hear it change. */
@Composable
private fun ValueField(
    set: WorkoutSetModel,
    field: SetField,
    assisted: Boolean,
    units: UnitDefaults,
    input: ValueInput,
) {
    val locale = LocalRegionalSettings.current.locale
    val focus = LocalFocusManager.current
    // What is being typed is kept as it is until the field is left or stepped.
    var typed by remember(set.id, field) { mutableStateOf<String?>(null) }
    var focused by remember { mutableStateOf(false) }
    val draft = set.drafts[field]
    val label = fieldLabel(field, assisted, units)
    val increase = stringResource(R.string.stepper_increase, label)
    val decrease = stringResource(R.string.stepper_decrease, label)
    val steps = set.steps[field]
    val step = { up: Boolean ->
        typed = null
        input.onStep(set.id, field, up)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (steps != null) {
            StepButton(DenzIcons.Remove, decrease, steps.down != null, StepButtonSize) { step(false) }
        }
        OutlinedTextField(
            value = typed ?: draft?.text ?: setInputText(field, set.values, units, locale),
            onValueChange = {
                typed = it
                input.onType(set.id, field, it, locale)
            },
            modifier =
                Modifier
                    .weight(1f)
                    .onFocusChanged {
                        focused = it.isFocused
                        if (!it.isFocused) typed = null
                    }.semantics {
                        // While it is typed in, every key would be announced twice.
                        if (!focused) liveRegion = LiveRegionMode.Polite
                        customActions =
                            listOfNotNull(
                                CustomAccessibilityAction(increase) {
                                    step(true)
                                    true
                                }.takeIf { steps?.up != null },
                                CustomAccessibilityAction(decrease) {
                                    step(false)
                                    true
                                }.takeIf { steps?.down != null },
                            )
                    },
            textStyle = LocalTextStyle.current.withTabularFigures(),
            label = { Text(label) },
            supportingText = draft?.error?.let { error -> { Text(errorMessage(error, locale)) } },
            isError = draft?.error != null,
            keyboardOptions = KeyboardOptions(keyboardType = field.keyboardType, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            singleLine = true,
        )
        if (steps != null) {
            StepButton(DenzIcons.Add, increase, steps.up != null, StepButtonSize) { step(true) }
        }
    }
}

private val SetField.keyboardType: KeyboardType
    get() =
        when (this) {
            SetField.REPS -> KeyboardType.Number

            SetField.WEIGHT, SetField.DISTANCE -> KeyboardType.Decimal

            // A time is typed with colons.
            SetField.DURATION -> KeyboardType.Text
        }

@Composable
private fun fieldLabel(
    field: SetField,
    assisted: Boolean,
    units: UnitDefaults,
): String =
    when (field) {
        SetField.REPS -> {
            stringResource(R.string.workout_field_reps)
        }

        SetField.WEIGHT -> {
            stringResource(
                if (assisted) R.string.workout_field_assistance else R.string.workout_field_weight,
                stringResource(units.weightUnit.labelResourceId),
            )
        }

        SetField.DISTANCE -> {
            stringResource(R.string.workout_field_distance, stringResource(units.distanceUnit.labelResourceId))
        }

        SetField.DURATION -> {
            stringResource(R.string.program_time)
        }
    }

@Composable
private fun errorMessage(
    error: SetInputError,
    locale: Locale,
): String =
    when (error) {
        is SetInputError.Number -> {
            decimalErrorMessage(error.reason, locale, error.min..error.max, error.fractionDigits)
        }

        SetInputError.Time -> {
            stringResource(R.string.program_time_invalid)
        }
    }
