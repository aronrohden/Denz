package dk.rohden.denz.designsystem

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import dk.rohden.denz.R

private const val MAX_ENTRY_LENGTH = 4

/**
 * A whole number with buttons to step it and, on tapping the value, text entry. The buttons stop at [min]
 * and [max]; a typed number outside it is refused with the range. Every confirmed entry is passed on, also one equal to
 * [value], so that a value that follows a default can be fixed there.
 * Screen readers see one adjustable value named [label] with the state [valueText].
 */
@Composable
fun IntStepper(
    label: String,
    value: Int,
    min: Int,
    max: Int,
    valueText: String,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    onStep: ((Int) -> Unit)? = null,
) {
    var entering by rememberSaveable { mutableStateOf(false) }
    val change = { next: Int ->
        val bounded = next.coerceIn(min, max)
        if (bounded != value) onValueChange(bounded)
    }
    val step: (Int) -> Unit = { amount -> onStep?.invoke(amount) ?: change(value + amount) }
    val increase = stringResource(R.string.stepper_increase, label)
    val decrease = stringResource(R.string.stepper_decrease, label)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            StepButton(DenzIcons.Remove, decrease, enabled = value > min) { step(-1) }
            StepperValue(
                label = label,
                value = value,
                min = min,
                max = max,
                step = 1,
                valueText = valueText,
                supportingText = null,
                spokenValue = valueText,
                onChange = change,
                onStep = onStep,
                onEnter = { entering = true },
                modifier = Modifier.weight(1f),
            )
            StepButton(DenzIcons.Add, increase, enabled = value < max) { step(1) }
        }
        if (supportingText != null) {
            Text(
                text = supportingText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
    if (entering) {
        NumberDialog(
            title = label,
            initial = value,
            min = min,
            max = max,
            onConfirm = {
                onValueChange(it)
                entering = false
            },
            onDismiss = { entering = false },
        )
    }
}

@Composable
private fun NumberDialog(
    title: String,
    initial: Int,
    min: Int,
    max: Int,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial.toString()) }
    val entered = text.trim().toIntOrNull()?.takeIf { it in min..max }
    KeepListItem()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(MAX_ENTRY_LENGTH) },
                supportingText =
                    if (entered == null) {
                        {
                            Text(
                                stringResource(
                                    R.string.decimal_error_out_of_range,
                                    min.toString(),
                                    max.toString(),
                                ),
                            )
                        }
                    } else {
                        null
                    },
                isError = entered == null,
                label = { Text(stringResource(R.string.stepper_enter_number)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        },
        confirmButton = {
            TextButton(onClick = { entered?.let(onConfirm) }, enabled = entered != null) {
                Text(stringResource(R.string.stepper_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.account_cancel)) }
        },
    )
}
