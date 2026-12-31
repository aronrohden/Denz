package dk.rohden.denz.workout.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.SetStatusIcon
import dk.rohden.denz.designsystem.decimalErrorMessage
import dk.rohden.denz.designsystem.labelResourceId
import dk.rohden.denz.designsystem.setValuesText
import dk.rohden.denz.designsystem.theme.withTabularFigures
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetProgress
import java.util.Locale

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
    onType: (String, SetField, String, Locale) -> Unit,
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
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                set.fields.forEach { field -> ValueField(set, field, assisted, units, onType) }
            }
        }
    }
}

@Composable
private fun RowScope.ValueField(
    set: WorkoutSetModel,
    field: SetField,
    assisted: Boolean,
    units: UnitDefaults,
    onType: (String, SetField, String, Locale) -> Unit,
) {
    val locale = LocalRegionalSettings.current.locale
    val focus = LocalFocusManager.current
    // What is being typed is kept as it is until the field is left.
    var typed by remember(set.id, field) { mutableStateOf<String?>(null) }
    val draft = set.drafts[field]
    OutlinedTextField(
        value = typed ?: draft?.text ?: setInputText(field, set.values, units, locale),
        onValueChange = {
            typed = it
            onType(set.id, field, it, locale)
        },
        modifier = Modifier.weight(1f).onFocusChanged { if (!it.isFocused) typed = null },
        textStyle = LocalTextStyle.current.withTabularFigures(),
        label = { Text(fieldLabel(field, assisted, units)) },
        supportingText = draft?.error?.let { error -> { Text(errorMessage(error, locale)) } },
        isError = draft?.error != null,
        keyboardOptions = KeyboardOptions(keyboardType = field.keyboardType, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        singleLine = true,
    )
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
