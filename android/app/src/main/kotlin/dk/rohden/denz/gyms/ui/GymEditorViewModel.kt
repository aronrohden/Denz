package dk.rohden.denz.gyms.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.gym.GymEditing
import dk.rohden.denz.data.gym.GymInventoryEditing
import dk.rohden.denz.data.gym.GymInventorySource
import dk.rohden.denz.data.gym.GymOverview
import dk.rohden.denz.data.gym.GymOverviewSource
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.data.user.observeWeightUnit
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.exercise.NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.exercise.cutForDisplay
import dk.rohden.denz.domain.gym.validateGymName
import dk.rohden.denz.domain.units.WeightUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The route argument: the gym to edit, or none for a new one. */
private const val GYM_ID = "gymId"
private const val NEW_ID = "newId"
private const val NAME = "name"
private const val NAME_UNSTORED = "nameUnstored"

internal const val EDIT_DEBOUNCE_MILLIS = 300L

/** More than any valid name needs, so that a huge paste is not kept. */
internal const val MAX_RETAINED_GYM_NAME_LENGTH = 4 * NAME_MAX_CODE_POINTS

@Immutable
data class GymEditorUiState(
    val isNew: Boolean,
    val loaded: Boolean = false,
    /** The gym that was to be edited does not exist. */
    val missing: Boolean = false,
    /** A new gym has no row until it has a valid name. */
    val stored: Boolean = false,
    val name: String = "",
    val nameError: NameError? = null,
    val isDefault: Boolean = false,
    val inventory: GymInventoryUiState = GymInventoryUiState(),
    val undo: UndoPrompt? = null,
)

/** A new gym is stored as soon as its name is valid. */
@HiltViewModel
class GymEditorViewModel
    @Inject
    constructor(
        source: GymOverviewSource,
        private val gyms: GymEditing,
        inventorySource: GymInventorySource,
        private val inventoryEditing: GymInventoryEditing,
        preferences: UserPreferencesRepository,
        @DefaultDispatcher dispatcher: CoroutineDispatcher,
        private val savedState: SavedStateHandle,
        idGenerator: IdGenerator,
    ) : ViewModel() {
        private val openedId: String? = savedState[GYM_ID]

        // Kept with the draft, so that a restored process never adds a second gym.
        val gymId: String =
            openedId ?: savedState[NEW_ID] ?: idGenerator.newId().also { savedState[NEW_ID] = it }

        private var gym: GymOverview? = null
        private var otherNames = emptyList<String>()
        private var write: Job? = null
        private var content: InventoryContent? = null
        private var weightUnit = WeightUnit.KG

        private val mutableUiState = MutableStateFlow(GymEditorUiState(isNew = openedId == null))
        val uiState: StateFlow<GymEditorUiState> = mutableUiState.asStateFlow()

        val detail =
            GymDetailEditor(gymId, savedState, inventoryEditing, viewModelScope, ::shownInventory, ::publish)
        val plates = GymPlateEditor(gymId, savedState, inventoryEditing, ::shownInventory, ::publish)

        init {
            viewModelScope.launch {
                combine(
                    source.observe(),
                    inventorySource.observe(gymId).map { it?.let(::InventoryContent) }.flowOn(dispatcher),
                    preferences.observeWeightUnit(),
                    ::Triple,
                ).collect { (overviews, inventory, unit) ->
                    val restored = !mutableUiState.value.loaded
                    gym = overviews.firstOrNull { it.id == gymId }
                    otherNames = overviews.filter { it.id != gymId }.map { it.name }
                    content = inventory
                    weightUnit = unit
                    publish()
                    // Drafts that the last process did not get to store.
                    if (restored) flush()
                }
            }
        }

        fun changeName(input: String) {
            savedState[NAME] = input.take(MAX_RETAINED_GYM_NAME_LENGTH)
            savedState[NAME_UNSTORED] = true
            publish()
            write?.cancel()
            write =
                viewModelScope.launch {
                    delay(EDIT_DEBOUNCE_MILLIS)
                    flush()
                }
        }

        fun setDefault() {
            flush()
            gyms.setDefault(gymId)
        }

        fun setEverythingAvailable(everythingAvailable: Boolean) =
            inventoryEditing.setEverythingAvailable(gymId, everythingAvailable)

        fun setAvailable(
            equipmentId: String,
            available: Boolean,
        ) = inventoryEditing.setAvailable(gymId, equipmentId, available)

        /** Stores a valid name and detail that are still waiting. */
        fun flush() {
            detail.store()
            if (savedState.get<Boolean>(NAME_UNSTORED) != true) return
            val name = (validatedDraft() as? NameResult.Valid)?.name ?: return
            gyms.saveName(gymId, name)
            savedState[NAME_UNSTORED] = false
        }

        override fun onCleared() = flush()

        private fun validatedDraft(): NameResult? =
            savedState.get<String>(NAME)?.let { validateGymName(it, otherNames) }

        private fun publish() {
            mutableUiState.value =
                GymEditorUiState(
                    isNew = openedId == null,
                    loaded = true,
                    missing = openedId != null && gym == null,
                    stored = gym != null,
                    name = savedState[NAME] ?: gym?.name?.cutForDisplay(NAME_MAX_CODE_POINTS).orEmpty(),
                    nameError = (validatedDraft() as? NameResult.Invalid)?.error,
                    isDefault = gym?.isDefault == true,
                    inventory = shownInventory(),
                    undo = plates.undo,
                )
        }

        private fun shownInventory(): GymInventoryUiState {
            val inventory = content ?: return GymInventoryUiState(weightUnit = weightUnit)
            return GymInventoryUiState(
                everythingAvailable = inventory.everythingAvailable,
                platesUnlimited = inventory.platesUnlimited,
                weightUnit = weightUnit,
                equipment = inventory.rows,
                plates = inventory.plates,
                detail = inventory.detail(detail.openId),
                addingPlate = plates.adding,
            )
        }
    }
