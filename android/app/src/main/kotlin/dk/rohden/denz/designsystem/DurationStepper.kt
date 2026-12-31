package dk.rohden.denz.designsystem

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private const val REPEAT_DELAY_MILLIS = 500L
private const val REPEAT_INTERVAL_MILLIS = 100L
private const val MAX_ENTRY_LENGTH = 6

/** How a period is typed: [format] gives the text to start from, and [parse] is null for text it cannot read. */
@Immutable
data class DurationEntry(
    val label: String,
    val format: (Int) -> String,
    val parse: (String) -> Int?,
    val keyboardType: KeyboardType = KeyboardType.Number,
)

/**
 * A period with buttons to step it and, on tapping the value, text entry. Values stay within [min] and [max] and move
 * in [step]s. Without [entry] the period is typed in whole hours.
 * Screen readers see one adjustable value named [label] with the state [spokenValue].
 */
@Composable
fun DurationStepper(
    label: String,
    value: Int,
    min: Int,
    max: Int,
    valueText: String,
    spokenValue: String,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    step: Int = 1,
    entry: DurationEntry? = null,
    enabled: Boolean = true,
) {
    var entering by rememberSaveable { mutableStateOf(false) }
    val change = { next: Int ->
        val bounded = next.coerceIn(min, max)
        if (bounded != value) onValueChange(bounded)
    }
    val increase = stringResource(R.string.stepper_increase, label)
    val decrease = stringResource(R.string.stepper_decrease, label)
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.clearAndSetSemantics {})
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            StepButton(DenzIcons.Remove, decrease, enabled = enabled && value > min) { change(value - step) }
            StepperValue(
                label = label,
                value = value,
                min = min,
                max = max,
                step = step,
                valueText = valueText,
                supportingText = supportingText,
                spokenValue = spokenValue,
                onChange = change,
                onEnter = { entering = true },
                modifier = Modifier.weight(1f),
                enabled = enabled,
            )
            StepButton(DenzIcons.Add, increase, enabled = enabled && value < max) { change(value + step) }
        }
    }
    if (entering) {
        EntryDialog(
            title = label,
            entry =
                entry ?: DurationEntry(
                    label = stringResource(R.string.stepper_enter_hours),
                    format = { it.toString() },
                    parse = { it.trim().toIntOrNull() },
                ),
            initial = value,
            onConfirm = {
                change(it)
                entering = false
            },
            onDismiss = { entering = false },
        )
    }
}

// The value as screen readers adjust it; a tap opens text entry.
@Composable
internal fun StepperValue(
    label: String,
    value: Int,
    min: Int,
    max: Int,
    step: Int,
    valueText: String,
    supportingText: String?,
    spokenValue: String,
    onChange: (Int) -> Unit,
    onEnter: () -> Unit,
    modifier: Modifier = Modifier,
    onStep: ((Int) -> Unit)? = null,
    enabled: Boolean = true,
) {
    val increase = stringResource(R.string.stepper_increase, label)
    val decrease = stringResource(R.string.stepper_decrease, label)
    Column(
        modifier =
            modifier
                .heightIn(min = 48.dp)
                .clickable(enabled = enabled, onClick = onEnter)
                .semantics(mergeDescendants = true) {
                    contentDescription = label
                    stateDescription = spokenValue
                    progressBarRangeInfo =
                        ProgressBarRangeInfo(
                            value.toFloat(),
                            min.toFloat()..max.toFloat(),
                            steps =
                                (max - min) / step - 1,
                        )
                    if (!enabled) {
                        disabled()
                        return@semantics
                    }
                    setProgress { target ->
                        onChange((target / step).roundToInt() * step)
                        true
                    }
                    customActions =
                        listOf(
                            CustomAccessibilityAction(increase) {
                                if (onStep != null) onStep(step) else onChange(value + step)
                                true
                            },
                            CustomAccessibilityAction(decrease) {
                                if (onStep != null) onStep(-step) else onChange(value - step)
                                true
                            },
                        )
                }.padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = valueText,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            color = if (enabled) Color.Unspecified else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.clearAndSetSemantics {},
        )
        if (supportingText != null) {
            Text(
                text = supportingText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
    }
}

// Steps once on a tap, and again and again while held.
@Composable
internal fun StepButton(
    icon: DenzIcons,
    description: String,
    enabled: Boolean,
    minSize: Dp = Dp.Unspecified,
    onStep: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val step by rememberUpdatedState(onStep)
    var repeated by remember { mutableStateOf(false) }
    LaunchedEffect(pressed, enabled) {
        if (!pressed || !enabled) {
            repeated = false
            return@LaunchedEffect
        }
        delay(REPEAT_DELAY_MILLIS)
        while (true) {
            repeated = true
            step()
            delay(REPEAT_INTERVAL_MILLIS)
        }
    }
    IconButton(
        onClick = {
            if (!repeated) step()
            repeated = false
        },
        modifier = Modifier.sizeIn(minWidth = minSize, minHeight = minSize),
        enabled = enabled,
        interactionSource = interaction,
    ) {
        Icon(painterResource(icon.drawable), contentDescription = description)
    }
}

@Composable
private fun EntryDialog(
    title: String,
    entry: DurationEntry,
    initial: Int,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(entry.format(initial)) }
    val entered = entry.parse(text)
    KeepListItem()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(MAX_ENTRY_LENGTH) },
                label = { Text(entry.label) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = entry.keyboardType),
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
