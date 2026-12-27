package dk.rohden.denz.programs.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.NOTES_MAX_CODE_POINTS
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.PlanSet
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.SummaryUnits
import dk.rohden.denz.domain.program.TargetField
import dk.rohden.denz.domain.program.block
import dk.rohden.denz.domain.program.validateNotes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update

private const val NOTED_BLOCK = "notesBlock"
private const val NOTES = "blockNotes"
private const val MAX_RETAINED_NOTES_LENGTH = 4 * NOTES_MAX_CODE_POINTS

/** One target field of the block editor. A null [setId] is the row that all working sets share. */
@Immutable
data class SetFieldRef(
    val blockId: String,
    val setId: String?,
    val field: TargetField,
)

/** What can be done in the block editor. */
@Immutable
data class BlockEditorCallbacks(
    val onType: (SetFieldRef, String) -> Unit = { _, _ -> },
    val onFieldLeave: (SetFieldRef) -> Unit = {},
    val onNotesChange: (String, String) -> Unit = { _, _ -> },
    val onOption: (String, String) -> Unit = { _, _ -> },
    val onSetCount: (String, Int) -> Unit = { _, _ -> },
    val onAddSet: (String) -> Unit = {},
    val onAddWarmup: (String) -> Unit = {},
    val onRemoveSet: (String, String) -> Unit = { _, _ -> },
    /** The block, the set or null for all working sets, and the seconds or null to follow the exercise. */
    val onCooldown: (String, String?, Int?) -> Unit = { _, _, _ -> },
    val onCustomise: (String) -> Unit = {},
    val onSameForAll: (String) -> Unit = {},
)

internal data class EditorView(
    val typed: TypedTarget = TypedTarget(),
    val notedBlockId: String? = null,
    val notes: NameField = NameField(),
)

/** The sets that a row of the editor writes to. */
internal fun Block.rowSets(setId: String?): List<PlanSet> =
    if (setId == null) workingSets else sets.filter { it.id == setId }

/** The changes that the block editor makes, and what is being typed there. */
internal class BlockEditorActions(
    private val savedState: SavedStateHandle,
    private val edits: PlanEdits,
    units: () -> SummaryUnits,
    ids: IdGenerator,
    closeInline: () -> Unit,
) {
    private val targets = TypedTargets(savedState, edits, units)
    private val changes = BlockSetActions(edits, ids, closeInline, ::reset)
    private val notedBlockId = MutableStateFlow<String?>(savedState[NOTED_BLOCK])
    val notes = TypedName(savedState, NOTES, ::notesEdit)
    val view = combine(targets.typed, notedBlockId, notes.field, ::EditorView)

    val callbacks =
        BlockEditorCallbacks(
            onType = targets::type,
            onFieldLeave = targets::leave,
            onNotesChange = ::changeNotes,
            onOption = changes::chooseOption,
            onSetCount = changes::setCount,
            onAddSet = changes::addSet,
            onAddWarmup = changes::addWarmup,
            onRemoveSet = changes::removeSet,
            onCooldown = changes::cooldown,
            onCustomise = changes::customise,
            onSameForAll = changes::sameForAll,
        )

    /** Stores what is waiting and shows the plan in every field again. */
    fun reset() = targets.reset()

    /** Stores what was typed and not stored, as after process death. Needs the plan to be read. */
    fun restore() = targets.restore()

    fun written(edit: PlanEdit) {
        notes.written(edit)
        targets.written(edit)
    }

    /** Takes in a newly read plan. */
    fun follow(
        old: Program?,
        new: Program,
    ) {
        val id = notedBlockId.value ?: return
        val before = old?.block(id)
        val after = new.block(id)
        if (before != null && after != null && before.notes != after.notes) {
            notes.follow(PlanEdit.SetNotes(id, after.notes))
        }
    }

    private fun changeNotes(
        blockId: String,
        input: String,
    ) {
        if (targets.typed.value.ref != null) edits.flush()
        if (notedBlockId.value != blockId) {
            edits.flush()
            notes.clear()
            savedState[NOTED_BLOCK] = blockId
            notedBlockId.update { blockId }
        }
        edits.typed(notes.type(input.take(MAX_RETAINED_NOTES_LENGTH)))
    }

    private fun notesEdit(input: String): PlanEdit? {
        val id = savedState.get<String>(NOTED_BLOCK)
        val valid = validateNotes(input) as? NameResult.Valid
        return if (id == null || valid == null) null else PlanEdit.SetNotes(id, valid.name.ifEmpty { null })
    }
}
