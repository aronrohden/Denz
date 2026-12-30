package dk.rohden.denz.schedule.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzBottomSheet
import dk.rohden.denz.designsystem.LocalRegionalSettings
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Date selection is deliberately separate from the write: dismissing the sheet stores nothing. */
@Composable
fun StartDateSheet(
    today: LocalDate,
    onConfirm: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedEpochDay by rememberSaveable(today.toEpochDay()) { mutableStateOf(today.toEpochDay()) }
    var showPicker by rememberSaveable { mutableStateOf(false) }
    var pickerVersion by rememberSaveable { mutableIntStateOf(0) }
    val selected = LocalDate.ofEpochDay(selectedEpochDay)
    val regional = LocalRegionalSettings.current
    val datePattern =
        remember(regional.locale, regional.datePattern) {
            DateTimeFormatter.ofPattern(regional.datePattern, regional.locale)
        }
    DenzBottomSheet(onDismiss = onDismiss, modifier = modifier) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.schedule_start_date_title))
            DateChoices(
                today = today,
                selected = selected,
                pickerShown = showPicker,
                onSelect = { selectedEpochDay = it.toEpochDay() },
                onPickDate = {
                    showPicker = true
                    pickerVersion++
                },
            )
            if (showPicker) {
                key(pickerVersion) {
                    StartDatePicker(
                        today = today,
                        initial = selected,
                        onSelect = {
                            selectedEpochDay = it.toEpochDay()
                            showPicker = false
                        },
                    )
                }
            }
            Text(stringResource(R.string.schedule_selected_date, selected.format(datePattern)))
            Button(onClick = { onConfirm(selected) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.schedule_start_confirm))
            }
        }
    }
}

@Composable
private fun DateChoices(
    today: LocalDate,
    selected: LocalDate,
    pickerShown: Boolean,
    onSelect: (LocalDate) -> Unit,
    onPickDate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DateChoice(
            label = stringResource(R.string.schedule_start_today),
            selected = selected == today,
            onClick = { onSelect(today) },
            modifier = Modifier.fillMaxWidth(),
        )
        DateChoice(
            label = stringResource(R.string.schedule_start_tomorrow),
            selected = selected == today.plusDays(1),
            onClick = { onSelect(today.plusDays(1)) },
            modifier = Modifier.fillMaxWidth(),
        )
        DateChoice(
            label = stringResource(R.string.schedule_start_pick_date),
            selected = pickerShown,
            onClick = onPickDate,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ColumnScope.StartDatePicker(
    today: LocalDate,
    initial: LocalDate,
    onSelect: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pickerState =
        rememberDatePickerState(
            initialSelectedDateMillis = initial.toEpochDay() * MILLIS_PER_DAY,
            yearRange = today.year..MAX_YEAR,
            selectableDates = selectableStartDates(today),
        )
    DatePicker(state = pickerState, modifier = modifier)
    OutlinedButton(
        onClick = {
            pickerState.selectedDateMillis?.let { millis ->
                onSelect(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate())
            }
        },
        enabled = pickerState.selectedDateMillis != null,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.schedule_use_selected_date))
    }
}

@Composable
private fun DateChoice(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (selected) {
        Button(onClick = onClick, modifier = modifier) { Text(label) }
    } else {
        OutlinedButton(onClick = onClick, modifier = modifier) { Text(label) }
    }
}

internal fun selectableStartDates(today: LocalDate): SelectableDates =
    object : SelectableDates {
        override fun isSelectableDate(utcTimeMillis: Long): Boolean =
            utcTimeMillis >= today.toEpochDay() * MILLIS_PER_DAY

        override fun isSelectableYear(year: Int): Boolean = year in today.year..MAX_YEAR
    }

private const val MILLIS_PER_DAY = 86_400_000L
private const val MAX_YEAR = 9_999
