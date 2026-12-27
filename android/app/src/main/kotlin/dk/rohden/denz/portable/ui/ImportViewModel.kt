package dk.rohden.denz.portable.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.portable.PortableError
import dk.rohden.denz.domain.portable.ReadResult
import dk.rohden.denz.domain.portable.ValidatedContent
import dk.rohden.denz.portable.data.FileBytes
import dk.rohden.denz.portable.data.ImportCache
import dk.rohden.denz.portable.data.ImportPlan
import dk.rohden.denz.portable.data.ImportPlanner
import dk.rohden.denz.portable.data.ImportReceipt
import dk.rohden.denz.portable.data.ImportResult
import dk.rohden.denz.portable.data.ImportWriter
import dk.rohden.denz.portable.data.ItemCount
import dk.rohden.denz.portable.data.PortableReader
import dk.rohden.denz.portable.data.PreviewLine
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The route's argument. */
private const val SOURCE = "source"
private const val CACHED_FILE = "cachedFile"
private const val RECEIPT = "receipt"
private const val UNDONE = "undone"
private const val PROGRESS_DELAY_MILLIS = 200L

// The screen offers one undo.
private const val UNDO_PROMPT_ID = 1L

/** What an import adds, before anything is saved. */
@Immutable
data class ImportPreview(
    val name: String,
    @StringRes val typeLabel: Int,
    val icon: ExerciseIcon?,
    val credit: String?,
    val adds: List<PreviewLine>,
    val uses: List<ItemCount>,
)

@Immutable
sealed interface ImportStage {
    /** Progress is left out at first, so that a quick file does not flash an indicator. */
    data class Reading(
        val showsProgress: Boolean = false,
    ) : ImportStage

    /** The file passed every check. [contentChanged] says that the user's data changed under an earlier preview. */
    data class Preview(
        val preview: ImportPreview,
        val contentChanged: Boolean = false,
    ) : ImportStage

    data class Saving(
        val preview: ImportPreview,
        val showsProgress: Boolean = false,
    ) : ImportStage

    data class Done(
        val name: String,
        val rootId: String,
        val undone: Boolean = false,
        /** Storage rejected the undo, so everything imported is still there. */
        val undoFailed: Boolean = false,
        val isGym: Boolean = false,
    ) : ImportStage

    data class Refused(
        val error: PortableError,
    ) : ImportStage
}

data class ImportUiState(
    val stage: ImportStage = ImportStage.Reading(),
    val undoPrompt: UndoPrompt? = null,
)

@HiltViewModel
class ImportViewModel
    @Inject
    constructor(
        private val reader: PortableReader,
        private val cache: ImportCache,
        private val planner: ImportPlanner,
        private val writer: ImportWriter,
        private val savedState: SavedStateHandle,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(ImportUiState())
        val uiState: StateFlow<ImportUiState> = mutableState.asStateFlow()

        private var plan: ImportPlan? = null

        init {
            val receipt = savedState.get<ImportReceipt>(RECEIPT)
            if (receipt != null) {
                showDone(receipt)
            } else {
                viewModelScope.launch {
                    show(withProgress(ImportStage.Reading(showsProgress = true), ::read))
                }
            }
        }

        fun import() {
            val preview = (uiState.value.stage as? ImportStage.Preview)?.preview ?: return
            val planned = checkNotNull(plan)
            show(ImportStage.Saving(preview))
            viewModelScope.launch {
                val result =
                    withProgress(ImportStage.Saving(preview, showsProgress = true)) { writer.write(planned) }
                when (result) {
                    is ImportResult.Saved -> {
                        savedState[RECEIPT] = result.receipt
                        showDone(result.receipt)
                    }

                    is ImportResult.Refused -> {
                        if (result.error == PortableError.ContentChanged) {
                            show(preview(planned.content, contentChanged = true))
                        } else {
                            show(ImportStage.Refused(result.error))
                        }
                    }
                }
            }
        }

        fun undo(promptId: Long) {
            val receipt = savedState.get<ImportReceipt>(RECEIPT) ?: return
            undoPromptHandled(promptId)
            viewModelScope.launch {
                if (writer.undo(receipt)) {
                    savedState[UNDONE] = true
                    showDone(receipt)
                } else {
                    val done =
                        ImportStage.Done(
                            receipt.rootName,
                            receipt.rootId,
                            undoFailed = true,
                            isGym = receipt.isGym,
                        )
                    show(done)
                }
            }
        }

        fun undoPromptHandled(promptId: Long) =
            mutableState.update { if (it.undoPrompt?.id == promptId) it.copy(undoPrompt = null) else it }

        private fun show(stage: ImportStage) {
            mutableState.value = ImportUiState(stage)
        }

        private fun showDone(receipt: ImportReceipt) {
            val undone = savedState[UNDONE] ?: false
            mutableState.value =
                ImportUiState(
                    stage = ImportStage.Done(receipt.rootName, receipt.rootId, undone, isGym = receipt.isGym),
                    undoPrompt =
                        UndoPrompt(UNDO_PROMPT_ID, R.string.import_done, receipt.rootName).takeUnless { undone },
                )
        }

        private suspend fun <T> withProgress(
            progress: ImportStage,
            work: suspend () -> T,
        ): T =
            coroutineScope {
                val shown =
                    launch {
                        delay(PROGRESS_DELAY_MILLIS)
                        show(progress)
                    }
                work().also { shown.cancel() }
            }

        private suspend fun read(): ImportStage {
            val bytes =
                savedState.get<String>(CACHED_FILE)?.let { cache.read(it) }
                    ?: when (val file = reader.read(savedState[SOURCE])) {
                        is FileBytes.Refused -> return ImportStage.Refused(file.error)
                        is FileBytes.Read -> file.bytes.also { savedState[CACHED_FILE] = cache.write(it) }
                    }
            return when (val result = reader.check(bytes)) {
                is ReadResult.Refused -> ImportStage.Refused(result.error)
                is ReadResult.Accepted -> preview(result.content)
            }
        }

        private suspend fun preview(
            content: ValidatedContent,
            contentChanged: Boolean = false,
        ): ImportStage {
            val planned = planner.plan(content).also { plan = it }
            val root = planned.root
            return ImportStage.Preview(
                preview =
                    ImportPreview(
                        name = root.name,
                        typeLabel = root.typeLabel,
                        icon = root.icon,
                        credit =
                            content.file.credit
                                ?.authorName,
                        adds = planned.adds,
                        uses = planned.uses,
                    ),
                contentChanged = contentChanged,
            )
        }

        override fun onCleared() {
            savedState.get<String>(CACHED_FILE)?.let(cache::delete)
        }
    }
