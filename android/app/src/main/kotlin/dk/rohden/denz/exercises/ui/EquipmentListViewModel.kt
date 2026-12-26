package dk.rohden.denz.exercises.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.masterdata.Equipment
import dk.rohden.denz.data.masterdata.EquipmentRepository
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.domain.units.WeightUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@Immutable
data class EquipmentListUiState(
    val equipment: List<Equipment> = emptyList(),
    val weightUnit: WeightUnit = WeightUnit.KG,
)

@HiltViewModel
class EquipmentListViewModel
    @Inject
    constructor(
        repository: EquipmentRepository,
        preferences: UserPreferencesRepository,
    ) : ViewModel() {
        val uiState: StateFlow<EquipmentListUiState> =
            combine(repository.observe(), preferences.observeWeightUnit()) { equipment, unit ->
                EquipmentListUiState(equipment.filterNot { it.archived }.sortedByName(Equipment::name), unit)
            }.flowOn(Dispatchers.Default)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), EquipmentListUiState())
    }
