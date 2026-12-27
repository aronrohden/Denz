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
import dk.rohden.denz.designsystem.MessagePrompt
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.domain.exercise.NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.cutForDisplay
import dk.rohden.denz.portable.data.GymShare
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
    val message: MessagePrompt? = null,
    /** A finished file for the share sheet. */
    val sharedFile: String? = null,
)

private data class Notices(
    val file: String? = null,
    val message: MessagePrompt? = null,
)

@HiltViewModel
class GymsViewModel
    @Inject
    constructor(
        source: GymOverviewSource,
        private val gyms: GymEditing,
        private val sharing: GymShare,
    ) : ViewModel() {
        private val undo = MutableStateFlow<UndoPrompt?>(null)
        private val notices = MutableStateFlow(Notices())
        private var deleted: DeletedGym? = null

        // Counts down, so that an id is never one of the Exercises tab's, whose snackbar shares the host.
        private var lastPromptId = 0L

        val uiState: StateFlow<GymsUiState> =
            combine(source.observe().map { it.toRows() }.flowOn(Dispatchers.Default), undo, notices) {
                rows,
                prompt,
                notice,
                ->
                GymsUiState(true, rows, prompt, message = notice.message, sharedFile = notice.file)
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), GymsUiState())

        fun setDefault(id: String) = gyms.setDefault(id)

        fun export(id: String) {
            viewModelScope.launch {
                val file = unlessWriteFails { sharing.share(id) }
                notices.value =
                    if (file != null) {
                        Notices(file = file)
                    } else {
                        Notices(message = MessagePrompt(--lastPromptId, R.string.gym_export_failed))
                    }
            }
        }

        /** The finished file has reached the share sheet. */
        fun onShared() = notices.update { it.copy(file = null) }

        fun dismissMessage(promptId: Long) =
            notices.update { if (it.message?.id == promptId) it.copy(message = null) else it }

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
            val gym = deleted ?: return
            viewModelScope.launch {
                if (unlessWriteFails { gyms.restore(gym) } == false) {
                    val taken = MessagePrompt(--lastPromptId, R.string.item_error_duplicate)
                    notices.update { it.copy(message = taken) }
                }
            }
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
