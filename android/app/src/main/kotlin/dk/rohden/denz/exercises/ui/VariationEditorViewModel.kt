package dk.rohden.denz.exercises.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.masterdata.Variation
import dk.rohden.denz.data.masterdata.VariationRepository
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.exercise.ExistingName
import dk.rohden.denz.domain.exercise.NameError
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The route argument: the variation to edit, or none for a new one. */
private const val VARIATION_ID = "variationId"

@Immutable
data class VariationEditorUiState(
    val isNew: Boolean,
    val loaded: Boolean = false,
    /** The variation that was to be edited does not exist. */
    val missing: Boolean = false,
    val name: String = "",
    val nameError: NameError? = null,
    val usedBy: Int? = null,
)

/** A new variation is stored as soon as its name is valid. */
@HiltViewModel
class VariationEditorViewModel
    @Inject
    constructor(
        private val repository: VariationRepository,
        savedState: SavedStateHandle,
        idGenerator: IdGenerator,
    ) : ViewModel() {
        private val openedId: String? = savedState[VARIATION_ID]
        private val id = savedState.editorId(openedId, idGenerator)
        private val name = NameDraft(savedState) { repository.saveName(id, it) }

        private var stored: Variation? = null
        private var usedBy: Int? = null

        private val mutableUiState = MutableStateFlow(VariationEditorUiState(isNew = openedId == null))
        val uiState: StateFlow<VariationEditorUiState> = mutableUiState.asStateFlow()

        init {
            viewModelScope.launch {
                val usages = repository.items.observeUsage(id)
                combine(repository.observe(), usages, ::Pair).collect { (variations, usage) ->
                    usedBy = usage
                    val restored = !mutableUiState.value.loaded
                    stored = variations.firstOrNull { it.id == id }
                    name.others = variations.filter { it.id != id }.map { ExistingName(it.name, it.archived) }
                    publish()
                    // A draft that the last process did not get to store.
                    if (restored) name.store()
                }
            }
        }

        fun changeName(input: String) {
            name.change(input, viewModelScope)
            publish()
        }

        override fun onCleared() = name.store()

        private fun publish() {
            mutableUiState.value =
                VariationEditorUiState(
                    isNew = openedId == null,
                    loaded = true,
                    missing = openedId != null && stored == null,
                    name = name.text ?: stored?.name.orEmpty(),
                    nameError = name.error,
                    usedBy = usedBy,
                )
        }
    }
