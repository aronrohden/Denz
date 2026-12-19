package dk.rohden.denz.home.ui

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.UndoPrompt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

@HiltViewModel
class HomeViewModel
    @Inject
    constructor() : ViewModel() {
        private val mutableUiState = MutableStateFlow(HomeUiState())
        val uiState: StateFlow<HomeUiState> = mutableUiState.asStateFlow()

        private val lock = Any()
        private var lastPromptId = 0L
        private var undoableRemoval: UndoableRemoval? = null

        fun removeRow(id: Int): Unit =
            synchronized(lock) {
                val state = mutableUiState.value
                val index = state.rows.indexOfFirst { it.id == id }
                if (index < 0) return
                val prompt = UndoPrompt(++lastPromptId, R.string.home_row_removed, id.toString())
                undoableRemoval = UndoableRemoval(prompt.id, state.rows[index], index)
                mutableUiState.value =
                    state.copy(
                        rows = state.rows.filterIndexed { position, _ -> position != index },
                        undoPrompt = prompt,
                    )
            }

        fun undoRemoval(promptId: Long): Unit =
            synchronized(lock) {
                val removal = undoableRemoval?.takeIf { it.promptId == promptId } ?: return
                val state = mutableUiState.value
                undoableRemoval = null
                mutableUiState.value =
                    state.copy(
                        rows = state.rows.toMutableList().apply { add(removal.index, removal.row) },
                        undoPrompt = null,
                    )
            }

        fun undoPromptHandled(promptId: Long) =
            synchronized(lock) {
                val state = mutableUiState.value
                if (state.undoPrompt?.id == promptId) mutableUiState.value = state.copy(undoPrompt = null)
            }

        fun restoreRows() =
            synchronized(lock) {
                undoableRemoval = null
                mutableUiState.value = HomeUiState()
            }

        private class UndoableRemoval(
            val promptId: Long,
            val row: SampleRow,
            val index: Int,
        )
    }
