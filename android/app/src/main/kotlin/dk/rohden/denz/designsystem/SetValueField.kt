package dk.rohden.denz.designsystem

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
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
import dk.rohden.denz.designsystem.theme.withTabularFigures
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.program.validateNotes
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.Steps
import java.util.Locale

private val StepButtonSize = 56.dp

/**
 * A value of a set, with − and + buttons where [steps] are given. Screen readers can also step it from the value, and
 * hear it change.
 */
@Composable
fun SetValueField(
    setId: String,
    field: SetField,
    values: SetValues,
    draft: SetDraft?,
    assisted: Boolean,
    units: UnitDefaults,
    onType: (String, Locale) -> Unit,
    modifier: Modifier = Modifier,
    steps: Steps? = null,
    onStep: (Boolean) -> Unit = {},
) {
    val locale = LocalRegionalSettings.current.locale
    val focus = LocalFocusManager.current
    // What is being typed is kept as it is until the field is left or stepped.
    var typed by remember(setId, field) { mutableStateOf<String?>(null) }
    var focused by remember { mutableStateOf(false) }
    val label = fieldLabel(field, assisted, units)
    val increase = stringResource(R.string.stepper_increase, label)
    val decrease = stringResource(R.string.stepper_decrease, label)
    val step = { up: Boolean ->
        typed = null
        onStep(up)
    }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (steps != null) {
            StepButton(DenzIcons.Remove, decrease, steps.down != null, StepButtonSize) { step(false) }
        }
        OutlinedTextField(
            value = typed ?: draft?.text ?: setInputText(field, values, units, locale),
            onValueChange = {
                typed = it
                onType(it, locale)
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

/** Asks for the required values that are missing, or null while none is. */
@Composable
fun missingValuesText(
    missing: List<SetField>,
    assisted: Boolean,
): String? {
    val names =
        missing.map { field ->
            stringResource(
                when (field) {
                    SetField.REPS -> {
                        R.string.workout_missing_reps
                    }

                    SetField.WEIGHT -> {
                        if (assisted) R.string.workout_missing_assistance else R.string.workout_missing_weight
                    }

                    SetField.DISTANCE -> {
                        R.string.workout_missing_distance
                    }

                    SetField.DURATION -> {
                        R.string.workout_missing_duration
                    }
                },
            )
        }
    return when (names.size) {
        0 -> null
        1 -> stringResource(R.string.workout_enter, names[0])
        else -> stringResource(R.string.workout_enter_both, names[0], names[1])
    }
}

/** Why a typed note of at most [max] code points is not stored, or null while it is. */
@Composable
fun noteErrorText(
    typed: String,
    max: Int,
): String? =
    when {
        (validateNotes(typed) as? NameResult.Invalid)?.error == NameError.INVALID_CHARACTERS -> {
            stringResource(R.string.program_notes_invalid)
        }

        typed.codePointCount(0, typed.length) > max -> {
            pluralStringResource(R.plurals.program_notes_too_long, max, max)
        }

        else -> {
            null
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
