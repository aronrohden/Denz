package dk.rohden.denz.exercises.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.masterdata.ExerciseLibrarySource
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.exercise.capSearchText
import dk.rohden.denz.portable.data.DefaultContentControls
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val QUERY = "query"
private const val MUSCLES = "muscle_filter"
private const val EQUIPMENT = "equipment_filter"
private const val VARIATIONS = "variation_filter"
private const val CREATED = "created_exercise"

/** An exercise picked together with its equipment. */
@Immutable
data class ExerciseChoice(
    val exerciseId: String,
    val optionId: String,
)

/** The picker's list: one row for each equipment option of each exercise that is not archived. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ExercisePickerViewModel
    @Inject
    constructor(
        private val source: ExerciseLibrarySource,
        private val queue: LocalUserWriteQueue,
        private val savedState: SavedStateHandle,
        @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
        private val defaultContent: DefaultContentControls,
    ) : ViewModel() {
        private val query = savedState.getStateFlow(QUERY, "")
        private val muscles = savedState.getStateFlow(MUSCLES, arrayListOf<String>())
        private val equipment = savedState.getStateFlow(EQUIPMENT, arrayListOf<String>())
        private val variations = savedState.getStateFlow(VARIATIONS, arrayListOf<String>())

        /** A new exercise with several options, to choose one of. */
        private val created = savedState.getStateFlow<String?>(CREATED, null)

        private val filters =
            combine(muscles, equipment, variations) { muscles, equipment, variations ->
                ExerciseFilters(muscles.toSet(), equipment.toSet(), variations.toSet())
            }

        val uiState: StateFlow<ExercisesUiState> =
            combine(
                source.observeChoosable().map { indexLibrary(it, perOption = true) },
                query,
                filters,
                created,
            ) { index, query, filters, created ->
                val all = index.matching(query, filters)
                if (created == null) {
                    all
                } else {
                    all.copy(rows = index.matching("", ExerciseFilters()).rows.filter { it.id == created })
                }
            }.flowOn(dispatcher)
                .stateIn(
                    viewModelScope,
                    SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                    ExercisesUiState(query = query.value),
                )

        private val mutableChoice = MutableStateFlow<ExerciseChoice?>(null)

        /** Set when a new exercise came with just one option, which is then the choice. */
        val choice: StateFlow<ExerciseChoice?> = mutableChoice.asStateFlow()

        fun onQueryChange(text: String) {
            savedState[CREATED] = null
            savedState[QUERY] = capSearchText(text)
        }

        fun onFiltersChange(filters: ExerciseFilters) {
            savedState[CREATED] = null
            savedState[MUSCLES] = ArrayList(filters.muscleIds)
            savedState[EQUIPMENT] = ArrayList(filters.equipmentIds)
            savedState[VARIATIONS] = ArrayList(filters.variationIds)
        }

        fun showDefaultExercises() = defaultContent.setShowDefaultExercises(true)

        /** The editor that the picker opened for a new exercise is closed again. */
        fun onCreated(exerciseId: String) {
            viewModelScope.launch {
                // What the editor stored on closing is still on its way.
                queue.submit {}
                val options =
                    source
                        .observe()
                        .map { library ->
                            library.exercises
                                .firstOrNull { it.id == exerciseId && !it.archived }
                                ?.options
                                .orEmpty()
                        }.flowOn(dispatcher)
                        .first()
                savedState[CREATED] = exerciseId.takeIf { options.size > 1 }
                if (options.size == 1) mutableChoice.value = ExerciseChoice(exerciseId, options.single().id)
            }
        }

        /** The picker is closed: the next one starts afresh. */
        fun onClosed() {
            savedState[QUERY] = ""
            onFiltersChange(ExerciseFilters())
            mutableChoice.value = null
        }
    }
