package dk.rohden.denz.programs.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import dk.rohden.denz.R
import dk.rohden.denz.data.program.PlanSource
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.program.PlanBlocks
import dk.rohden.denz.domain.program.PlanCopier
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.PlanExercise
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.block
import dk.rohden.denz.domain.program.exerciseName
import dk.rohden.denz.domain.program.session
import dk.rohden.denz.domain.program.sessionOfBlock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** What can be done with the exercise blocks of a session. */
@Immutable
data class BlockCallbacks(
    /** The session, and the exercise and equipment picked for it. */
    val onAdd: (String, String, String) -> Unit = { _, _, _ -> },
    /** The block, and the exercise and equipment picked for it. */
    val onSwap: (String, String, String) -> Unit = { _, _, _ -> },
    val onMoveUp: (String) -> Unit = {},
    val onMoveDown: (String) -> Unit = {},
    /** A block dropped at a new place, with the new order of its session. */
    val onReorder: (String, List<String>) -> Unit = { _, _ -> },
    val onDuplicate: (String) -> Unit = {},
    val onRemove: (String) -> Unit = {},
    val onInlineOpen: (String, InlineField) -> Unit = { _, _ -> },
    val onInlineChange: (String) -> Unit = {},
    /** One step down (-1) or up (1). */
    val onInlineStep: (Int) -> Unit = {},
    val onInlineClose: () -> Unit = {},
)

/** The changes of the blocks of a program. */
internal class BlockActions(
    private val edits: PlanEdits,
    private val inline: InlineEditing,
    private val source: PlanSource,
    private val ids: IdGenerator,
    private val scope: CoroutineScope,
    private val closeEditing: () -> Unit,
) {
    val callbacks =
        BlockCallbacks(
            onAdd = ::add,
            onSwap = ::swap,
            onMoveUp = { move(it, -1) },
            onMoveDown = { move(it, 1) },
            onReorder = ::reorder,
            onDuplicate = ::duplicate,
            onRemove = ::remove,
            onInlineOpen = inline::open,
            onInlineChange = inline::type,
            onInlineStep = inline::step,
            onInlineClose = inline::close,
        )

    private fun add(
        sessionId: String,
        exerciseId: String,
        optionId: String,
    ) = withExercise(exerciseId) { exercise ->
        val session = edits.shown?.session(sessionId) ?: return@withExercise
        val block = PlanBlocks.new(exercise, optionId, ids::newId)
        edits.change(PlanEdit.InsertBlock(sessionId, block, session.blocks.size))
    }

    private fun swap(
        blockId: String,
        exerciseId: String,
        optionId: String,
    ) = withExercise(exerciseId) { exercise ->
        val program = edits.shown
        val block = program?.block(blockId) ?: return@withExercise
        edits.change(PlanBlocks.swap(block, exercise, optionId)) {
            undoOf(program, blockId, R.string.program_item_swapped)
        }
    }

    // What was picked is stored already, as is a new exercise by the time the picker gives it back.
    private fun withExercise(
        exerciseId: String,
        change: (PlanExercise) -> Unit,
    ) {
        closeEditing()
        scope.launch {
            source
                .observeExercises()
                .first()
                .firstOrNull { it.id == exerciseId }
                ?.let(change)
        }
    }

    private fun move(
        blockId: String,
        by: Int,
    ) {
        val session = edits.shown?.sessionOfBlock(blockId) ?: return
        val order = session.blocks.map { it.id }.movedBy(blockId, by) ?: return
        reorder(blockId, order)
    }

    private fun reorder(
        blockId: String,
        order: List<String>,
    ) {
        inline.close()
        val program = edits.shown
        val session = program?.sessionOfBlock(blockId) ?: return
        edits.change(PlanEdit.Reorder(session.id, order)) {
            undoOf(program, blockId, R.string.program_item_moved, position = order.indexOf(blockId) + 1)
        }
    }

    private fun duplicate(blockId: String) {
        inline.close()
        val program = edits.shown
        val session = program?.sessionOfBlock(blockId) ?: return
        val index = session.blocks.indexOfFirst { it.id == blockId }
        val copy = PlanCopier.copy(session.blocks[index], ids::newId)
        edits.change(PlanEdit.InsertBlock(session.id, copy, index + 1)) {
            undoOf(program, blockId, R.string.program_item_duplicated)
        }
    }

    private fun remove(blockId: String) {
        inline.close()
        val program = edits.shown
        if (program?.block(blockId) == null) return
        edits.change(PlanEdit.DeleteBlock(blockId)) { undoOf(program, blockId, R.string.program_item_removed) }
    }

    private fun undoOf(
        program: Program,
        blockId: String,
        @StringRes message: Int,
        position: Int = 0,
    ): PlanUndo {
        val number =
            program
                .sessionOfBlock(blockId)
                ?.blocks
                .orEmpty()
                .indexOfFirst { it.id == blockId } + 1
        val name = program.block(blockId)?.exerciseName?.full
        return PlanUndo(message, PlanSubject.BLOCK, name, number, position)
    }
}
