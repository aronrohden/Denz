package dk.rohden.denz.domain.program

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.testing.plannedExercise
import org.junit.Test

class BlockEditTest {
    private var id = 0
    private val press = plannedExercise("press", options = listOf("barbell", "dumbbell"))

    private fun newBlock(option: String = "barbell") = PlanBlocks.new(press, option) { "id${id++}" }

    private fun program(vararg blocks: Block) =
        Program(
            "p",
            "Strength",
            Lifecycle.Known.DRAFT,
            null,
            null,
            listOf(
                Phase(
                    "ph",
                    null,
                    PhaseLength.Once,
                    0,
                    listOf(Day("d", false, listOf(Session("push", "Push", null, blocks.toList())))),
                ),
            ),
        )

    private fun Program.blocks() = checkNotNull(session("push")).blocks

    private fun Block.withTargets() = copy(sets = sets.map { it.copy(reps = 8, weightKg = 60.0) })

    @Test
    fun aNewBlockPlansThreeWorkingSetsWithTheChosenOption() {
        val block = newBlock("dumbbell")

        assertThat(block.effectiveOptionId).isEqualTo("dumbbell")
        assertThat(block.sets.map { it.kind }).containsExactly(
            SetKind.Known.WORKING,
            SetKind.Known.WORKING,
            SetKind.Known.WORKING,
        )
        assertThat(block.sets.map { it.reps to it.weightKg }.distinct()).containsExactly(null to null)
    }

    @Test
    fun swappingToATimedExerciseKeepsTheSetsAndDropsWhatItDoesNotRecord() {
        val block = newBlock().withTargets()
        val plank = plannedExercise("plank", trackingType = TrackingType.Known.DURATION)

        val swapped =
            PlanBlocks
                .swap(block, plank, "plank-option")
                .apply(program(block))
                .blocks()
                .single()

        assertThat(swapped.exerciseId).isEqualTo("plank")
        assertThat(swapped.sets.map { it.id }).isEqualTo(block.sets.map { it.id })
        assertThat(swapped.sets.map { listOf(it.reps, it.weightKg, it.durationSeconds, it.distanceM) }.distinct())
            .containsExactly(listOf(null, null, null, null))
    }

    @Test
    fun undoingASwapBringsBackTheExerciseAndTheTargets() {
        val before = program(newBlock().withTargets())
        val plank = plannedExercise("plank", trackingType = TrackingType.Known.DURATION)
        val edit = PlanBlocks.swap(before.blocks().single(), plank, "plank-option")

        val restored = edit.inverse(before).apply(edit.apply(before))

        assertThat(restored).isEqualTo(before)
    }

    @Test
    fun removingAndUndoingPutsTheBlockBackInItsPlace() {
        val before = program(newBlock(), newBlock(), newBlock())
        val edit = PlanEdit.DeleteBlock(before.blocks()[1].id)

        val after = edit.apply(before)

        assertThat(after.blocks().size).isEqualTo(2)
        assertThat(edit.inverse(before).apply(after)).isEqualTo(before)
    }

    @Test
    fun blocksAreReorderedAndUndone() {
        val before = program(newBlock(), newBlock())
        val order = before.blocks().map { it.id }.reversed()
        val edit = PlanEdit.Reorder("push", order)

        val after = edit.apply(before)

        assertThat(after.blocks().map { it.id }).isEqualTo(order)
        assertThat(edit.inverse(before).apply(after)).isEqualTo(before)
    }

    @Test
    fun aSessionTakesFortyBlocksAndNoMore() {
        val full = program(*Array(MAX_BLOCKS_PER_SESSION) { newBlock() })

        assertThat(PlanInvariants.allows(full, PlanEdit.InsertBlock("push", newBlock(), 0))).isEqualTo(false)
        assertThat(PlanInvariants.allows(program(), PlanEdit.InsertBlock("push", newBlock(), 0))).isEqualTo(true)
    }

    @Test
    fun aPlannedOptionThatIsGoneFallsBackToTheFirstOne() {
        assertThat(press.effectiveOptionId("cable")).isEqualTo("barbell")
    }
}
