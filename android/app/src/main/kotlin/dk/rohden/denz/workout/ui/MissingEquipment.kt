package dk.rohden.denz.workout.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DetailAction
import dk.rohden.denz.designsystem.FitnessMeaning
import dk.rohden.denz.designsystem.PillDetail
import dk.rohden.denz.designsystem.PillRow
import dk.rohden.denz.designsystem.PillSpec

/** The warning that the gym lacks the equipment, offering what it has. Nothing is swapped without a tap. */
@Composable
internal fun MissingEquipmentPill(
    missing: MissingEquipmentModel,
    gym: String,
    onSwitch: (String) -> Unit,
    onReplace: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val name = stringResource(R.string.workout_missing_equipment, missing.equipment, gym)
    val options =
        missing.options.mapIndexed { index, option ->
            val label =
                if (index == 0) {
                    stringResource(R.string.workout_swap_suggested, option.equipment)
                } else {
                    option.equipment
                }
            DetailAction(label) { onSwitch(option.optionId) }
        }
    val replace = DetailAction(stringResource(R.string.workout_replace), onReplace)
    // Keeping only closes the popup: the pill stays and the planned equipment can still be logged.
    val keep = DetailAction(stringResource(R.string.workout_keep)) {}
    val actions = options + listOfNotNull(replace.takeIf { missing.canChange }, keep)
    val reason = stringResource(R.string.workout_missing_equipment_detail, gym, missing.equipment)
    PillRow(
        listOf(
            PillSpec(
                meaning = FitnessMeaning.Missed,
                icon = DenzIcons.Warning,
                name = name,
                detail = PillDetail(name, reason, actions),
                text = name,
            ),
        ),
        modifier,
    )
}
