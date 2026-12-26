package dk.rohden.denz.exercises.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.masterdata.Variation
import dk.rohden.denz.data.masterdata.VariationRepository
import dk.rohden.denz.domain.exercise.NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.cutForDisplay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@Immutable
data class VariationsUiState(
    val variations: List<Variation> = emptyList(),
    val list: ItemListState = ItemListState(),
)

@HiltViewModel
class VariationsViewModel
    @Inject
    constructor(
        repository: VariationRepository,
        savedState: SavedStateHandle,
    ) : ViewModel() {
        val actions = ItemActions(savedState, repository.items, viewModelScope)

        val uiState: StateFlow<VariationsUiState> =
            combine(repository.observe(), actions.state) { all, list ->
                VariationsUiState(
                    all
                        .filter { list.showArchived || !it.archived }
                        .sortedByName(Variation::name)
                        .map { it.copy(name = it.name.cutForDisplay(NAME_MAX_CODE_POINTS)) },
                    list,
                )
            }.flowOn(Dispatchers.Default)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), VariationsUiState())
    }
