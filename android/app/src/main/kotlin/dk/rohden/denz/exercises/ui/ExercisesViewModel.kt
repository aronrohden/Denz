package dk.rohden.denz.exercises.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.R
import dk.rohden.denz.data.masterdata.ExerciseArchiving
import dk.rohden.denz.data.masterdata.ExerciseLibrarySource
import dk.rohden.denz.data.masterdata.unlessWriteFails
import dk.rohden.denz.domain.exercise.capSearchText
import dk.rohden.denz.portable.data.DefaultContentControls
import dk.rohden.denz.portable.data.ExerciseShare
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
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
private const val ARCHIVED = "show_archived"

/** The exercise list. The search text and filters are kept in saved state, so they survive process death. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ExercisesViewModel
    @Inject
    constructor(
        source: ExerciseLibrarySource,
        private val archiving: ExerciseArchiving,
        private val savedState: SavedStateHandle,
        sharing: ExerciseShare,
        private val defaultContent: DefaultContentControls,
    ) : ViewModel() {
        private val menuFor = MutableStateFlow<String?>(null)
        private val prompts = RemovalPrompts()
        private val shares = ShareRequests(sharing, viewModelScope)

        private val actionsFor =
            menuFor.flatMapLatest { id ->
                if (id == null) {
                    flowOf(null)
                } else {
                    archiving.observeReferences(id).map { ActionsTarget(id, canDelete = !it.exercise) }
                }
            }

        val callbacks =
            ItemCallbacks(
                onArchive = ::archive,
                onRestore = { archiving.setArchived(it, false) },
                onDelete = ::delete,
                onUndo = prompts::undo,
                onUndoPromptDismiss = { prompts.undoHandled(it) },
                onArchiveInstead = prompts::archiveInstead,
                onRefusalDismiss = {
                    prompts.refusalHandled(it)
                    shares.failureHandled(it)
                },
                onShare = shares::share,
            )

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
            combine(source.observeChoosable().map { indexLibrary(it) }, query, filters, ::Triple)
                .mapLatest { (index, query, filters) -> index.matching(query, filters) }
                .flowOn(Dispatchers.Default)
                .combine(combine(actionsFor, prompts.state, shares.state, ::Triple)) { list, (target, shown, share) ->
                    list.copy(
                        actionsFor = target,
                        prompts = shown.copy(refused = shown.refused ?: share.failed),
                        sharedFile = share.file,
                    )
                }.stateIn(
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

        fun openActions(exerciseId: String) {
            menuFor.value = exerciseId
        }

        fun closeActions() {
            menuFor.value = null
        }

        fun showDefaultExercises() = defaultContent.setShowDefaultExercises(true)

        /** The finished file has reached the share sheet. */
        fun onShared() = shares.fileHandled()

        private fun archive(
            id: String,
            name: String,
        ) {
            archiving.setArchived(id, true)
            prompts.offerUndo(R.string.item_archived, name) { archiving.setArchived(id, false) }
        }

        private fun delete(
            id: String,
            name: String,
        ) {
            viewModelScope.launch {
                unlessWriteFails {
                    val deleted = archiving.delete(id)
                    if (deleted != null) {
                        prompts.offerUndo(R.string.item_deleted, name) { archiving.restore(deleted) }
                    } else {
                        prompts.refuse { archive(id, name) }
                    }
                }
            }
        }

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
