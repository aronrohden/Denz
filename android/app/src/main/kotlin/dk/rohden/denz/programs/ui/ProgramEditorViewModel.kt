package dk.rohden.denz.programs.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.R
import dk.rohden.denz.data.program.PlanEditing
import dk.rohden.denz.data.program.PlanSource
import dk.rohden.denz.designsystem.MessagePrompt
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.exercise.cutForDisplay
import dk.rohden.denz.domain.program.PLAN_NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.program.PROGRAM_NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.validateProgramName
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The route argument of the editor's graph. */
private const val PROGRAM_ID = "programId"
private const val NAME = "programName"
private const val NAME_UNSTORED = "programNameUnstored"
private const val DEBOUNCE_MILLIS = 300L
private const val STOP_TIMEOUT_MILLIS = 5_000L

/** A row of the program screen. */
@Immutable
sealed interface ProgramItem {
    val key: String

    data class Day(
        override val key: String,
        val number: Int,
        val rest: Boolean,
    ) : ProgramItem

    data class Session(
        override val key: String,
        val number: Int,
        /** Null shows the number. */
        val name: String?,
        val exercises: Int,
    ) : ProgramItem
}

@Immutable
data class ProgramUiState(
    val loaded: Boolean = false,
    /** There is no such program. */
    val missing: Boolean = false,
    val title: String = "",
    /** The name field, which keeps what is typed also while it cannot be stored. */
    val name: String = "",
    val nameError: NameError? = null,
    /** Counts the times the field was taken back to the stored name. */
    val nameResets: Int = 0,
    val items: List<ProgramItem> = emptyList(),
    val message: MessagePrompt? = null,
)

private data class Editing(
    val loaded: Boolean = false,
    val overlay: PlanOverlay = PlanOverlay(),
    val draft: String? = null,
    val nameResets: Int = 0,
    val message: MessagePrompt? = null,
)

/** One view model for the whole editor of a program, so that all its screens share one tree and one order of writes. */
@HiltViewModel
class ProgramEditorViewModel
    @Inject
    constructor(
        source: PlanSource,
        private val editing: PlanEditing,
        private val savedState: SavedStateHandle,
        @DefaultDispatcher dispatcher: CoroutineDispatcher,
    ) : ViewModel() {
        private val programId: String = checkNotNull(savedState[PROGRAM_ID])
        private var debounce: Job? = null
        private var lastMessageId = 0L

        private val state = MutableStateFlow(restored())

        val uiState: StateFlow<ProgramUiState> =
            state
                .map(::toUiState)
                .flowOn(dispatcher)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), ProgramUiState())

        init {
            viewModelScope.launch {
                source.observeTree(programId).collect { tree ->
                    state.update { it.copy(loaded = true, overlay = it.overlay.rebased(tree)) }
                }
            }
            // A name that the last process did not get to store.
            flush()
        }

        fun changeName(input: String) {
            val kept = input.take(MAX_RETAINED_PROGRAM_NAME_LENGTH)
            savedState[NAME] = kept
            savedState[NAME_UNSTORED] = true
            debounce?.cancel()
            val edit = nameEdit(kept)
            state.update { it.copy(draft = kept, overlay = it.overlay.typed(edit)) }
            if (edit != null) {
                debounce =
                    viewModelScope.launch {
                        delay(DEBOUNCE_MILLIS)
                        flush()
                    }
            }
        }

        /** Stores what is still waiting. The write is finished also when this view model is gone. */
        fun flush() {
            val waiting = state.value.overlay.unsent ?: return
            state.update { it.copy(overlay = it.overlay.sent(waiting.sequence)) }
            val written = editing.write(programId, waiting.edit)
            viewModelScope.launch {
                if (written.await()) committed(waiting) else failed(waiting)
            }
        }

        fun dismissMessage(messageId: Long) =
            state.update { if (it.message?.id == messageId) it.copy(message = null) else it }

        override fun onCleared() = flush()

        private fun restored(): Editing {
            val draft = savedState.get<String>(NAME)
            val unstored = savedState.get<Boolean>(NAME_UNSTORED) == true
            val edit = draft?.takeIf { unstored }?.let(::nameEdit)
            return Editing(draft = draft, overlay = PlanOverlay().typed(edit))
        }

        private fun nameEdit(input: String): PlanEdit? =
            (validateProgramName(input) as? NameResult.Valid)?.let { PlanEdit.SetProgramName(it.name) }

        private fun isDraft(written: PendingEdit) = savedState.get<String>(NAME)?.let(::nameEdit) == written.edit

        private fun committed(written: PendingEdit) {
            if (isDraft(written)) savedState[NAME_UNSTORED] = false
            state.update { it.copy(overlay = it.overlay.committed(written.sequence)) }
        }

        // The stored state shows again.
        private fun failed(written: PendingEdit) {
            val shownInField = isDraft(written)
            if (shownInField) {
                savedState.remove<String>(NAME)
                savedState[NAME_UNSTORED] = false
            }
            state.update {
                it.copy(
                    overlay = it.overlay.dropped(written.sequence),
                    draft = it.draft.takeUnless { shownInField },
                    nameResets = it.nameResets + if (shownInField) 1 else 0,
                    message = MessagePrompt(++lastMessageId, R.string.program_save_failed),
                )
            }
        }

        private fun toUiState(editing: Editing): ProgramUiState {
            val program = editing.overlay.shown
            val title = program?.name?.cutForDisplay(PROGRAM_NAME_MAX_CODE_POINTS).orEmpty()
            return ProgramUiState(
                loaded = editing.loaded,
                missing = editing.loaded && program == null,
                title = title,
                name = editing.draft ?: title,
                nameError = editing.draft?.let { (validateProgramName(it) as? NameResult.Invalid)?.error },
                nameResets = editing.nameResets,
                items = program?.items().orEmpty(),
                message = editing.message,
            )
        }
    }

private fun Program.items(): List<ProgramItem> =
    phases.flatMap { phase ->
        phase.days.flatMapIndexed { dayIndex, day ->
            val sessions =
                day.sessions.mapIndexed { index, session ->
                    ProgramItem.Session(
                        key = session.id,
                        number = index + 1,
                        name = session.name?.takeIf { it.isNotBlank() }?.cutForDisplay(PLAN_NAME_MAX_CODE_POINTS),
                        exercises = session.blocks.size,
                    )
                }
            listOf(ProgramItem.Day(day.id, dayIndex + 1, day.rest)) + if (day.rest) emptyList() else sessions
        }
    }
