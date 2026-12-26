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
import dk.rohden.denz.domain.exercise.NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.exercise.validateName
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The route argument: the group to edit, or none for a new one. */
private const val MUSCLE_GROUP_ID = "muscleGroupId"
private const val NEW_ID = "newId"
private const val NAME = "name"
private const val NAME_UNSTORED = "nameUnstored"
private const val RECOVERY = "recoveryHours"
private const val NAME_DEBOUNCE_MILLIS = 300L

/** More than any valid name needs, so that a huge paste is not kept. */
internal const val MAX_RETAINED_NAME_LENGTH = 4 * NAME_MAX_CODE_POINTS

@Immutable
data class MuscleGroupEditorUiState(
    val isNew: Boolean,
    val loaded: Boolean = false,
    /** The group that was to be edited does not exist. */
    val missing: Boolean = false,
    val name: String = "",
    val nameError: NameError? = null,
    val recoveryHours: Int = DEFAULT_RECOVERY_HOURS,
)

/**
 * A new group is stored as soon as its name is valid. The id is taken when the editor opens and kept with the draft, so
 * that a restored process never adds a second group.
 */
@HiltViewModel
class MuscleGroupEditorViewModel
    @Inject
    constructor(
        private val repository: MuscleGroupRepository,
        private val savedState: SavedStateHandle,
        idGenerator: IdGenerator,
    ) : ViewModel() {
        private val openedId: String? = savedState[MUSCLE_GROUP_ID]
        private val id: String =
            openedId ?: savedState[NEW_ID] ?: idGenerator.newId().also { savedState[NEW_ID] = it }

        private var stored: MuscleGroup? = null
        private var others = emptyList<ExistingName>()
        private var nameWrite: Job? = null

        private val mutableUiState = MutableStateFlow(MuscleGroupEditorUiState(isNew = openedId == null))
        val uiState: StateFlow<MuscleGroupEditorUiState> = mutableUiState.asStateFlow()

        init {
            viewModelScope.launch {
                repository.observe().collect { groups ->
                    val restored = !mutableUiState.value.loaded
                    stored = groups.firstOrNull { it.id == id }
                    others = groups.filter { it.id != id }.map { ExistingName(it.name, it.archived) }
                    publish()
                    // A draft that the last process did not get to store.
                    if (restored) storeName()
                }
            }
        }

        fun changeName(input: String) {
            savedState[NAME] = input.take(MAX_RETAINED_NAME_LENGTH)
            savedState[NAME_UNSTORED] = true
            publish()
            nameWrite?.cancel()
            nameWrite =
                viewModelScope.launch {
                    delay(NAME_DEBOUNCE_MILLIS)
                    storeName()
                }
        }

        fun changeRecovery(hours: Int) {
            savedState[RECOVERY] = hours
            publish()
            repository.setRecoveryHours(id, hours)
        }

        override fun onCleared() = storeName()

        private fun storeName() {
            if (savedState.get<Boolean>(NAME_UNSTORED) != true) return
            val name = validName() ?: return
            repository.saveName(id, name, savedState[RECOVERY] ?: DEFAULT_RECOVERY_HOURS)
            savedState[NAME_UNSTORED] = false
        }

        private fun validName(): String? =
            savedState.get<String>(NAME)?.let { (validateName(it, others) as? NameResult.Valid)?.name }

        private fun publish() {
            val draft = savedState.get<String>(NAME)
            mutableUiState.value =
                MuscleGroupEditorUiState(
                    isNew = openedId == null,
                    loaded = true,
                    missing = openedId != null && stored == null,
                    name = draft ?: stored?.name.orEmpty(),
                    nameError = draft?.let { (validateName(it, others) as? NameResult.Invalid)?.error },
                    recoveryHours = savedState[RECOVERY] ?: stored?.recoveryHours ?: DEFAULT_RECOVERY_HOURS,
                )
        }
    }
