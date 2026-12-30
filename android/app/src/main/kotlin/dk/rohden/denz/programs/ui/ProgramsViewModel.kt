package dk.rohden.denz.programs.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.program.PlanEditing
import dk.rohden.denz.data.program.PlanShare
import dk.rohden.denz.data.program.PlanSource
import dk.rohden.denz.data.program.ProgramSummary
import dk.rohden.denz.designsystem.MessagePrompt
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.exercise.cutForDisplay
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.PROGRAM_NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.program.validateProgramName
import kotlinx.coroutines.CoroutineDispatcher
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
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

private const val STOP_TIMEOUT_MILLIS = 5_000L

private const val SHEET = "newProgramSheet"
private const val NAME = "newProgramName"
private const val CONFIRMED = "newProgramConfirmed"

/** In the order the groups are shown. */
enum class ProgramGroup {
    ACTIVE,
    DRAFTS,
    COMPLETED,
}

@Immutable
data class ProgramListRow(
    val id: String,
    val name: String,
    val group: ProgramGroup,
    val phases: Int,
    val days: Int,
)

@Immutable
data class ProgramSection(
    val group: ProgramGroup,
    val rows: List<ProgramListRow>,
)

enum class NewProgramStep {
    CHOOSE,
    CATALOGUE,
    COPY,
    NAME,
}

/** The sheet that starts a new program. Nothing is stored before its name is confirmed. */
@Immutable
data class NewProgramSheetState(
    val step: NewProgramStep,
    val name: String = "",
    val nameError: NameError? = null,
    val failed: Boolean = false,
)

/** A default program. */
@Immutable
data class CatalogueRow(
    val id: String,
    val name: String,
    val phases: Int,
    val days: Int,
)

@Immutable
data class ProgramsUiState(
    val loaded: Boolean = false,
    /** Only the groups that have programs. */
    val sections: List<ProgramSection> = emptyList(),
    val newProgram: NewProgramSheetState? = null,
    /** The default programs that are offered. */
    val catalogue: List<CatalogueRow> = emptyList(),
    /** A new program whose editor is to be opened. */
    val openProgramId: String? = null,
    val undo: UndoPrompt? = null,
    val message: MessagePrompt? = null,
    /** A finished file for the share sheet. */
    val sharedFile: String? = null,
    val startDateRequest: ProgramStartDateRequest? = null,
)

private data class Creation(
    val running: Boolean = false,
    val failed: Boolean = false,
    val createdId: String? = null,
)

@HiltViewModel
class ProgramsViewModel
    @Inject
    constructor(
        source: PlanSource,
        private val editing: PlanEditing,
        private val savedState: SavedStateHandle,
        @DefaultDispatcher dispatcher: CoroutineDispatcher,
        sharing: PlanShare,
        private val clock: Clock,
    ) : ViewModel() {
        private val creation = MutableStateFlow(Creation())

        /** What can be done with the programs in the list. */
        val actions =
            ProgramListActions(
                editing,
                sharing,
                viewModelScope,
            ) { copy -> creation.update { it.copy(createdId = copy) } }

        fun todayIn(zone: ZoneId): LocalDate = LocalDate.now(clock.withZone(zone))

        private val sheet =
            combine(
                savedState.getStateFlow<NewProgramStep?>(SHEET, null),
                savedState.getStateFlow(NAME, ""),
                savedState.getStateFlow(CONFIRMED, false),
            ) { step, name, confirmed -> step?.let { sheetState(it, name, confirmed) } }

        val uiState: StateFlow<ProgramsUiState> =
            combine(
                source.observeSummaries().map { it.toSections() }.flowOn(dispatcher),
                source.observeCatalogue().map { it.toCatalogue() }.flowOn(dispatcher),
                sheet,
                creation,
                actions.notices,
            ) {
                sections,
                catalogue,
                shown,
                created,
                notice,
                ->
                ProgramsUiState(
                    loaded = true,
                    sections = sections,
                    catalogue = catalogue,
                    newProgram = shown?.copy(failed = created.failed),
                    openProgramId = created.createdId,
                    undo = notice.undo,
                    message = notice.message,
                    sharedFile = notice.sharedFile,
                    startDateRequest = notice.startDateRequest,
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), ProgramsUiState())

        fun startNewProgram() {
            dismissNewProgram()
            savedState[SHEET] = NewProgramStep.CHOOSE
        }

        fun chooseBlank() {
            savedState[SHEET] = NewProgramStep.NAME
        }

        /** For Start blank on the empty tab, which asks for the name at once. */
        fun startBlank() {
            startNewProgram()
            chooseBlank()
        }

        fun chooseCatalogue() {
            savedState[SHEET] = NewProgramStep.CATALOGUE
        }

        fun chooseCopy() {
            savedState[SHEET] = NewProgramStep.COPY
        }

        fun changeName(input: String) {
            savedState[NAME] = input.take(MAX_RETAINED_PROGRAM_NAME_LENGTH)
            creation.update { it.copy(failed = false) }
        }

        fun createProgram() {
            if (creation.value.running) return
            savedState[CONFIRMED] = true
            val valid = validateProgramName(savedState[NAME] ?: "") as? NameResult.Valid ?: return
            creation.value = Creation(running = true)
            val created = editing.createBlank(valid.name)
            viewModelScope.launch {
                val id = created.await()
                if (id != null) dismissNewProgram()
                creation.value = Creation(failed = id == null, createdId = id)
            }
        }

        fun dismissNewProgram() {
            savedState[SHEET] = null
            savedState[NAME] = ""
            savedState[CONFIRMED] = false
            creation.update { it.copy(failed = false) }
        }

        fun programOpened() = creation.update { it.copy(createdId = null) }

        private fun sheetState(
            step: NewProgramStep,
            name: String,
            confirmed: Boolean,
        ): NewProgramSheetState {
            // An untouched field is not wrong yet.
            val result = validateProgramName(name).takeIf { confirmed || name.isNotEmpty() }
            return NewProgramSheetState(step, name, (result as? NameResult.Invalid)?.error)
        }
    }

private fun List<ProgramSummary>.sortedByName(): List<ProgramSummary> {
    val collator = Collator.getInstance()
    return sortedWith(compareBy<ProgramSummary, String>(collator) { it.name }.thenBy { it.id })
}

private fun List<ProgramSummary>.toCatalogue(): List<CatalogueRow> =
    sortedByName().map {
        CatalogueRow(it.id, it.name.cutForDisplay(PROGRAM_NAME_MAX_CODE_POINTS), it.phases, it.days)
    }

private fun List<ProgramSummary>.toSections(): List<ProgramSection> =
    sortedByName()
        .map {
            ProgramListRow(
                id = it.id,
                name = it.name.cutForDisplay(PROGRAM_NAME_MAX_CODE_POINTS),
                group = it.lifecycle.group(),
                phases = it.phases,
                days = it.days,
            )
        }.groupBy { it.group }
        .toSortedMap()
        .map { (group, rows) -> ProgramSection(group, rows) }

// A program of another app version is never offered as running or finished.
private fun Lifecycle.group(): ProgramGroup =
    when (this) {
        Lifecycle.Known.ACTIVE -> ProgramGroup.ACTIVE
        Lifecycle.Known.COMPLETED -> ProgramGroup.COMPLETED
        Lifecycle.Known.DRAFT, is Lifecycle.Unknown -> ProgramGroup.DRAFTS
    }
