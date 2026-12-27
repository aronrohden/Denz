package dk.rohden.denz.exercises.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.masterdata.Equipment
import dk.rohden.denz.data.masterdata.EquipmentRepository
import dk.rohden.denz.data.masterdata.NewEquipment
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.data.user.observeWeightUnit
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.exercise.ExistingName
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.parseIncrement
import dk.rohden.denz.domain.format.MAX_DECIMAL_INPUT_LENGTH
import dk.rohden.denz.domain.units.UnitInputResult
import dk.rohden.denz.domain.units.WeightUnit
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

/** The route argument: the type to edit, or none for a new one. */
private const val EQUIPMENT_ID = "equipmentId"
private const val CONVENTION = "convention"
private const val SHOW_IN_NAME = "showInName"
private const val INCREMENT_TEXT = "incrementText"
private const val INCREMENT_UNIT = "incrementUnit"

// Whether the typed increment can be stored, and then its value; none stands for no increment.
private const val INCREMENT_USABLE = "incrementUsable"
private const val INCREMENT_KG = "incrementKg"
private const val INCREMENT_UNSTORED = "incrementUnstored"

@Immutable
data class EquipmentEditorUiState(
    val isNew: Boolean,
    val loaded: Boolean = false,
    /** The type that was to be edited does not exist. */
    val missing: Boolean = false,
    val name: String = "",
    val nameError: NameError? = null,
    val usedBy: Int? = null,
    val convention: WeightConvention = WeightConvention.Known.TOTAL_INCL_BAR,
    val incrementKg: Double? = null,
    /** What was typed in the shown unit; null shows [incrementKg]. */
    val incrementText: String? = null,
    val weightUnit: WeightUnit = WeightUnit.KG,
    val showInName: Boolean = true,
)

/** A new type is stored as soon as its name is valid. */
@HiltViewModel
class EquipmentEditorViewModel
    @Inject
    constructor(
        private val repository: EquipmentRepository,
        preferences: UserPreferencesRepository,
        private val savedState: SavedStateHandle,
        idGenerator: IdGenerator,
    ) : ViewModel() {
        private val openedId: String? = savedState[EQUIPMENT_ID]
        private val id = savedState.editorId(openedId, idGenerator)
        private val name = NameDraft(savedState) { repository.saveName(id, it, newValues()) }

        private var stored: Equipment? = null
        private var usedBy: Int? = null
        private var weightUnit = WeightUnit.KG
        private var incrementWrite: Job? = null

        private val mutableUiState = MutableStateFlow(EquipmentEditorUiState(isNew = openedId == null))
        val uiState: StateFlow<EquipmentEditorUiState> = mutableUiState.asStateFlow()

        init {
            viewModelScope.launch {
                combine(
                    repository.observe(),
                    preferences.observeWeightUnit(),
                    repository.items.observeUsage(id),
                    ::Triple,
                ).collect { (equipment, unit, usage) ->
                    usedBy = usage
                    val restored = !mutableUiState.value.loaded
                    stored = equipment.firstOrNull { it.id == id }
                    weightUnit = unit
                    name.others = equipment.filter { it.id != id }.map { ExistingName(it.name, it.archived) }
                    publish()
                    // Drafts that the last process did not get to store.
                    if (restored) storeDrafts()
                }
            }
        }

        fun changeName(input: String) {
            name.change(input, viewModelScope)
            publish()
        }

        fun changeConvention(convention: WeightConvention.Known) {
            savedState[CONVENTION] = convention.code
            publish()
            repository.setDefaultConvention(id, convention)
        }

        fun changeShowInName(showInName: Boolean) {
            savedState[SHOW_IN_NAME] = showInName
            publish()
            repository.setShowInName(id, showInName)
        }

        /** [input] is read in the shown unit and the number format of [locale]. An empty input removes it. */
        fun changeIncrement(
            input: String,
            locale: Locale,
        ) {
            val text = input.take(MAX_DECIMAL_INPUT_LENGTH + 1)
            val kilograms = (parseIncrement(text, locale, weightUnit) as? UnitInputResult.Valid)?.canonicalValue
            val usable = kilograms != null || text.isBlank()
            savedState[INCREMENT_TEXT] = text
            savedState[INCREMENT_UNIT] = weightUnit.code
            savedState[INCREMENT_USABLE] = usable
            savedState[INCREMENT_KG] = kilograms
            savedState[INCREMENT_UNSTORED] = usable
            publish()
            incrementWrite?.cancel()
            incrementWrite =
                viewModelScope.launch {
                    delay(EDIT_DEBOUNCE_MILLIS)
                    storeIncrement()
                }
        }

        override fun onCleared() = storeDrafts()

        private fun storeDrafts() {
            name.store()
            storeIncrement()
        }

        private fun storeIncrement() {
            if (savedState.get<Boolean>(INCREMENT_UNSTORED) != true) return
            repository.setDefaultIncrement(id, savedState[INCREMENT_KG])
            savedState[INCREMENT_UNSTORED] = false
        }

        private fun newValues() =
            NewEquipment(
                defaultConvention = convention(),
                defaultIncrementKg = savedState[INCREMENT_KG],
                showInName = showInName(),
            )

        private fun convention(): WeightConvention =
            savedState.get<String>(CONVENTION)?.let(WeightConvention::fromCode)
                ?: stored?.defaultConvention
                ?: WeightConvention.Known.TOTAL_INCL_BAR

        private fun showInName(): Boolean = savedState[SHOW_IN_NAME] ?: stored?.showInName ?: true

        private fun publish() {
            val typedInShownUnit = savedState.get<String>(INCREMENT_UNIT) == weightUnit.code
            mutableUiState.value =
                EquipmentEditorUiState(
                    isNew = openedId == null,
                    loaded = true,
                    missing = openedId != null && stored == null,
                    name = name.text ?: stored?.name.orEmpty(),
                    nameError = name.error,
                    usedBy = usedBy,
                    convention = convention(),
                    incrementKg =
                        if (savedState.get<Boolean>(INCREMENT_USABLE) == true) {
                            savedState[INCREMENT_KG]
                        } else {
                            stored?.defaultIncrementKg
                        },
                    incrementText = savedState.get<String>(INCREMENT_TEXT).takeIf { typedInShownUnit },
                    weightUnit = weightUnit,
                    showInName = showInName(),
                )
        }
    }
