package dk.rohden.denz.exercises.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.masterdata.Equipment
import dk.rohden.denz.data.masterdata.EquipmentRepository
import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.data.masterdata.ExerciseLibrary
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.masterdata.MuscleGroup
import dk.rohden.denz.data.masterdata.MuscleGroupRepository
import dk.rohden.denz.data.masterdata.NewExercise
import dk.rohden.denz.data.masterdata.Variation
import dk.rohden.denz.data.masterdata.VariationRepository
import dk.rohden.denz.designsystem.SelectOption
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.exercise.ALTERNATE_NAMES_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.ALTERNATE_NAMES_SEPARATOR
import dk.rohden.denz.domain.exercise.AlternateNamesError
import dk.rohden.denz.domain.exercise.AlternateNamesResult
import dk.rohden.denz.domain.exercise.DEFAULT_RECOVERY_HOURS
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.ExerciseNames
import dk.rohden.denz.domain.exercise.ExistingName
import dk.rohden.denz.domain.exercise.HintedExercise
import dk.rohden.denz.domain.exercise.MOVEMENT_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.exercise.NamingHint
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.cutForDisplay
import dk.rohden.denz.domain.exercise.namingHints
import dk.rohden.denz.domain.exercise.parseAlternateNames
import dk.rohden.denz.domain.exercise.resolveReferences
import dk.rohden.denz.domain.exercise.validateMovement
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The route arguments: the exercise to edit, or none for a new one, which can start with a movement. */
private const val EXERCISE_ID = "exerciseId"
private const val INITIAL_MOVEMENT = "initialMovement"

private const val MOVEMENT = "movement"
private const val ALTERNATE_NAMES = "alternateNames"
private const val VARIATIONS = "variationIds"
private const val MUSCLES = "muscleIds"

private const val MAX_VARIATIONS = 2
private const val MAX_MUSCLES = 3

/** More than any valid value needs, so that a huge paste is not kept. */
internal const val MAX_RETAINED_MOVEMENT_LENGTH = 4 * MOVEMENT_MAX_CODE_POINTS
internal const val MAX_RETAINED_ALTERNATE_NAMES_LENGTH = 4 * ALTERNATE_NAMES_MAX_CODE_POINTS

@Immutable
data class ExerciseEditorUiState(
    val isNew: Boolean,
    val loaded: Boolean = false,
    /** The exercise that was to be edited does not exist. */
    val missing: Boolean = false,
    /** Generated from what is in the editor. */
    val name: ExerciseName = ExerciseName("", "", ""),
    val movement: String = "",
    val movementError: NameError? = null,
    val hints: List<NamingHint> = emptyList(),
    /** The chosen ones, in the order they were picked. */
    val variations: List<SelectOption> = emptyList(),
    val variationChoices: List<SelectOption> = emptyList(),
    /** Of every variation, to tell whether one can be added. */
    val variationNames: List<ExistingName> = emptyList(),
    /** In role order: primary, secondary, tertiary. */
    val muscles: List<SelectOption> = emptyList(),
    val muscleChoices: List<SelectOption> = emptyList(),
    val muscleNames: List<ExistingName> = emptyList(),
    val alternateNames: String = "",
    val alternateNamesError: AlternateNamesError? = null,
)

/** A new exercise is stored as soon as its movement is valid. */
@HiltViewModel
class ExerciseEditorViewModel
    @Inject
    constructor(
        private val repository: ExerciseRepository,
        variationRepository: VariationRepository,
        muscleGroupRepository: MuscleGroupRepository,
        equipmentRepository: EquipmentRepository,
        private val savedState: SavedStateHandle,
        idGenerator: IdGenerator,
    ) : ViewModel() {
        private val openedId: String? = savedState[EXERCISE_ID]
        private val id = savedState.editorId(openedId, idGenerator)
        private val movement =
            TextDraft(savedState, MOVEMENT, MAX_RETAINED_MOVEMENT_LENGTH) { input ->
                val valid = validateMovement(input) is NameResult.Valid
                if (valid) repository.saveMovement(id, input, newExercise())
                valid
            }
        private val alternateNames =
            TextDraft(savedState, ALTERNATE_NAMES, MAX_RETAINED_ALTERNATE_NAMES_LENGTH) { input ->
                val valid = parseAlternateNames(input) as? AlternateNamesResult.Valid
                if (valid != null) repository.setAlternateNames(id, valid.names)
                valid != null
            }

        private val words = repository.nameWords
        private var library = ExerciseLibrary()
        private var equipment = emptyList<Equipment>()

        /** At most two, in the order they were picked. */
        val variations =
            ChosenItems(
                savedState = savedState,
                key = VARIATIONS,
                max = MAX_VARIATIONS,
                idGenerator = idGenerator,
                stored = { stored()?.variations?.map { it.id }.orEmpty() },
                existing = { library.variations.map { it.id } },
                add = variationRepository::saveName,
                save = { repository.setVariations(id, it) },
                changed = ::publish,
            )

        /** At most three, in role order: place 0 is primary, 1 secondary and 2 tertiary. */
        val muscles =
            ChosenItems(
                savedState = savedState,
                key = MUSCLES,
                max = MAX_MUSCLES,
                idGenerator = idGenerator,
                stored = { stored()?.muscles?.map { it.id }.orEmpty() },
                existing = { library.muscleGroups.map { it.id } },
                add = { groupId, name -> muscleGroupRepository.saveName(groupId, name, DEFAULT_RECOVERY_HOURS) },
                save = { repository.setMuscles(id, it) },
                changed = ::publish,
            )

        private val mutableUiState = MutableStateFlow(ExerciseEditorUiState(isNew = openedId == null))
        val uiState: StateFlow<ExerciseEditorUiState> = mutableUiState.asStateFlow()

        init {
            val initialMovement = savedState.get<String>(INITIAL_MOVEMENT)
            if (openedId == null && initialMovement != null && movement.text == null) movement.set(initialMovement)
            viewModelScope.launch {
                combine(repository.observe(), equipmentRepository.observe(), ::Pair).collect { (library, equipment) ->
                    val restored = !mutableUiState.value.loaded
                    this@ExerciseEditorViewModel.library = library
                    this@ExerciseEditorViewModel.equipment = equipment
                    publish()
                    // Drafts that the last process did not get to store.
                    if (restored) storeDrafts()
                }
            }
        }

        fun changeMovement(input: String) {
            movement.change(input, viewModelScope)
            publish()
        }

        fun changeAlternateNames(input: String) {
            alternateNames.change(input, viewModelScope)
            publish()
        }

        override fun onCleared() = storeDrafts()

        private fun storeDrafts() {
            movement.store()
            alternateNames.store()
        }

        private fun stored(): Exercise? = library.exercises.firstOrNull { it.id == id }

        private fun newExercise() =
            NewExercise(
                variationIds = variations.ids(),
                alternateNames =
                    (alternateNames.text?.let(::parseAlternateNames) as? AlternateNamesResult.Valid)?.names.orEmpty(),
                muscleIds = muscles.ids(),
            )

        private fun publish() {
            val stored = stored()
            val variationsById = library.variations.associateBy { it.id }
            val groupsById = library.muscleGroups.associateBy { it.id }
            val chosen = resolveReferences(variations.ids(), variationsById)
            val movementText = movement.text ?: stored?.movement.orEmpty()
            val namedMovement = movementText.trim().cutForDisplay(MOVEMENT_MAX_CODE_POINTS)
            mutableUiState.value =
                ExerciseEditorUiState(
                    isNew = openedId == null,
                    loaded = true,
                    missing = openedId != null && stored == null,
                    name =
                        ExerciseNames.name(
                            chosen.map { it.name },
                            namedMovement,
                            stored?.trackingType ?: TrackingType.Known.REPS_WEIGHT,
                            words,
                        ),
                    movement = movementText,
                    movementError = movement.text?.let { (validateMovement(it) as? NameResult.Invalid)?.error },
                    hints = hints(namedMovement, chosen.mapTo(mutableSetOf()) { it.id }),
                    variations = chosen.map { SelectOption(it.id, it.name) },
                    variationChoices =
                        library.variations
                            .filterNot { it.archived }
                            .sortedByName(Variation::name)
                            .map { SelectOption(it.id, it.name) },
                    variationNames = library.variations.map { ExistingName(it.name, it.archived) },
                    muscles = resolveReferences(this.muscles.ids(), groupsById).map { SelectOption(it.id, it.name) },
                    muscleChoices =
                        library.muscleGroups
                            .filterNot { it.archived }
                            .sortedByName(MuscleGroup::name)
                            .map { SelectOption(it.id, it.name) },
                    muscleNames = library.muscleGroups.map { ExistingName(it.name, it.archived) },
                    alternateNames =
                        alternateNames.text
                            ?: stored?.alternateNames?.joinToString(ALTERNATE_NAMES_SEPARATOR).orEmpty(),
                    alternateNamesError =
                        alternateNames.text?.let {
                            (parseAlternateNames(it) as? AlternateNamesResult.Invalid)?.error
                        },
                )
        }

        private fun hints(
            movement: String,
            variationIds: Set<String>,
        ): List<NamingHint> =
            namingHints(
                movement = movement,
                variationIds = variationIds,
                others =
                    library.exercises
                        .filter { it.id != id }
                        .map { other ->
                            HintedExercise(
                                name = other.name.full,
                                movement = other.movement,
                                variationIds = other.variations.mapTo(mutableSetOf()) { it.id },
                                alternateNames = other.alternateNames,
                            )
                        },
                variations = library.variations.map { it.name },
                equipment = equipment.map { it.name },
            )
    }

/** The items picked for the exercise, each only once. [save] is given all of them after every change. */
class ChosenItems internal constructor(
    private val savedState: SavedStateHandle,
    private val key: String,
    private val max: Int,
    private val idGenerator: IdGenerator,
    private val stored: () -> List<String>,
    /** The ids of every item that is not deleted. */
    private val existing: () -> List<String>,
    private val add: (id: String, name: String) -> Unit,
    private val save: (List<String>) -> Unit,
    private val changed: () -> Unit,
) {
    /** Added from the picker here, and maybe not read back yet. */
    private val added = mutableSetOf<String>()

    // One that was deleted elsewhere while the editor was open must not take up a place unseen.
    fun ids(): List<String> {
        val draft = savedState.get<ArrayList<String>>(key) ?: return stored()
        val known = existing().toSet()
        return draft.filter { it in known || it in added }
    }

    /** Puts [id] in [place], or in the first free one. There is no gap before a place. */
    fun choose(
        id: String,
        place: Int = ids().size,
    ) {
        val chosen = ids()
        if (id in chosen || place !in 0..minOf(chosen.size, max - 1)) return
        set(if (place < chosen.size) chosen.toMutableList().also { it[place] = id } else chosen + id)
    }

    /** Those after it move up. */
    fun remove(id: String) = set(ids() - id)

    /** Adds a new item with [name] and chooses it. */
    fun addNew(
        name: String,
        place: Int = ids().size,
    ) {
        val id = idGenerator.newId()
        added += id
        add(id, name)
        choose(id, place)
    }

    private fun set(ids: List<String>) {
        savedState[key] = ArrayList(ids)
        changed()
        save(ids)
    }
}

/** A typed value, kept with the screen and passed to [save] a short while after typing stops. */
private class TextDraft(
    private val savedState: SavedStateHandle,
    private val key: String,
    private val maxLength: Int,
    /** Returns whether the value could be stored. */
    private val save: (String) -> Boolean,
) {
    private var write: Job? = null
    private val unstoredKey = "${key}Unstored"

    val text: String? get() = savedState[key]

    fun set(input: String) {
        savedState[key] = input.take(maxLength)
        savedState[unstoredKey] = true
    }

    fun change(
        input: String,
        scope: CoroutineScope,
    ) {
        set(input)
        write?.cancel()
        write =
            scope.launch {
                delay(EDIT_DEBOUNCE_MILLIS)
                store()
            }
    }

    fun store() {
        if (savedState.get<Boolean>(unstoredKey) != true) return
        val value = text ?: return
        if (save(value)) savedState[unstoredKey] = false
    }
}
