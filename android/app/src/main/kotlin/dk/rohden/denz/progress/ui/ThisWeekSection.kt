package dk.rohden.denz.progress.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DetailPopup
import dk.rohden.denz.designsystem.PillDetail
import dk.rohden.denz.designsystem.bodymap.BodyMap
import dk.rohden.denz.designsystem.weightText
import dk.rohden.denz.domain.bodymap.Emphasis
import dk.rohden.denz.domain.units.WeightUnit

private const val LISTED_MUSCLES = 5
private val MAP_HEIGHT = 180.dp

// A total converted to pounds reads whole, as its decimals were never entered.
private const val POUND_DIGITS = 0
private const val KILOGRAM_DIGITS = 2

@Composable
internal fun ThisWeekSection(
    week: ThisWeekModel,
    onOpenMuscleGroup: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(R.string.progress_this_week),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
        )
        week.consistency?.let { ConsistencyStrip(it) }
        if (week.showsVolume) WeekVolume(week, onOpenMuscleGroup)
    }
}

@Composable
private fun WeekVolume(
    week: ThisWeekModel,
    onOpenMuscleGroup: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BodyMap(
            week.levels,
            mapDescription(week.muscles),
            Modifier.height(MAP_HEIGHT).align(Alignment.CenterHorizontally),
        )
        if (week.workouts == 0) {
            Text(stringResource(R.string.progress_no_workouts_this_week), style = MaterialTheme.typography.bodyLarge)
        }
        if (week.needsBodyweight) {
            Text(stringResource(R.string.progress_bodyweight_note), style = MaterialTheme.typography.bodyMedium)
        }
        Column {
            week.muscles.take(LISTED_MUSCLES).forEach { MuscleListRow(it, week.weightUnit, onOpenMuscleGroup) }
        }
        if (week.muscles.size > LISTED_MUSCLES) MoreMuscles(week, onOpenMuscleGroup)
    }
}

@Composable
private fun mapDescription(muscles: List<MuscleRow>): String {
    val levels =
        listOf(
            Emphasis.STRONG to R.string.progress_level_high,
            Emphasis.MEDIUM to R.string.progress_level_medium,
            Emphasis.LIGHT to R.string.progress_level_low,
        ).mapNotNull { (level, text) ->
            val names = muscles.filter { it.level == level }.joinToString { it.name }
            if (names.isEmpty()) null else stringResource(text, names)
        }
    val parts = levels.ifEmpty { listOf(stringResource(R.string.progress_map_nothing)) }
    return (listOf(stringResource(R.string.progress_map_title)) + parts).joinToString(" ")
}

@Composable
private fun MuscleListRow(
    muscle: MuscleRow,
    unit: WeightUnit,
    onOpen: (String) -> Unit,
) {
    val sets = pluralStringResource(R.plurals.progress_sets, muscle.sets, muscle.sets)
    val digits = if (unit == WeightUnit.LB) POUND_DIGITS else KILOGRAM_DIGITS
    val value =
        if (muscle.volumeKg > 0) {
            stringResource(R.string.progress_volume_and_sets, weightText(muscle.volumeKg, unit, digits), sets)
        } else {
            sets
        }
    FlowRow(
        Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = stringResource(R.string.progress_open_muscle), role = Role.Button) {
                onOpen(muscle.groupId)
            }.heightIn(min = 48.dp)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(muscle.name, Modifier.padding(end = 12.dp), style = MaterialTheme.typography.bodyLarge)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

/** "+N", which lists every muscle group trained this week. */
@Composable
private fun MoreMuscles(
    week: ThisWeekModel,
    onOpen: (String) -> Unit,
) {
    var listed by rememberSaveable { mutableStateOf(false) }
    val more = week.muscles.size - LISTED_MUSCLES
    val description = pluralStringResource(R.plurals.progress_more_muscles_description, more, more)
    DetailPopup(
        detail = PillDetail(stringResource(R.string.progress_muscles_title), reason = ""),
        visible = listed,
        onDismiss = { listed = false },
        forceSheet = true,
        details = {
            week.muscles.forEach { muscle ->
                MuscleListRow(muscle, week.weightUnit) {
                    listed = false
                    onOpen(it)
                }
            }
        },
    ) {
        TextButton(
            onClick = { listed = true },
            modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = description },
        ) {
            Text(stringResource(R.string.pill_overflow_label, more))
        }
    }
}
