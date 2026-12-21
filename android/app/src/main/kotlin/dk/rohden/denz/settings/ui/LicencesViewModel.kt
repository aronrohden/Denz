package dk.rohden.denz.settings.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.settings.data.LicencesRepository
import dk.rohden.denz.settings.data.LicensedComponent
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@Immutable
data class LicencesUiState(
    val components: List<LicensedComponent> = emptyList(),
)

@HiltViewModel
class LicencesViewModel
    @Inject
    constructor(
        repository: LicencesRepository,
    ) : ViewModel() {
        val uiState: StateFlow<LicencesUiState> =
            flow { emit(LicencesUiState(repository.components())) }
                .stateIn(viewModelScope, SharingStarted.Eagerly, LicencesUiState())
    }
