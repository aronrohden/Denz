package dk.rohden.denz.gyms.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzBottomSheet
import dk.rohden.denz.designsystem.DenzDecimalField
import dk.rohden.denz.designsystem.IntStepper
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.labelResourceId
import dk.rohden.denz.domain.format.MAX_DECIMAL_INPUT_LENGTH
import dk.rohden.denz.domain.gym.DetailKind
import dk.rohden.denz.domain.gym.GYM_WEIGHT_FRACTION_DIGITS
import dk.rohden.denz.domain.gym.MAX_PLATE_WEIGHTS
import dk.rohden.denz.domain.gym.PLATE_PAIRS
import dk.rohden.denz.domain.gym.Plate
import dk.rohden.denz.domain.gym.PlateInput
import dk.rohden.denz.domain.gym.RangeInput
import dk.rohden.denz.domain.gym.barWeightBounds
import dk.rohden.denz.domain.gym.gymWeightEntryText
import dk.rohden.denz.domain.gym.parsePlateWeight
import dk.rohden.denz.domain.gym.parseRange
import dk.rohden.denz.domain.gym.plateWeightBounds
import dk.rohden.denz.domain.gym.rangeWeightBounds
import dk.rohden.denz.domain.gym.stepBounds
import dk.rohden.denz.domain.units.WeightUnit
import java.math.BigDecimal

/** The range of one type, or its bar weight. */
@Composable
internal fun GymDetailSheetContent(
    sheet: GymDetailSheet,
    unit: WeightUnit,
    actions: GymEditorActions,
) {
    SheetColumn(sheet.name, actions.onDetailClose) {
        if (sheet.kind == DetailKind.BAR) {
            BarWeightFields(sheet, unit, actions)
        } else {
            RangeFields(sheet, unit, actions)
        }
    }
}

@Composable
private fun SheetColumn(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    DenzBottomSheet(onDismiss) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() },
            )
            content()
        }
    }
}

@Composable
private fun ColumnScope.RangeFields(
    sheet: GymDetailSheet,
    unit: WeightUnit,
    actions: GymEditorActions,
) {
    val locale = LocalRegionalSettings.current.locale

    fun entryText(kilograms: Double?) = kilograms?.let { gymWeightEntryText(it, locale, unit) }.orEmpty()

    // A changed unit or region shows the stored values converted.
    var from by rememberSaveable(sheet.equipmentId, unit, locale) { mutableStateOf(entryText(sheet.range?.fromKg)) }
    var to by rememberSaveable(sheet.equipmentId, unit, locale) { mutableStateOf(entryText(sheet.range?.toKg)) }
    var step by rememberSaveable(sheet.equipmentId, unit, locale) { mutableStateOf(entryText(sheet.range?.stepKg)) }
    val input = parseRange(from, to, step, locale, unit, sheet.range)
    val noRange = stringResource(R.string.gym_range_empty).takeIf { input == RangeInput.Empty }
    val changed = { actions.onRangeChange(from, to, step, locale) }

    WeightField(
        text = from,
        onTextChange = {
            from = it
            changed()
        },
        label = stringResource(R.string.gym_range_from),
        unit = unit,
        bounds = rangeWeightBounds(unit),
        emptyText = stringResource(R.string.gym_range_from_empty),
        errorText =
            stringResource(R.string.gym_range_from_above_to)
                .takeIf { (input as? RangeInput.Invalid)?.fromAboveTo == true },
    )
    WeightField(
        text = to,
        onTextChange = {
            to = it
            changed()
        },
        label = stringResource(R.string.gym_range_to),
        unit = unit,
        bounds = rangeWeightBounds(unit),
        emptyText = noRange,
    )
    WeightField(
        text = step,
        onTextChange = {
            step = it
            changed()
        },
        label = stringResource(R.string.gym_range_step),
        unit = unit,
        bounds = stepBounds(unit),
        emptyText = noRange,
    )
    UseDefault {
        from = ""
        to = ""
        step = ""
        actions.onUseDefault()
    }
}

@Composable
private fun ColumnScope.BarWeightFields(
    sheet: GymDetailSheet,
    unit: WeightUnit,
    actions: GymEditorActions,
) {
    val locale = LocalRegionalSettings.current.locale
    var text by
        rememberSaveable(sheet.equipmentId, unit, locale) {
            mutableStateOf(sheet.barWeightKg?.let { gymWeightEntryText(it, locale, unit) }.orEmpty())
        }
    WeightField(
        text = text,
        onTextChange = {
            text = it
            actions.onBarWeightChange(it, locale)
        },
        label = stringResource(R.string.gym_bar_weight),
        unit = unit,
        bounds = barWeightBounds(unit),
        emptyText =
            stringResource(
                R.string.gym_bar_weight_empty,
                weightNumber(sheet.defaultBarWeightKg, unit),
                stringResource(unit.labelResourceId),
            ),
    )
    UseDefault {
        text = ""
        actions.onUseDefault()
    }
}

@Composable
private fun UseDefault(onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text(stringResource(R.string.gym_use_default)) }
}

@Composable
private fun WeightField(
    text: String,
    onTextChange: (String) -> Unit,
    label: String,
    unit: WeightUnit,
    bounds: ClosedRange<BigDecimal>,
    emptyText: String?,
    modifier: Modifier = Modifier,
    errorText: String? = null,
) {
    DenzDecimalField(
        text = text,
        onTextChange = {
            val input = it.take(MAX_DECIMAL_INPUT_LENGTH + 1)
            if (input != text) onTextChange(input)
        },
        onValueCommit = {},
        label = label,
        locale = LocalRegionalSettings.current.locale,
        range = bounds,
        maxFractionDigits = GYM_WEIGHT_FRACTION_DIGITS,
        modifier = modifier.fillMaxWidth(),
        suffix = stringResource(unit.labelResourceId),
        emptyText = emptyText,
        errorText = errorText,
    )
}

/** A new plate, added with the button once its weight can be used. */
@Composable
internal fun GymPlateSheet(
    present: List<Plate>,
    unit: WeightUnit,
    actions: GymEditorActions,
) {
    val locale = LocalRegionalSettings.current.locale
    SheetColumn(stringResource(R.string.gym_add_plate), actions.onPlateSheetClose) {
        var weight by rememberSaveable(unit, locale) { mutableStateOf("") }
        var pairs by rememberSaveable { mutableIntStateOf(PLATE_PAIRS.first) }
        val input = parsePlateWeight(weight, locale, unit, present)
        WeightField(
            text = weight,
            onTextChange = { weight = it },
            label = stringResource(R.string.gym_plate_weight),
            unit = unit,
            bounds = plateWeightBounds(unit),
            emptyText = stringResource(R.string.gym_plate_weight_empty),
            errorText =
                when (input) {
                    PlateInput.Duplicate -> {
                        stringResource(R.string.gym_plate_duplicate)
                    }

                    PlateInput.TooMany -> {
                        pluralStringResource(R.plurals.gym_plate_too_many, MAX_PLATE_WEIGHTS, MAX_PLATE_WEIGHTS)
                    }

                    else -> {
                        null
                    }
                },
        )
        IntStepper(
            label = stringResource(R.string.gym_plate_pairs),
            value = pairs,
            min = PLATE_PAIRS.first,
            max = PLATE_PAIRS.last,
            valueText = pluralStringResource(R.plurals.gym_pairs, pairs, pairs),
            onValueChange = { pairs = it },
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = { actions.onPlateAdd(weight, pairs, locale) },
            enabled = input is PlateInput.Valid,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.gym_add))
        }
    }
}
