package dk.rohden.denz.exercises.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.masterdata.Equipment
import dk.rohden.denz.data.masterdata.EquipmentRepository
import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.data.masterdata.ExerciseOptionRepository
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.masterdata.MuscleGroupRepository
import dk.rohden.denz.data.masterdata.NewExercise
import dk.rohden.denz.data.masterdata.VariationRepository
import dk.rohden.denz.data.masterdata.unlessWriteFails
import dk.rohden.denz.designsystem.MessagePrompt
import dk.rohden.denz.designsystem.SelectOption
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.exercise.ALTERNATE_NAMES_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.ALTERNATE_NAMES_SEPARATOR
import dk.rohden.denz.domain.exercise.AlternateNamesError
import dk.rohden.denz.domain.exercise.AlternateNamesResult
import dk.rohden.denz.domain.exercise.DEFAULT_COOLDOWN_SECONDS
import dk.rohden.denz.domain.exercise.DEFAULT_PB_MIN_REPS
import dk.rohden.denz.domain.exercise.DEFAULT_RECOVERY_HOURS
import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.ExerciseNames
import dk.rohden.denz.domain.exercise.ExistingName
import dk.rohden.denz.domain.exercise.MOVEMENT_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.exercise.NameWords
import dk.rohden.denz.domain.exercise.NamedOption
import dk.rohden.denz.domain.exercise.NamingHint
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.cutForDisplay
import dk.rohden.denz.domain.exercise.parseAlternateNames
import dk.rohden.denz.domain.exercise.recordsWeight
import dk.rohden.denz.domain.exercise.resolveReferences
import dk.rohden.denz.domain.exercise.validateMovement
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.portable.data.ExerciseShare
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    val trackingType: TrackingType = TrackingType.Known.REPS_WEIGHT,
    /** Stored in a way this version cannot read, so tracking type and options are read-only. */
    val unsupported: Boolean = false,
    /** A program or log refers to the exercise, so its tracking type stays. */
    val trackingLocked: Boolean = false,
    val icon: ExerciseIcon = ExerciseIcon.REPS_WEIGHT,
    val cooldownSeconds: Int = DEFAULT_COOLDOWN_SECONDS.toInt(),
    /** In the user's order. */
    val options: List<EditorOption> = emptyList(),
    /** The types that can be added. */
    val equipmentChoices: List<SelectOption> = emptyList(),
    val optionSheet: OptionSheet? = null,
    val undoPrompt: UndoPrompt? = null,
    val refusedPrompt: MessagePrompt? = null,
    /** A stored, live exercise that this version can read. */
    val shareable: Boolean = false,
    /** A finished file that waits for the share sheet. */
    val sharedFile: String? = null,
)

@Immutable
data class EditorOption(
    val id: String,
    val equipmentId: String,
    val equipment: String,
    val convention: WeightConvention,
    /** The short word that tells apart two options of one type, or null when the type is there once. */
    val qualifier: String?,
    /** Empty while there is no movement. */
    val fullName: String,
    /** A log refers to it, so its convention stays and it can only be archived. */
    val locked: Boolean = false,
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
        optionRepository: ExerciseOptionRepository,
        private val savedState: SavedStateHandle,
        idGenerator: IdGenerator,
        @DefaultDispatcher dispatcher: CoroutineDispatcher,
        sharing: ExerciseShare,
    ) : ViewModel() {
        private val openedId: String? = savedState[EXERCISE_ID]
        private val id = savedState.editorId(openedId, idGenerator)

        /** The exercise that is edited, which a new one has before it is stored. */
        val exerciseId: String get() = id
        val createsExercise: Boolean get() = openedId == null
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
        private val shares = ShareRequests(sharing, viewModelScope, ::publish)

        /** Null until the library is read, so that nothing typed or picked is held against an empty one. */
        private var content: EditorContent? = null

        /** At most two, in the order they were picked. */
        val variations =
            ChosenItems(
                savedState = savedState,
                key = VARIATIONS,
                max = MAX_VARIATIONS,
                idGenerator = idGenerator,
                stored = { stored()?.variations?.map { it.id }.orEmpty() },
                existing = { content?.variationsById?.keys },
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
                existing = { content?.groupsById?.keys },
                add = { groupId, name -> muscleGroupRepository.saveName(groupId, name, DEFAULT_RECOVERY_HOURS) },
                save = { repository.setMuscles(id, it) },
                changed = ::publish,
            )

        val settings =
            EditorSettings(savedState, id, repository, ::stored, { content?.references?.exercise == true }, ::publish)

        val options =
            EditorOptions(
                savedState = savedState,
                idGenerator = idGenerator,
                exerciseId = id,
                repository = optionRepository,
                stored = {
                    stored()?.options.orEmpty().map {
                        DraftOption(
                            it.id,
                            it.equipmentId,
                            it.convention.code,
                            it.position,
                            it.ownPbMinReps,
                            it.ownPbMinDistanceM,
                        )
                    }
                },
                archived = {
                    stored()?.archivedOptions.orEmpty().map {
                        DraftOption(
                            it.id,
                            it.equipmentId,
                            it.convention.code,
                            it.position,
                            it.ownPbMinReps,
                            it.ownPbMinDistanceM,
                        )
                    }
                },
                equipment = { content?.equipment },
                trackingType = { settings.trackingType() },
                pbMinRepsDefault = { content?.library?.pbMinRepsDefault ?: DEFAULT_PB_MIN_REPS },
                distanceUnit = { content?.library?.distanceUnit ?: DistanceUnit.KM },
                referred = { content?.references?.optionIds.orEmpty() },
                scope = viewModelScope,
                changed = ::publish,
            )

        private val mutableUiState = MutableStateFlow(ExerciseEditorUiState(isNew = openedId == null))
        val uiState: StateFlow<ExerciseEditorUiState> = mutableUiState.asStateFlow()

        init {
            val initialMovement = savedState.get<String>(INITIAL_MOVEMENT)
            if (openedId == null && initialMovement != null && movement.text == null) movement.set(initialMovement)
            viewModelScope.launch {
                editorContent(
                    exerciseId = id,
                    library = repository.observe(),
                    equipment = equipmentRepository.observe(),
                    references = repository.observeReferences(id),
                    dispatcher = dispatcher,
                ).collect { prepared ->
                    val restored = content == null
                    content = prepared
                    publish()
                    // Drafts that the last process did not get to store.
                    if (restored) flush()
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

        /** One that came into use meanwhile stays, and archiving it is offered instead. */
        fun removeOption(optionId: String) {
            val removed = options.removals.remove(optionId) ?: return
            viewModelScope.launch {
                val deleted = unlessWriteFails { removed.await() }
                if (deleted != true) options.removals.stays(optionId, refused = deleted == false)
            }
        }

        fun share() {
            flush()
            shares.share(id)
        }

        /** The finished file has reached the share sheet. */
        fun onShared() = shares.fileHandled()

        fun dismissRefusal(promptId: Long) {
            options.removals.refusalHandled(promptId)
            shares.failureHandled(promptId)
        }

        override fun onCleared() = flush()

        /** Stores what was typed without waiting for typing to stop. */
        fun flush() {
            movement.store()
            alternateNames.store()
            options.thresholds.store()
        }

        private fun stored(): Exercise? = content?.stored

        private fun newExercise() =
            NewExercise(
                variationIds = variations.ids(),
                alternateNames =
                    (alternateNames.text?.let(::parseAlternateNames) as? AlternateNamesResult.Valid)?.names.orEmpty(),
                muscleIds = muscles.ids(),
                trackingType = settings.trackingType() as? TrackingType.Known ?: TrackingType.Known.REPS_WEIGHT,
                icon = settings.pickedIcon(),
                cooldownSeconds = settings.cooldownSeconds(),
                options = options.current().map { it.toNewOption() },
            )

        private fun publish() {
            val content = content ?: return
            val stored = content.stored
            val references = content.references
            val chosen = resolveReferences(variations.ids(), content.variationsById)
            val movementText = movement.text ?: stored?.movement.orEmpty()
            val namedMovement = movementText.trim().cutForDisplay(MOVEMENT_MAX_CODE_POINTS)
            val trackingType = settings.trackingType()
            val variationNames = chosen.map { it.name }
            mutableUiState.value =
                ExerciseEditorUiState(
                    isNew = openedId == null,
                    loaded = true,
                    missing = openedId != null && stored == null,
                    name = ExerciseNames.name(variationNames, namedMovement, trackingType, words),
                    trackingType = trackingType,
                    unsupported = stored?.unsupported == true,
                    icon = settings.icon(),
                    cooldownSeconds = settings.cooldownSeconds(),
                    options =
                        editorOptions(options.current(), content.equipment, words) { option, named ->
                            if (namedMovement.isEmpty()) {
                                ""
                            } else {
                                ExerciseNames
                                    .name(variationNames, namedMovement, trackingType, words, option, named)
                                    .full
                            }
                        }.withoutQualifiers(!trackingType.recordsWeight)
                            .map { it.copy(locked = it.id in references.optionIds) },
                    equipmentChoices = content.equipmentChoices,
                    optionSheet = options.sheet(),
                    trackingLocked = references.exercise,
                    undoPrompt = options.removals.prompts.undo,
                    refusedPrompt = options.removals.prompts.refused ?: shares.state.value.failed,
                    shareable = stored != null && !stored.archived && !stored.unsupported,
                    sharedFile = shares.state.value.file,
                    movement = movementText,
                    movementError = movement.text?.let { (validateMovement(it) as? NameResult.Invalid)?.error },
                    hints = content.hints.hints(namedMovement, chosen.mapTo(mutableSetOf()) { it.id }),
                    variations = chosen.map { SelectOption(it.id, it.name) },
                    variationChoices = content.variationChoices,
                    variationNames = content.variationNames,
                    muscles =
                        resolveReferences(muscles.ids(), content.groupsById).map { SelectOption(it.id, it.name) },
                    muscleChoices = content.muscleChoices,
                    muscleNames = content.muscleNames,
                    alternateNames =
                        alternateNames.text
                            ?: stored?.alternateNames?.joinToString(ALTERNATE_NAMES_SEPARATOR).orEmpty(),
                    alternateNamesError =
                        alternateNames.text?.let {
                            (parseAlternateNames(it) as? AlternateNamesResult.Invalid)?.error
                        },
                )
        }
    }

private fun editorOptions(
    options: List<DraftOption>,
    equipment: List<Equipment>,
    words: NameWords,
    fullName: (NamedOption, List<NamedOption>) -> String,
): List<EditorOption> {
    val types = equipment.associateBy { it.id }
    val present = options.mapNotNull { option -> types[option.equipmentId]?.let { option to it } }
    val named =
        present.map { (option, type) ->
            NamedOption(
                option.id,
                type.name.cutForDisplay(NAME_MAX_CODE_POINTS),
                type.showInName,
                WeightConvention.fromCode(option.convention),
            )
        }
    val count = present.groupingBy { (_, type) -> type.id }.eachCount()
    return present.zip(named) { (option, type), name ->
        EditorOption(
            id = option.id,
            equipmentId = type.id,
            equipment = name.equipment,
            convention = name.convention,
            qualifier = words.conventions[name.convention].takeIf { count.getValue(type.id) > 1 },
            fullName = fullName(name, named),
        )
    }
}

private fun List<EditorOption>.withoutQualifiers(without: Boolean) =
    if (without) map { it.copy(qualifier = null) } else this

/** The items picked for the exercise, each only once. [save] is given all of them after every change. */
class ChosenItems internal constructor(
    private val savedState: SavedStateHandle,
    private val key: String,
    private val max: Int,
    private val idGenerator: IdGenerator,
    private val stored: () -> List<String>,
    /** The ids of every item that is not deleted, or null while they are not read. */
    private val existing: () -> Set<String>?,
    private val add: (id: String, name: String) -> Unit,
    private val save: (List<String>) -> Unit,
    private val changed: () -> Unit,
) {
    /** Added from the picker here, and maybe not read back yet. */
    private val added = mutableSetOf<String>()

    // One that was deleted elsewhere while the editor was open must not take up a place unseen.
    fun ids(): List<String> {
        val draft = savedState.get<ArrayList<String>>(key)
        val known = existing()
        return when {
            draft == null -> stored()
            known == null -> draft
            else -> draft.filter { it in known || it in added }
        }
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
