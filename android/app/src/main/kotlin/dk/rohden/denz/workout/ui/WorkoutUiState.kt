package dk.rohden.denz.workout.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.data.device.DevicePreferences
import dk.rohden.denz.data.gym.EquipmentAtGym
import dk.rohden.denz.data.gym.GymOverview
import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.data.masterdata.ExerciseOption
import dk.rohden.denz.designsystem.DraftKey
import dk.rohden.denz.designsystem.SetDraft
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.gym.PlateResult
import dk.rohden.denz.domain.gym.WEIGHT_TOLERANCE_KG
import dk.rohden.denz.domain.gym.WeightProfile
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.records.LiveKeyRecords
import dk.rohden.denz.domain.records.LiveRecords
import dk.rohden.denz.domain.records.RecordKey
import dk.rohden.denz.domain.records.RecordTimeline
import dk.rohden.denz.domain.records.recordKey
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.CurrentRules
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.domain.workout.FirstTimeRule
import dk.rohden.denz.domain.workout.HistoryKey
import dk.rohden.denz.domain.workout.HistorySummary
import dk.rohden.denz.domain.workout.IncreaseSuggestion
import dk.rohden.denz.domain.workout.LastResultRule
import dk.rohden.denz.domain.workout.PrefillRules
import dk.rohden.denz.domain.workout.RequiredValues
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetProgress
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.StatusRules
import dk.rohden.denz.domain.workout.Steps
import dk.rohden.denz.domain.workout.ValueSteps
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutRules
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.domain.workout.get
import dk.rohden.denz.domain.workout.historyKey
import dk.rohden.denz.domain.workout.with
import dk.rohden.denz.records.ui.ShownRecord
import dk.rohden.denz.records.ui.ShownRecords
import dk.rohden.denz.records.ui.shownRecords
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import kotlin.math.abs

/** What a working set is compared with. A value that does not exist is null. */
@Immutable
data class SetReferences(
    val target: SetValues? = null,
    val last: SetValues? = null,
    val pb: ShownRecords? = null,
    /** The records the set beat when it was done, the one to name first. */
    val beaten: List<ShownRecord> = emptyList(),
)

/** The offered weight and how much it differs from the hardest of last time. */
@Immutable
data class SuggestionModel(
    val weightKg: Double,
    val changeKg: Double,
)

@Immutable
data class WorkoutSetModel(
    val id: String,
    /** The number among the working sets; null for a warm-up. */
    val number: Int?,
    val status: SetProgress,
    /** The logged values, or the prefilled ones while pending. */
    val values: SetValues,
    /** The fields that can be edited, empty for a set that is read-only. */
    val fields: List<SetField> = emptyList(),
    val drafts: Map<SetField, SetDraft> = emptyMap(),
    /** The fields with − and + buttons. */
    val steps: Map<SetField, Steps> = emptyMap(),
    /** Only on the working sets of the current exercise, and null when there is nothing to show. */
    val references: SetReferences? = null,
    val canSkip: Boolean = false,
    val canRemove: Boolean = false,
    val canReopen: Boolean = false,
    val note: String? = null,
    val canNote: Boolean = false,
)

@Immutable
data class EquipmentChoice(
    val optionId: String,
    val equipment: String,
    val available: Boolean,
)

/** What the current exercise can be changed to. */
@Immutable
data class ChangeModel(
    /** The other equipment it allows, in the user's order. */
    val equipment: List<EquipmentChoice> = emptyList(),
    /** False once a set is completed, when only skipping is left. */
    val canChange: Boolean = true,
)

@Immutable
data class GymChoice(
    val id: String,
    val name: String,
)

@Immutable
data class WorkoutGymModel(
    /** Null while there is no gym, and everything is available. */
    val name: String? = null,
    val selectedId: String? = null,
    val choices: List<GymChoice> = emptyList(),
)

/** How the current set's weight is loaded on the bar. */
@Immutable
data class PlateModel(
    val setId: String,
    val targetKg: Double,
    val barKg: Double,
    val result: PlateResult,
)

@Immutable
data class SwapOption(
    val optionId: String,
    val equipment: String,
)

/** The gym does not have the equipment of the exercise. */
@Immutable
data class MissingEquipmentModel(
    val equipment: String,
    /** The other equipment the gym has, in the user's order. */
    val options: List<SwapOption>,
    /** False once a set is completed, when the exercise can no longer be changed. */
    val canChange: Boolean,
)

@Immutable
data class WorkoutExerciseModel(
    val id: String,
    /** Null when the exercise is gone. */
    val name: ExerciseName?,
    val sets: List<WorkoutSetModel>,
    val status: ExerciseStatus = ExerciseStatus.PENDING,
    val completedSets: Int = 0,
    val workingSets: Int = 0,
    /** Stored by a newer app version in a way this one cannot read. */
    val readOnly: Boolean = false,
    val assisted: Boolean = false,
    /** Null where no plate calculator is offered. */
    val plates: PlateModel? = null,
    val missingEquipment: MissingEquipmentModel? = null,
    /** Never done with this equipment. */
    val firstTime: Boolean = false,
    val suggestion: SuggestionModel? = null,
    /** Whether there is a pending set left to do. */
    val hasPending: Boolean = false,
    val canAddSet: Boolean = false,
    /** Only for the current exercise, and null when it cannot be read. */
    val change: ChangeModel? = null,
    val recovery: RecoveryPillModel? = null,
    /** Copied from the plan and read-only. */
    val planNote: String? = null,
    val note: String? = null,
    val canNote: Boolean = false,
    /** At the workout's gym: empty while there is none, null where none can be kept. */
    val machineNote: String? = null,
)

/** What the pinned button does. */
@Immutable
sealed interface PrimaryAction {
    data class SetDone(
        val setId: String,
        /** The required values that are empty or invalid; SET DONE waits for them. */
        val missing: List<SetField> = emptyList(),
        val readOnly: Boolean = false,
        val assisted: Boolean = false,
    ) : PrimaryAction

    data object Finish : PrimaryAction
}

@Immutable
data class WorkoutUiState(
    val loaded: Boolean = false,
    /** The workout is not the active one any more. */
    val gone: Boolean = false,
    /** It left because the user finished it here. */
    val finished: Boolean = false,
    val name: String = "",
    val canRename: Boolean = false,
    val exercises: List<WorkoutExerciseModel> = emptyList(),
    val currentExerciseId: String? = null,
    val primary: PrimaryAction = PrimaryAction.Finish,
    val canUndoSet: Boolean = false,
    val weightUnit: WeightUnit = WeightUnit.KG,
    val distanceUnit: DistanceUnit = DistanceUnit.KM,
    val gym: WorkoutGymModel = WorkoutGymModel(),
    val canAddExercise: Boolean = false,
    /** The last change that can be taken back. */
    val undo: UndoPrompt? = null,
    val note: String? = null,
    val keepScreenOn: Boolean = false,
    val setDoneHaptics: Boolean = false,
    /** Null while nobody rests. */
    val rest: RestModel? = null,
    val pbCelebration: PbCelebration? = null,
    /** The percentage of a records recalculation that runs long, else null. */
    val updatingRecords: Int? = null,
) {
    val units: UnitDefaults get() = UnitDefaults(weightUnit, distanceUnit)
}

/** The machine settings at one gym, by exercise id. */
internal data class MachineNotes(
    val gymId: String,
    val byExercise: Map<String, String>,
)

/** What a workout is shown with besides itself. */
internal data class WorkoutReference(
    val exercises: List<Exercise> = emptyList(),
    val units: UnitDefaults = UnitDefaults(WeightUnit.KG, DistanceUnit.KM),
    val gyms: List<GymOverview> = emptyList(),
    /** By equipment id, at the workout's gym. */
    val equipment: Map<String, EquipmentAtGym> = emptyMap(),
    /** Empty until loaded; logging does not wait for it. */
    val history: Map<HistoryKey, HistorySummary> = emptyMap(),
    /** Empty until loaded, like [history]. */
    val timelines: Map<RecordKey, RecordTimeline> = emptyMap(),
    /** By exercise entry id. */
    val recovery: Map<String, RecoveryPillModel> = emptyMap(),
    /** Null until loaded, and while there is no gym. */
    val machineNotes: MachineNotes? = null,
    val device: DevicePreferences = DevicePreferences(),
) {
    private val byId = exercises.associateBy { it.id }

    fun exercise(entry: WorkoutExercise): Exercise? = byId[entry.exerciseId]

    fun option(entry: WorkoutExercise): ExerciseOption? =
        exercise(entry)?.options?.firstOrNull { it.id == entry.optionId }

    fun equipmentOf(entry: WorkoutExercise): EquipmentAtGym? = option(entry)?.let { equipment[it.equipmentId] }

    fun prefill(entry: WorkoutExercise): Map<String, SetValues> {
        val known = history[entry.historyKey]
        return PrefillRules.prefill(entry, known?.lastResult.orEmpty(), FirstTimeRule.applies(known))
    }

    fun suggestion(entry: WorkoutExercise) =
        history[entry.historyKey]?.takeUnless { entry.readOnly }?.let {
            IncreaseSuggestion.of(entry.trackingType, entry.convention, it.lastWorkout, equipmentOf(entry)?.profile)
        }
}

/** The values [set] shows: what is stored on it, or else what is prefilled, with what is typed but not stored. */
internal fun shownValues(
    exercise: WorkoutExercise,
    set: WorkoutSet,
    prefill: Map<String, SetValues>,
    drafts: Map<DraftKey, SetDraft>,
): SetValues {
    val stored =
        when (set.status) {
            SetStatus.Known.PENDING -> RequiredValues.recorded(exercise, prefill.getValue(set.id))
            SetStatus.Known.COMPLETED -> set.values
            else -> prefill.getValue(set.id)
        }
    return RequiredValues.fields(exercise).fold(stored) { values, field ->
        drafts[DraftKey(set.id, field)]?.let { values.with(field, it.value) } ?: values
    }
}

internal fun workoutUiState(
    workout: Workout,
    reference: WorkoutReference,
    drafts: Map<DraftKey, SetDraft>,
): WorkoutUiState {
    val current = CurrentRules.currentExercise(workout)
    val currentSet = CurrentRules.currentSet(workout)
    val gym = gymModel(workout, reference.gyms)
    val machineNotes = reference.machineNotes?.takeIf { it.gymId == gym.selectedId }
    val records = LiveRecords.evaluate(reference.timelines, workout)
    val exercises =
        workout.exercises.map { entry ->
            val model =
                entry
                    .toModel(reference, current?.id, currentSet?.id, drafts)
                    .copy(machineNote = machineNotes?.let { it.byExercise[entry.exerciseId].orEmpty() })
            if (entry.id == current?.id) {
                model
                    .withHistory(
                        entry,
                        reference,
                        records[entry.recordKey],
                    ).copy(change = entry.changeModel(reference))
            } else {
                model.withNewRecords(records[entry.recordKey])
            }
        }
    return WorkoutUiState(
        loaded = true,
        name = workout.name,
        canRename = workout.isQuick,
        exercises = exercises,
        currentExerciseId = current?.id,
        primary = primaryAction(current, currentSet, reference, drafts),
        weightUnit = reference.units.weightUnit,
        distanceUnit = reference.units.distanceUnit,
        gym = gym,
        canAddExercise = WorkoutRules.canAddExercise(workout),
        note = workout.note,
    )
}

private fun gymModel(
    workout: Workout,
    gyms: List<GymOverview>,
): WorkoutGymModel {
    val default = gyms.firstOrNull { it.isDefault }
    return WorkoutGymModel(
        name = workout.gymName ?: default?.name,
        selectedId = workout.gymId ?: default?.id,
        choices = gyms.map { GymChoice(it.id, it.name) },
    )
}

private fun primaryAction(
    exercise: WorkoutExercise?,
    set: WorkoutSet?,
    reference: WorkoutReference,
    drafts: Map<DraftKey, SetDraft>,
): PrimaryAction {
    if (exercise == null || set == null) return PrimaryAction.Finish
    val shown = shownValues(exercise, set, reference.prefill(exercise), drafts)
    return PrimaryAction.SetDone(
        setId = set.id,
        missing = RequiredValues.missing(exercise, shown),
        readOnly = exercise.readOnly,
        assisted = exercise.assisted,
    )
}

private val WorkoutExercise.assisted: Boolean get() = convention == WeightConvention.Known.ASSISTED

private fun WorkoutExercise.toModel(
    reference: WorkoutReference,
    currentEntryId: String?,
    currentSetId: String?,
    drafts: Map<DraftKey, SetDraft>,
): WorkoutExerciseModel {
    val known = reference.exercise(this)
    val prefill = reference.prefill(this)
    val fields = RequiredValues.fields(this)
    val profile = reference.equipmentOf(this)?.profile
    var number = 0
    val working = sets.filter { it.kind != SetKind.Known.WARMUP }
    val models =
        sets.map { set ->
            val writable = !readOnly && !set.readOnly
            val editable = writable && set.status != SetStatus.Known.SKIPPED
            val values = if (readOnly) prefill.getValue(set.id) else shownValues(this, set, prefill, drafts)
            WorkoutSetModel(
                id = set.id,
                number = if (set.kind == SetKind.Known.WARMUP) null else ++number,
                status = StatusRules.set(set, currentSetId),
                values = values,
                fields = if (editable) fields else emptyList(),
                drafts =
                    fields
                        .mapNotNull { field -> drafts[DraftKey(set.id, field)]?.let { field to it } }
                        .toMap(),
                canSkip = set.status == SetStatus.Known.PENDING && !set.readOnly,
                canRemove = set.status == SetStatus.Known.PENDING && writable,
                canReopen = set.status == SetStatus.Known.SKIPPED && !set.readOnly,
                note = set.note,
                canNote = writable,
                steps =
                    if (editable) {
                        fields
                            .mapNotNull { field ->
                                ValueSteps.of(field, values[field], profile, reference.units)?.let { field to it }
                            }.toMap()
                    } else {
                        emptyMap()
                    },
            )
        }
    return WorkoutExerciseModel(
        id = id,
        name = reference.option(this)?.name ?: known?.name,
        sets = models,
        status = StatusRules.exercise(this, currentEntryId),
        completedSets = working.count { it.status == SetStatus.Known.COMPLETED },
        workingSets = working.size,
        readOnly = readOnly,
        assisted = assisted,
        plates = plates(profile, models.firstOrNull { it.id == currentSetId }),
        missingEquipment = missingEquipment(reference),
        hasPending = hasPending,
        canAddSet = !readOnly && WorkoutRules.canAddSet(this),
        recovery = reference.recovery[id],
        planNote = planNote,
        note = note,
        canNote = !readOnly,
    )
}

/** The target, last result and PB of each working set, and what the history suggests. */
private fun WorkoutExerciseModel.withHistory(
    entry: WorkoutExercise,
    reference: WorkoutReference,
    records: LiveKeyRecords?,
): WorkoutExerciseModel {
    val history = reference.history[entry.historyKey]
    val lastResult = history?.lastResult.orEmpty()
    val pb = records?.let { shownRecords(it.records) }
    val suggestion = reference.suggestion(entry)
    val stored = entry.sets.associateBy { it.id }

    fun recorded(values: SetValues?) = values?.let { RequiredValues.recorded(entry, it) }?.takeIf { it != SetValues() }

    return copy(
        sets =
            sets.map { set ->
                val number = set.number ?: return@map set
                val references =
                    SetReferences(
                        target = recorded(stored.getValue(set.id).targets.takeIf { entry.showsTargets }),
                        last = recorded(LastResultRule.at(lastResult, number - 1)),
                        pb = pb,
                        beaten = records.beatenBy(set.id),
                    )
                val shown =
                    references.target != null ||
                        references.last != null ||
                        references.pb?.main != null ||
                        references.beaten.isNotEmpty()
                set.copy(references = references.takeIf { shown })
            },
        firstTime = FirstTimeRule.applies(history),
        suggestion =
            suggestion
                ?.takeIf { IncreaseSuggestion.apply(entry, it) != null && !pendingWorkingSetsHave(it.weightKg) }
                ?.let { SuggestionModel(it.weightKg, it.weightKg - it.fromKg) },
    )
}

private fun WorkoutExerciseModel.pendingWorkingSetsHave(weightKg: Double): Boolean =
    sets
        .filter { it.number != null && (it.status == SetProgress.PENDING || it.status == SetProgress.CURRENT) }
        .all { set -> set.values.weightKg?.let { abs(it - weightKg) <= WEIGHT_TOLERANCE_KG } == true }

private fun WorkoutExercise.plates(
    profile: WeightProfile?,
    currentSet: WorkoutSetModel?,
): PlateModel? {
    val bar = (profile as? WeightProfile.Bar).takeIf { convention == WeightConvention.Known.TOTAL_INCL_BAR }
    val target = currentSet?.values?.weightKg
    if (bar == null || target == null) return null
    return PlateModel(currentSet.id, target, bar.barKg, bar.plates(target))
}

private fun WorkoutExercise.missingEquipment(reference: WorkoutReference): MissingEquipmentModel? {
    val option = reference.option(this)
    if (readOnly || option == null || reference.equipmentOf(this)?.available != false) return null
    val canChange = !hasCompleted
    val others =
        otherOptions(reference)
            .filter { reference.equipment[it.equipmentId]?.available == true }
            .map { SwapOption(it.id, it.equipmentName) }
    return MissingEquipmentModel(option.equipmentName, if (canChange) others else emptyList(), canChange)
}

private fun WorkoutExercise.otherOptions(reference: WorkoutReference): List<ExerciseOption> =
    reference
        .exercise(this)
        ?.options
        .orEmpty()
        .filter { it.id != optionId && !it.archived && it.convention is WeightConvention.Known }
        .sortedBy { it.position }

private fun WorkoutExercise.changeModel(reference: WorkoutReference): ChangeModel? {
    // Equipment that the gym has not told about yet counts as there.
    val choices = {
        otherOptions(reference).map {
            EquipmentChoice(it.id, it.equipmentName, reference.equipment[it.equipmentId]?.available != false)
        }
    }
    return when {
        readOnly -> null
        hasCompleted -> ChangeModel(canChange = false)
        else -> ChangeModel(choices())
    }
}
