package dk.rohden.denz.exercises.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.domain.exercise.daysAndHours

/** "20 h" below a day, then "3 d" or "2 d 6 h". */
@Composable
internal fun recoveryText(hours: Int): String {
    val period = daysAndHours(hours) ?: return stringResource(R.string.duration_hours, hours)
    return if (period.hours == 0) {
        stringResource(R.string.duration_days, period.days)
    } else {
        stringResource(R.string.duration_days_hours, period.days, period.hours)
    }
}

@Composable
internal fun spokenHours(hours: Int): String = pluralStringResource(R.plurals.duration_hours_spoken, hours, hours)
