package dk.rohden.denz.portable.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.domain.portable.PortableError
import dk.rohden.denz.domain.portable.ReadResult
import dk.rohden.denz.portable.data.FileBytes
import dk.rohden.denz.portable.data.ImportCache
import dk.rohden.denz.portable.data.PortableReader
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The route's argument. */
private const val SOURCE = "source"
private const val CACHED_FILE = "cachedFile"
private const val PROGRESS_DELAY_MILLIS = 200L

@Immutable
sealed interface ImportStage {
    /** Progress is left out at first, so that a quick file does not flash an indicator. */
    data class Reading(
        val showsProgress: Boolean = false,
    ) : ImportStage

    /** The file passed every check. [name] is the movement of the exercise it shares. */
    data class Accepted(
        val name: String,
    ) : ImportStage

    data class Refused(
        val error: PortableError,
    ) : ImportStage
}

data class ImportUiState(
    val stage: ImportStage = ImportStage.Reading(),
)

@HiltViewModel
class ImportViewModel
    @Inject
    constructor(
        private val reader: PortableReader,
        private val cache: ImportCache,
        private val savedState: SavedStateHandle,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(ImportUiState())
        val uiState: StateFlow<ImportUiState> = mutableState.asStateFlow()

        init {
            viewModelScope.launch {
                val progress =
                    launch {
                        delay(PROGRESS_DELAY_MILLIS)
                        mutableState.value = ImportUiState(ImportStage.Reading(showsProgress = true))
                    }
                val stage = read()
                progress.cancel()
                mutableState.value = ImportUiState(stage)
            }
        }

        private suspend fun read(): ImportStage {
            val bytes =
                savedState.get<String>(CACHED_FILE)?.let { cache.read(it) }
                    ?: when (val file = reader.read(savedState[SOURCE])) {
                        is FileBytes.Refused -> return ImportStage.Refused(file.error)
                        is FileBytes.Read -> file.bytes.also { savedState[CACHED_FILE] = cache.write(it) }
                    }
            return when (val result = reader.check(bytes)) {
                is ReadResult.Refused -> {
                    ImportStage.Refused(result.error)
                }

                is ReadResult.Accepted -> {
                    val file = result.content.file
                    ImportStage.Accepted(file.exercises.first { it.ref == file.root?.ref }.movement)
                }
            }
        }

        override fun onCleared() {
            savedState.get<String>(CACHED_FILE)?.let(cache::delete)
        }
    }
