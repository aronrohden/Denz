package dk.rohden.denz.exercises.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.masterdata.Equipment
import dk.rohden.denz.data.masterdata.EquipmentRepository
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.data.user.observeWeightUnit
import dk.rohden.denz.domain.exercise.NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.cutForDisplay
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
    val list: ItemListState = ItemListState(),
)

@HiltViewModel
class EquipmentListViewModel
    @Inject
    constructor(
        repository: EquipmentRepository,
        preferences: UserPreferencesRepository,
        savedState: SavedStateHandle,
    ) : ViewModel() {
        val actions = ItemActions(savedState, repository.items, viewModelScope)

        val uiState: StateFlow<EquipmentListUiState> =
            combine(repository.observe(), preferences.observeWeightUnit(), actions.state) { equipment, unit, list ->
                val shown =
                    equipment
                        .filter { list.showArchived || !it.archived }
                        .sortedByName(Equipment::name)
                        .map { it.copy(name = it.name.cutForDisplay(NAME_MAX_CODE_POINTS)) }
                EquipmentListUiState(shown, unit, list)
            }.flowOn(Dispatchers.Default)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), EquipmentListUiState())
    }
