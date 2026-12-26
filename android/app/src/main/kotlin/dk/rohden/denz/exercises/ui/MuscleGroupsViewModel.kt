package dk.rohden.denz.exercises.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.masterdata.MuscleGroup
import dk.rohden.denz.data.masterdata.MuscleGroupRepository
import dk.rohden.denz.domain.exercise.NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.cutForDisplay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

internal const val STOP_TIMEOUT_MILLIS = 5_000L

@Immutable
data class MuscleGroupsUiState(
    val groups: List<MuscleGroup> = emptyList(),
    val list: ItemListState = ItemListState(),
)

@HiltViewModel
class MuscleGroupsViewModel
    @Inject
    constructor(
        repository: MuscleGroupRepository,
        savedState: SavedStateHandle,
    ) : ViewModel() {
        val actions = ItemActions(savedState, repository.items, viewModelScope)

        val uiState: StateFlow<MuscleGroupsUiState> =
            combine(repository.observe(), actions.state) { groups, list ->
                MuscleGroupsUiState(
                    groups
                        .filter { list.showArchived || !it.archived }
                        .sortedByName(MuscleGroup::name)
                        .map { it.copy(name = it.name.cutForDisplay(NAME_MAX_CODE_POINTS)) },
                    list,
                )
            }.flowOn(Dispatchers.Default)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), MuscleGroupsUiState())
    }
