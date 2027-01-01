package dk.rohden.denz.designsystem

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dk.rohden.denz.R

private const val MINUTES_PER_HOUR = 60

/** A time of day, as minutes after midnight, that always has a value. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeOfDayDialog(
    title: String,
    minutes: Int,
    is24Hour: Boolean,
    onSet: (Int) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = rememberTimePickerState(minutes / MINUTES_PER_HOUR, minutes % MINUTES_PER_HOUR, is24Hour)
    TimePickerDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, Modifier.semantics { heading() }) },
        modifier = modifier,
        confirmButton = {
            TextButton(onClick = { onSet(state.hour * MINUTES_PER_HOUR + state.minute) }) {
                Text(stringResource(R.string.time_set))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    ) {
        TimePicker(state)
    }
}
