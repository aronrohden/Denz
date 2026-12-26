package dk.rohden.denz.exercises.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.masterdata.ExerciseLibrarySource
import dk.rohden.denz.domain.exercise.capSearchText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

private const val QUERY = "query"
private const val MUSCLES = "muscle_filter"
private const val EQUIPMENT = "equipment_filter"
private const val VARIATIONS = "variation_filter"
private const val ARCHIVED = "show_archived"

/** The exercise list. The search text and filters are kept in saved state, so they survive process death. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ExercisesViewModel
    @Inject
    constructor(
        source: ExerciseLibrarySource,
        private val savedState: SavedStateHandle,
    ) : ViewModel() {
        private val query = savedState.getStateFlow(QUERY, "")
        private val muscles = savedState.getStateFlow(MUSCLES, arrayListOf<String>())
        private val equipment = savedState.getStateFlow(EQUIPMENT, arrayListOf<String>())
        private val variations = savedState.getStateFlow(VARIATIONS, arrayListOf<String>())
        private val showArchived = savedState.getStateFlow(ARCHIVED, false)

        private val filters =
            combine(muscles, equipment, variations, showArchived) { muscles, equipment, variations, archived ->
                ExerciseFilters(muscles.toSet(), equipment.toSet(), variations.toSet(), archived)
            }

        val uiState: StateFlow<ExercisesUiState> =
            combine(source.observe().map { indexLibrary(it) }, query, filters, ::Triple)
                .mapLatest { (index, query, filters) -> index.matching(query, filters) }
                .flowOn(Dispatchers.Default)
                .stateIn(
                    viewModelScope,
                    SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                    ExercisesUiState(
                        query = query.value,
                        filters =
                            ExerciseFilters(
                                muscles.value.toSet(),
                                equipment.value.toSet(),
                                variations.value.toSet(),
                                showArchived.value,
                            ),
                    ),
                )

        fun onQueryChange(text: String) {
            savedState[QUERY] = capSearchText(text)
        }

        fun onFiltersChange(filters: ExerciseFilters) {
            savedState[MUSCLES] = ArrayList(filters.muscleIds)
            savedState[EQUIPMENT] = ArrayList(filters.equipmentIds)
            savedState[VARIATIONS] = ArrayList(filters.variationIds)
            savedState[ARCHIVED] = filters.showArchived
        }
    }
