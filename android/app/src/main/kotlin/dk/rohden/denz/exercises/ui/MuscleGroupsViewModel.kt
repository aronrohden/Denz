package dk.rohden.denz.exercises.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.masterdata.MuscleGroup
import dk.rohden.denz.data.masterdata.MuscleGroupRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.text.Collator
import javax.inject.Inject

private const val STOP_TIMEOUT_MILLIS = 5_000L

@Immutable
data class MuscleGroupsUiState(
    val groups: List<MuscleGroup> = emptyList(),
)

@HiltViewModel
class MuscleGroupsViewModel
    @Inject
    constructor(
        repository: MuscleGroupRepository,
    ) : ViewModel() {
        val uiState: StateFlow<MuscleGroupsUiState> =
            repository
                .observe()
                .map { groups -> MuscleGroupsUiState(groups.filterNot { it.archived }.sortedByName()) }
                .flowOn(Dispatchers.Default)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), MuscleGroupsUiState())

        // In the alphabetical order of the current language.
        private fun List<MuscleGroup>.sortedByName(): List<MuscleGroup> {
            val collator = Collator.getInstance()
            return sortedWith { first, second -> collator.compare(first.name, second.name) }
        }
    }
