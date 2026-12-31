package dk.rohden.denz.workout.ui

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DetailAction
import dk.rohden.denz.designsystem.DetailPopup
import dk.rohden.denz.designsystem.PillDetail
import dk.rohden.denz.designsystem.weightText
import dk.rohden.denz.domain.gym.PlateLoad
import dk.rohden.denz.domain.gym.PlateResult
import dk.rohden.denz.domain.units.WeightUnit

/** The button of the plate calculator with its sheet: the bar and the plates of each side, heaviest first. */
@Composable
internal fun PlateCalculator(
    plates: PlateModel,
    unit: WeightUnit,
    onUse: (String, Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    var visible by rememberSaveable { mutableStateOf(false) }
    val title = stringResource(R.string.workout_plates)
    DetailPopup(
        detail = plateDetail(title, plates, unit, onUse),
        visible = visible,
        onDismiss = { visible = false },
        modifier = modifier,
        forceSheet = true,
    ) {
        TextButton(onClick = { visible = true }) { Text(title) }
    }
}

@Composable
private fun plateDetail(
    title: String,
    plates: PlateModel,
    unit: WeightUnit,
    onUse: (String, Double) -> Unit,
): PillDetail {
    val bar = stringResource(R.string.workout_plates_bar, weightText(plates.barKg, unit))
    return when (val result = plates.result) {
        is PlateResult.Exact -> {
            val perSide = stringResource(R.string.workout_plates_per_side, perSideText(result.load, unit))
            PillDetail(title, listOf(bar, perSide).joinToString("\n\n"))
        }

        is PlateResult.Nearest -> {
            val loads = listOfNotNull(result.lower, result.higher)
            val lines =
                loads.map {
                    stringResource(R.string.workout_plates_load, weightText(it.totalKg, unit), perSideText(it, unit))
                }
            val nearest = stringResource(R.string.workout_plates_nearest, weightText(plates.targetKg, unit))
            val actions =
                loads.map { load ->
                    DetailAction(stringResource(R.string.workout_plates_use, weightText(load.totalKg, unit))) {
                        onUse(plates.setId, load.totalKg)
                    }
                }
            PillDetail(title, (listOf(bar, nearest) + lines).joinToString("\n\n"), actions)
        }
    }
}

@Composable
private fun perSideText(
    load: PlateLoad,
    unit: WeightUnit,
): String {
    if (load.perSideKg.isEmpty()) return stringResource(R.string.workout_plates_none)
    return load.perSideKg.map { weightText(it, unit) }.joinToString(stringResource(R.string.workout_list_separator))
}
