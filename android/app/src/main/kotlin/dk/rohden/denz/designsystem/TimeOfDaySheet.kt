package dk.rohden.denz.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R

private const val MINUTES_PER_HOUR = 60
private const val NOON = 12 * MINUTES_PER_HOUR

/** A time of day, as minutes after midnight, in a sheet. [onClear] is offered when there is a time. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeOfDaySheet(
    title: String,
    minutes: Int?,
    is24Hour: Boolean,
    onSet: (Int) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    DenzBottomSheet(onDismiss = onDismiss) {
        TimeOfDayContent(title, minutes, is24Hour, onSet, onClear, modifier)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimeOfDayContent(
    title: String,
    minutes: Int?,
    is24Hour: Boolean,
    onSet: (Int) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val initial = minutes ?: NOON
    val state = rememberTimePickerState(initial / MINUTES_PER_HOUR, initial % MINUTES_PER_HOUR, is24Hour)
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp).semantics { heading() },
        )
        TimePicker(state)
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        ) {
            if (minutes != null) {
                TextButton(onClick = onClear) { Text(stringResource(R.string.time_clear)) }
            }
            Button(onClick = { onSet(state.hour * MINUTES_PER_HOUR + state.minute) }) {
                Text(stringResource(R.string.time_set))
            }
        }
    }
}
