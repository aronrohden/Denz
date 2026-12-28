package dk.rohden.denz.programs.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.designsystem.MessagePrompt
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.cooldownSeconds
import dk.rohden.denz.domain.exercise.recordsWeight
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.PlanSet
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.program.SummaryUnits
import dk.rohden.denz.domain.program.TargetField
import dk.rohden.denz.domain.program.block
import dk.rohden.denz.domain.program.canAddSet
import dk.rohden.denz.domain.program.canRemoveSet
import dk.rohden.denz.domain.program.effectiveOption
import dk.rohden.denz.domain.program.exerciseName
import dk.rohden.denz.domain.program.maxWorkingSets
import dk.rohden.denz.domain.program.targetFields
import dk.rohden.denz.domain.program.validateNotes
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit

/** One planned equipment option of the exercise. */
@Immutable
data class OptionItem(
    val id: String,
    val equipment: String,
    /** Null for an exercise that records no weight, where the convention has no effect. */
    val convention: WeightConvention?,
    val selected: Boolean,
)

@Immutable
data class TargetItem(
    val field: TargetField,
    val text: String,
    val error: TargetError?,
)

/** A row of targets: one set, or with a null [setId] all working sets. */
@Immutable
data class SetRowItem(
    val setId: String?,
    /** The place among the sets of its kind. Zero for the shared row. */
    val number: Int,
    val warmup: Boolean,
    val targets: List<TargetItem>,
    val cooldownSeconds: Int,
    /** True while the exercise decides the cooldown. */
    val followsExercise: Boolean,
    val canRemove: Boolean,
)

@Immutable
data class BlockEditorUiState(
    val loaded: Boolean = false,
    /** There is no such block. */
    val missing: Boolean = false,
    /** A block of a default program, which is only looked at. */
    val readOnly: Boolean = false,
    val blockId: String = "",
    /** Null while the exercise is missing. */
    val name: ExerciseName? = null,
    val options: List<OptionItem> = emptyList(),
    val convention: WeightConvention? = null,
    val notes: String = "",
    val notesError: NameError? = null,
    val notesResets: Int = 0,
    val customised: Boolean = false,
    val warmups: List<SetRowItem> = emptyList(),
    /** The row of all working sets, or null while they are edited one by one. */
    val shared: SetRowItem? = null,
    val working: List<SetRowItem> = emptyList(),
    val setCount: Int = 0,
    val maxSetCount: Int = 0,
    /** Sets of a kind from another app version, which are shown and left alone. */
    val unknown: List<SetRowItem> = emptyList(),
    val canAddSet: Boolean = false,
    val weightUnit: WeightUnit = WeightUnit.KG,
    val distanceUnit: DistanceUnit = DistanceUnit.KM,
    /** Counts the times the fields were taken back to the plan. */
    val revision: Int = 0,
    val undo: PlanUndo? = null,
    val message: MessagePrompt? = null,
)

internal fun blockEditorUiState(
    blockId: String,
    state: PlanState,
    editor: EditorView,
    units: SummaryUnits,
): BlockEditorUiState {
    val block =
        state.overlay.shown?.block(blockId)
            ?: return BlockEditorUiState(loaded = state.loaded, missing = state.loaded)
    val warmups = block.sets.filter { it.kind == SetKind.Known.WARMUP }
    val working = block.workingSets
    val typedNotes = editor.notes.text.takeIf { editor.notedBlockId == blockId }
    val rows = RowMapping(block, editor.typed, units)
    return BlockEditorUiState(
        loaded = true,
        readOnly = state.overlay.shown?.defaultKey != null,
        blockId = blockId,
        name = block.exerciseName,
        options = block.options(),
        convention = block.effectiveOption?.convention,
        notes = typedNotes ?: block.notes.orEmpty(),
        notesError = typedNotes?.let { (validateNotes(it) as? NameResult.Invalid)?.error },
        notesResets = editor.notes.resets,
        customised = block.customised,
        warmups = warmups.mapIndexed { at, set -> rows.item(set.id, set, at + 1) },
        shared = working.firstOrNull()?.takeUnless { block.customised }?.let { rows.item(null, it, 0) },
        working =
            if (block.customised) {
                working.mapIndexed { at, set -> rows.item(set.id, set, at + 1) }
            } else {
                emptyList()
            },
        setCount = working.size,
        maxSetCount = maxWorkingSets(block),
        unknown =
            (block.sets - warmups.toSet() - working.toSet()).mapIndexed { at, set ->
                rows.item(set.id, set, working.size + at + 1)
            },
        canAddSet = canAddSet(block),
        weightUnit = units.weight,
        distanceUnit = units.distance,
        revision = editor.typed.revision,
        undo = state.undo?.prompt,
        message = state.message,
    )
}

private fun Block.options(): List<OptionItem> {
    val exercise = exercise ?: return emptyList()
    return exercise.options.map {
        OptionItem(
            id = it.id,
            equipment = it.equipment,
            convention = it.convention.takeIf { exercise.trackingType.recordsWeight },
            selected = it.id == effectiveOptionId,
        )
    }
}

private class RowMapping(
    private val block: Block,
    private val typed: TypedTarget,
    private val units: SummaryUnits,
) {
    private val fields = block.targetFields()

    fun item(
        setId: String?,
        set: PlanSet,
        number: Int,
    ) = SetRowItem(
        setId = setId,
        number = number,
        warmup = set.kind == SetKind.Known.WARMUP,
        targets = fields.map { target(SetFieldRef(block.id, setId, it), set) },
        cooldownSeconds = cooldownSeconds(set.effectiveCooldownSeconds ?: 0.0),
        followsExercise = set.cooldownSeconds == null,
        canRemove = setId != null && canRemoveSet(block, set),
    )

    private fun target(
        ref: SetFieldRef,
        set: PlanSet,
    ): TargetItem {
        val text = typed.text.takeIf { typed.ref == ref }
        return TargetItem(
            field = ref.field,
            text = text ?: targetText(ref.field, set, units),
            error = text?.let { (parseTarget(ref.field, it, units) as? TargetInput.Invalid)?.error },
        )
    }
}
