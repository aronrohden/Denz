package dk.rohden.denz.exercises.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.masterdata.Variation
import dk.rohden.denz.data.masterdata.VariationRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@Immutable
data class VariationsUiState(
    val variations: List<Variation> = emptyList(),
)

@HiltViewModel
class VariationsViewModel
    @Inject
    constructor(
        repository: VariationRepository,
    ) : ViewModel() {
        val uiState: StateFlow<VariationsUiState> =
            repository
                .observe()
                .map { all -> VariationsUiState(all.filterNot { it.archived }.sortedByName(Variation::name)) }
                .flowOn(Dispatchers.Default)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), VariationsUiState())
    }
