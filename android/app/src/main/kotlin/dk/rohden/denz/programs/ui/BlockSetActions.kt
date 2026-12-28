package dk.rohden.denz.programs.ui

import dk.rohden.denz.R
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.PlanSet
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.program.TargetField
import dk.rohden.denz.domain.program.block
import dk.rohden.denz.domain.program.exerciseName
import dk.rohden.denz.domain.program.maxWorkingSets

/** The changes of the block editor that are made with a tap. */
internal class BlockSetActions(
    private val edits: PlanEdits,
    private val ids: IdGenerator,
    private val closeInline: () -> Unit,
    /** Shows the plan in every field again. */
    private val resetFields: () -> Unit,
) {
    fun chooseOption(
        blockId: String,
        optionId: String,
    ) = change(blockId) {
        // The same exercise with other equipment keeps every target.
        edits.change(PlanEdit.SwapExercise(blockId, it.exerciseId, it.exercise, optionId, it.sets))
    }

    fun setCount(
        blockId: String,
        count: Int,
    ) = change(blockId) { block ->
        resize(block, count.coerceIn(1, maxWorkingSets(block)), ids::newId)?.let { edits.change(it) }
    }

    fun addSet(blockId: String) =
        change(blockId) { block ->
            resize(block, block.workingSets.size + 1, ids::newId)?.let { edits.change(it) }
        }

    fun addWarmup(blockId: String) =
        change(blockId) { block ->
            val warmup =
                PlanSet(
                    id = ids.newId(),
                    kind = SetKind.Known.WARMUP,
                    reps = null,
                    weightKg = null,
                    durationSeconds = null,
                    distanceM = null,
                    cooldownSeconds = null,
                    effectiveCooldownSeconds = block.exercise?.cooldownSeconds,
                )
            val warmups = block.sets.filter { it.kind == SetKind.Known.WARMUP }
            edits.change(PlanEdit.ResizeSets(blockId, warmups + warmup, SetKind.Known.WARMUP))
        }

    fun removeSet(
        blockId: String,
        setId: String,
    ) = change(blockId) { block ->
        val set = block.sets.firstOrNull { it.id == setId } ?: return@change
        val alike = block.sets.filter { it.kind == set.kind }
        val subject = if (set.kind == SetKind.Known.WARMUP) PlanSubject.WARMUP else PlanSubject.SET
        edits.change(PlanEdit.ResizeSets(blockId, alike - set, set.kind)) {
            PlanUndo(R.string.program_item_removed, subject, name = null, number = alike.indexOf(set) + 1)
        }
    }

    fun cooldown(
        blockId: String,
        setId: String?,
        seconds: Int?,
    ) = change(blockId) { block ->
        val values = block.rowSets(setId).associate { it.id to seconds?.toDouble() }
        edits.change(PlanEdit.SetTargets(blockId, TargetField.COOLDOWN, values))
    }

    fun customise(blockId: String) =
        change(blockId) { block ->
            edits.change(PlanEdit.SetCustomised(blockId, true)) {
                modeUndo(block, R.string.program_item_customised)
            }
        }

    fun sameForAll(blockId: String) =
        change(blockId) { block ->
            val working = block.workingSets
            val first = working.firstOrNull() ?: return@change
            // A value from another app version that is outside the rules cannot be written to the other sets.
            val equal =
                TargetField.entries.filter { it.accepts(it.get(first)) }.map { field ->
                    PlanEdit.SetTargets(blockId, field, working.associate { it.id to field.get(first) })
                }
            edits.change(PlanEdit.Batch(listOf(PlanEdit.SetCustomised(blockId, false)) + equal)) {
                modeUndo(block, R.string.program_item_same_for_all)
            }
        }

    private fun modeUndo(
        block: Block,
        message: Int,
    ) = PlanUndo(message, PlanSubject.BLOCK, block.exerciseName?.full, number = 0)

    /** A change other than typing, after which every field shows the plan. */
    private fun change(
        blockId: String,
        change: (Block) -> Unit,
    ) {
        closeInline()
        edits.shown?.block(blockId)?.let(change)
        resetFields()
    }
}
