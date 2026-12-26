package dk.rohden.denz.exercises.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.masterdata.MuscleGroup
import dk.rohden.denz.data.masterdata.MuscleGroupRepository
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.exercise.DEFAULT_RECOVERY_HOURS
import dk.rohden.denz.domain.exercise.ExistingName
import dk.rohden.denz.domain.exercise.NameError
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The route argument: the group to edit, or none for a new one. */
private const val MUSCLE_GROUP_ID = "muscleGroupId"
private const val RECOVERY = "recoveryHours"

@Immutable
data class MuscleGroupEditorUiState(
    val isNew: Boolean,
    val loaded: Boolean = false,
    /** The group that was to be edited does not exist. */
    val missing: Boolean = false,
    val name: String = "",
    val nameError: NameError? = null,
    val usedBy: Int? = null,
    val recoveryHours: Int = DEFAULT_RECOVERY_HOURS,
)

/** A new group is stored as soon as its name is valid. */
@HiltViewModel
class MuscleGroupEditorViewModel
    @Inject
    constructor(
        private val repository: MuscleGroupRepository,
        private val savedState: SavedStateHandle,
        idGenerator: IdGenerator,
    ) : ViewModel() {
        private val openedId: String? = savedState[MUSCLE_GROUP_ID]
        private val id = savedState.editorId(openedId, idGenerator)
        private val name =
            NameDraft(savedState) {
                repository.saveName(id, it, savedState[RECOVERY] ?: DEFAULT_RECOVERY_HOURS)
            }

        private var stored: MuscleGroup? = null
        private var usedBy: Int? = null

        private val mutableUiState = MutableStateFlow(MuscleGroupEditorUiState(isNew = openedId == null))
        val uiState: StateFlow<MuscleGroupEditorUiState> = mutableUiState.asStateFlow()

        init {
            viewModelScope.launch {
                combine(repository.observe(), repository.items.observeUsage(id), ::Pair).collect { (groups, usage) ->
                    usedBy = usage
                    val restored = !mutableUiState.value.loaded
                    stored = groups.firstOrNull { it.id == id }
                    name.others = groups.filter { it.id != id }.map { ExistingName(it.name, it.archived) }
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

        fun changeRecovery(hours: Int) {
            savedState[RECOVERY] = hours
            publish()
            repository.setRecoveryHours(id, hours)
        }

        override fun onCleared() = name.store()

        private fun publish() {
            mutableUiState.value =
                MuscleGroupEditorUiState(
                    isNew = openedId == null,
                    loaded = true,
                    missing = openedId != null && stored == null,
                    name = name.text ?: stored?.name.orEmpty(),
                    nameError = name.error,
                    usedBy = usedBy,
                    recoveryHours = savedState[RECOVERY] ?: stored?.recoveryHours ?: DEFAULT_RECOVERY_HOURS,
                )
        }
    }
