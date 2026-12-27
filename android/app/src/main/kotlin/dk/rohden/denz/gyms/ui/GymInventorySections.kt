package dk.rohden.denz.gyms.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.IntStepper
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.labelResourceId
import dk.rohden.denz.domain.gym.GYM_WEIGHT_FRACTION_DIGITS
import dk.rohden.denz.domain.gym.PLATE_PAIRS
import dk.rohden.denz.domain.gym.Plate
import dk.rohden.denz.domain.units.WeightUnit

/** The equipment and plates of a gym that does not have everything available. */
internal fun LazyListScope.inventorySections(
    inventory: GymInventoryUiState,
    actions: GymEditorActions,
) {
    if (inventory.everythingAvailable) return
    val (available, unavailable) = inventory.equipment.partition { it.available }
    item(key = "equipment-heading") { SectionHeading(stringResource(R.string.gym_equipment_section)) }
    equipmentRows(available, inventory.weightUnit, actions)
    if (unavailable.isNotEmpty()) {
        item(key = "not-available-heading") { SectionHeading(stringResource(R.string.gym_not_available)) }
        equipmentRows(unavailable, inventory.weightUnit, actions)
    }
    item(key = "plates-heading") { SectionHeading(stringResource(R.string.gym_plates)) }
    item(key = "unlimited-plates") {
        SwitchRow(
            label = stringResource(R.string.gym_unlimited_plates),
            checked = inventory.platesUnlimited,
            onCheckedChange = actions.onPlatesUnlimitedChange,
        )
    }
    if (inventory.platesUnlimited) return
    items(inventory.plates, key = { "plate-${it.grams}" }, contentType = { "plate" }) {
        PlateRow(it, inventory.weightUnit, actions)
    }
    item(key = "add-plate") {
        TextButton(onClick = actions.onPlateSheetOpen) { Text(stringResource(R.string.gym_add_plate)) }
    }
}

private fun LazyListScope.equipmentRows(
    rows: List<GymEquipmentUiRow>,
    unit: WeightUnit,
    actions: GymEditorActions,
) = items(rows, key = GymEquipmentUiRow::id, contentType = { "equipment" }) { row ->
    EquipmentRow(
        row = row,
        unit = unit,
        onOpen = { actions.onDetailOpen(row.id) },
        onAvailableChange = { actions.onAvailableChange(row.id, it) },
    )
}

@Composable
private fun SectionHeading(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
private fun EquipmentRow(
    row: GymEquipmentUiRow,
    unit: WeightUnit,
    onOpen: () -> Unit,
    onAvailableChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val opens = if (row.opensDetail) Modifier.clickable(role = Role.Button, onClick = onOpen) else Modifier
        Column(
            modifier = Modifier.weight(1f).then(opens).heightIn(min = 48.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = row.name,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            row.summary?.let {
                Text(
                    text = it.text(unit),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(
            checked = row.available,
            onCheckedChange = onAvailableChange,
            modifier = Modifier.semantics { contentDescription = row.name },
        )
    }
}

@Composable
private fun EquipmentSummary.text(unit: WeightUnit): String {
    val symbol = stringResource(unit.labelResourceId)
    return when (this) {
        is EquipmentSummary.Range -> {
            stringResource(
                R.string.gym_summary_range,
                weightNumber(range.fromKg, unit),
                weightNumber(range.toKg, unit),
                symbol,
                weightNumber(range.stepKg, unit),
            )
        }

        is EquipmentSummary.Bar -> {
            stringResource(R.string.gym_summary_bar, weightNumber(kilograms, unit), symbol)
        }

        is EquipmentSummary.DefaultStep -> {
            stringResource(R.string.gym_summary_default_step, weightNumber(kilograms, unit), symbol)
        }

        EquipmentSummary.Available -> {
            stringResource(R.string.gym_available)
        }
    }
}

/** The number of a stored weight in the shown unit and the region's format. */
@Composable
internal fun weightNumber(
    kilograms: Double,
    unit: WeightUnit,
): String = unit.format(kilograms, LocalRegionalSettings.current.locale, GYM_WEIGHT_FRACTION_DIGITS)

@Composable
private fun PlateRow(
    plate: Plate,
    unit: WeightUnit,
    actions: GymEditorActions,
) {
    val label =
        stringResource(R.string.gym_weight, weightNumber(plate.weightKg, unit), stringResource(unit.labelResourceId))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        IntStepper(
            label = label,
            value = plate.pairs,
            min = PLATE_PAIRS.first,
            max = PLATE_PAIRS.last,
            valueText = pluralStringResource(R.plurals.gym_pairs, plate.pairs, plate.pairs),
            onValueChange = { actions.onPairsChange(plate, it) },
            modifier = Modifier.weight(1f),
        )
        DenzIconButton(
            icon = DenzIcons.Delete.drawable,
            label = stringResource(R.string.gym_remove_plate, label),
            onClick = { actions.onPlateRemove(plate, label) },
        )
    }
}
