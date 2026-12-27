package dk.rohden.denz.gyms.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.gym.GymOverview
import dk.rohden.denz.data.gym.GymOverviewSource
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
data class GymRow(
    val id: String,
    val name: String,
    val isDefault: Boolean,
    /** Null when everything is available. */
    val equipmentTypes: Int?,
)

@Immutable
data class GymsUiState(
    val loaded: Boolean = false,
    val rows: List<GymRow> = emptyList(),
)

@HiltViewModel
class GymsViewModel
    @Inject
    constructor(
        source: GymOverviewSource,
    ) : ViewModel() {
        val uiState: StateFlow<GymsUiState> =
            source
                .observe()
                .map { GymsUiState(loaded = true, rows = it.toRows()) }
                .flowOn(Dispatchers.Default)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), GymsUiState())
    }

// The default gym first, the others by name.
private fun List<GymOverview>.toRows(): List<GymRow> {
    val collator = Collator.getInstance()
    return sortedWith(
        compareByDescending<GymOverview> { it.isDefault }
            .thenBy(collator) { it.name }
            .thenBy { it.id },
    ).map { GymRow(it.id, it.name, it.isDefault, if (it.everythingAvailable) null else it.availableTypes) }
}
