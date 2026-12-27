package dk.rohden.denz.gyms.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.R
import dk.rohden.denz.data.gym.DeletedGym
import dk.rohden.denz.data.gym.GymEditing
import dk.rohden.denz.data.gym.GymOverview
import dk.rohden.denz.data.gym.GymOverviewSource
import dk.rohden.denz.data.masterdata.unlessWriteFails
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.domain.exercise.NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.cutForDisplay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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
    val undo: UndoPrompt? = null,
)

@HiltViewModel
class GymsViewModel
    @Inject
    constructor(
        source: GymOverviewSource,
        private val gyms: GymEditing,
    ) : ViewModel() {
        private val undo = MutableStateFlow<UndoPrompt?>(null)
        private var deleted: DeletedGym? = null

        // Counts down, so that an id is never one of the Exercises tab's, whose snackbar shares the host.
        private var lastPromptId = 0L

        val uiState: StateFlow<GymsUiState> =
            combine(source.observe().map { it.toRows() }.flowOn(Dispatchers.Default), undo) { rows, prompt ->
                GymsUiState(loaded = true, rows = rows, undo = prompt)
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), GymsUiState())

        fun setDefault(id: String) = gyms.setDefault(id)

        fun delete(id: String) {
            viewModelScope.launch {
                val gym = unlessWriteFails { gyms.delete(id) } ?: return@launch
                deleted = gym
                undo.value =
                    UndoPrompt(--lastPromptId, R.string.item_deleted, gym.name.cutForDisplay(NAME_MAX_CODE_POINTS))
            }
        }

        fun undoDelete(promptId: Long) {
            if (undo.value?.id != promptId) return
            dismissUndo(promptId)
            deleted?.let(gyms::restore)
        }

        fun dismissUndo(promptId: Long) = undo.update { it?.takeIf { prompt -> prompt.id != promptId } }
    }

// The default gym first, the others by name.
private fun List<GymOverview>.toRows(): List<GymRow> {
    val collator = Collator.getInstance()
    return sortedWith(
        compareByDescending<GymOverview> { it.isDefault }
            .thenBy(collator) { it.name }
            .thenBy { it.id },
    ).map {
        GymRow(
            id = it.id,
            name = it.name.cutForDisplay(NAME_MAX_CODE_POINTS),
            isDefault = it.isDefault,
            equipmentTypes = if (it.everythingAvailable) null else it.availableTypes,
        )
    }
}
