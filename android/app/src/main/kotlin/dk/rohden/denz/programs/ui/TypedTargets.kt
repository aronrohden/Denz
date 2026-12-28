package dk.rohden.denz.programs.ui

import androidx.lifecycle.SavedStateHandle
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.SummaryUnits
import dk.rohden.denz.domain.program.TargetField
import dk.rohden.denz.domain.program.block
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

private const val TYPED_BLOCK = "editorBlock"
private const val TYPED_SET = "editorSet"
private const val TYPED_FIELD = "editorField"
private const val TYPED_TEXT = "editorText"
private const val TYPED_UNSTORED = "editorUnstored"
private const val MAX_RETAINED_TARGET_LENGTH = 40

/** The field that is being typed in. */
internal data class TypedTarget(
    val ref: SetFieldRef? = null,
    val text: String = "",
    /** Counts the times the fields were taken back to the plan. */
    val revision: Int = 0,
)

/** What is being typed in the target fields of the block editor. */
internal class TypedTargets(
    private val savedState: SavedStateHandle,
    private val edits: PlanEdits,
    private val units: () -> SummaryUnits,
) {
    private val mutableTyped = MutableStateFlow(savedTarget())
    val typed = mutableTyped.asStateFlow()

    fun type(
        ref: SetFieldRef,
        input: String,
    ) {
        // Only the value of one field waits to be stored, so another field's is stored first.
        if (typed.value.ref != ref) edits.flush()
        val next = TypedTarget(ref, input.take(MAX_RETAINED_TARGET_LENGTH), typed.value.revision)
        savedState[TYPED_BLOCK] = ref.blockId
        savedState[TYPED_SET] = ref.setId
        savedState[TYPED_FIELD] = ref.field.name
        savedState[TYPED_TEXT] = next.text
        mutableTyped.update { next }
        store()
    }

    // What cannot be stored stays in its field with its error.
    fun leave(ref: SetFieldRef) {
        val current = typed.value
        if (current.ref != ref) return
        edits.flush()
        if (parseTarget(ref.field, current.text, units()) is TargetInput.Valid) {
            forget()
            mutableTyped.update { TypedTarget(revision = it.revision) }
        }
    }

    fun reset() {
        edits.flush()
        forget()
        mutableTyped.update { TypedTarget(revision = it.revision + 1) }
    }

    fun restore() {
        if (savedState.get<Boolean>(TYPED_UNSTORED) != true) return
        store()
        edits.flush()
    }

    fun written(edit: PlanEdit) {
        if (edit(typed.value) == edit) savedState[TYPED_UNSTORED] = false
    }

    private fun forget() {
        savedState.remove<String>(TYPED_BLOCK)
        savedState.remove<String>(TYPED_SET)
        savedState.remove<String>(TYPED_FIELD)
        savedState.remove<String>(TYPED_TEXT)
        savedState.remove<Boolean>(TYPED_UNSTORED)
    }

    private fun savedTarget(): TypedTarget {
        val blockId = savedState.get<String>(TYPED_BLOCK)
        val field = savedState.get<String>(TYPED_FIELD)
        if (blockId == null || field == null) return TypedTarget()
        val ref = SetFieldRef(blockId, savedState[TYPED_SET], TargetField.valueOf(field))
        return TypedTarget(ref, savedState.get<String>(TYPED_TEXT).orEmpty())
    }

    private fun store() {
        savedState[TYPED_UNSTORED] = true
        edits.typed(checkNotNull(typed.value.ref), edit(typed.value))
    }

    /** Null when the text cannot be stored. */
    private fun edit(target: TypedTarget): PlanEdit? =
        target.ref?.let { ref ->
            val block = edits.settled?.block(ref.blockId)
            val input = parseTarget(ref.field, target.text, units()) as? TargetInput.Valid
            if (block == null || input == null) {
                null
            } else {
                val values = block.rowSets(ref.setId).associate { it.id to input.value }
                PlanEdit.SetTargets(ref.blockId, ref.field, values)
            }
        }
}
