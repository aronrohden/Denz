package dk.rohden.denz.exercises.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.data.masterdata.Equipment
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.labelResourceId
import dk.rohden.denz.domain.exercise.INCREMENT_FRACTION_DIGITS
import dk.rohden.denz.domain.units.WeightUnit

@Composable
fun EquipmentListRoute(
    viewModel: EquipmentListViewModel,
    onNavigateUp: () -> Unit,
    onAdd: () -> Unit,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    EquipmentListScreen(uiState, onNavigateUp, onAdd, onOpen, modifier, viewModel.actions.callbacks)
}

@Composable
fun EquipmentListScreen(
    uiState: EquipmentListUiState,
    onNavigateUp: () -> Unit,
    onAdd: () -> Unit,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
    callbacks: ItemCallbacks = ItemCallbacks(),
) {
    ManagementScreen(
        title = stringResource(R.string.equipment_list_title),
        addLabel = stringResource(R.string.equipment_add),
        items = uiState.equipment,
        itemKey = Equipment::id,
        onNavigateUp = onNavigateUp,
        onAdd = onAdd,
        state = uiState.list,
        callbacks = callbacks,
        modifier = modifier,
    ) { equipment ->
        ManagementRow(
            name = equipment.name,
            onClick = { onOpen(equipment.id) },
            actions =
                callbacks.rowActions(
                    equipment.id,
                    equipment.name,
                    equipment.archived,
                    equipment.id in uiState.list.usedIds,
                ),
            supportingText = summary(equipment, uiState.weightUnit),
        )
    }
}

@Composable
private fun summary(
    equipment: Equipment,
    unit: WeightUnit,
): String {
    val convention = stringResource(equipment.defaultConvention.labelResourceId)
    val kilograms = equipment.defaultIncrementKg ?: return convention
    val locale = LocalRegionalSettings.current.locale
    val increment =
        stringResource(
            R.string.equipment_increment_value,
            unit.format(kilograms, locale, INCREMENT_FRACTION_DIGITS),
            stringResource(unit.labelResourceId),
        )
    return stringResource(R.string.equipment_row_with_increment, convention, increment)
}
