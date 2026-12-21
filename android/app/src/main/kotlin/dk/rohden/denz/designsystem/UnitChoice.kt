package dk.rohden.denz.designsystem

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit

@Composable
fun WeightUnitChoice(
    title: String,
    selectedUnit: WeightUnit,
    onSelect: (WeightUnit) -> Unit,
    modifier: Modifier = Modifier,
    stackWhenNarrow: Boolean = false,
) {
    PreferenceChoice(
        title = title,
        selected = selectedUnit,
        choices = WeightUnit.entries.map { PreferenceChoiceOption(it, stringResource(it.labelResourceId)) },
        onSelect = onSelect,
        modifier = modifier,
        stackWhenNarrow = stackWhenNarrow,
    )
}

@Composable
fun DistanceUnitChoice(
    title: String,
    selectedUnit: DistanceUnit,
    onSelect: (DistanceUnit) -> Unit,
    modifier: Modifier = Modifier,
    stackWhenNarrow: Boolean = false,
) {
    PreferenceChoice(
        title = title,
        selected = selectedUnit,
        choices = DistanceUnit.entries.map { PreferenceChoiceOption(it, stringResource(it.labelResourceId)) },
        onSelect = onSelect,
        modifier = modifier,
        stackWhenNarrow = stackWhenNarrow,
    )
}

@get:StringRes
val WeightUnit.labelResourceId: Int
    get() =
        when (this) {
            WeightUnit.KG -> R.string.unit_kg
            WeightUnit.LB -> R.string.unit_lb
        }

@get:StringRes
val DistanceUnit.labelResourceId: Int
    get() =
        when (this) {
            DistanceUnit.KM -> R.string.unit_km
            DistanceUnit.MI -> R.string.unit_mi
        }
