package dk.rohden.denz.data.program

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.PlanBlocks
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.PlanExercise
import dk.rohden.denz.domain.program.TargetField
import dk.rohden.denz.domain.program.exerciseName
import dk.rohden.denz.domain.program.session
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.NOW
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.MasterDataFixture.Companion.optionId
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.starterBundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Changes to the exercise blocks of a session, and what they protect, read back from storage. */
@RunWith(RobolectricTestRunner::class)
class PlanWriterBlockTest {
    private val data = MasterDataFixture()
    private val chestPress = exerciseId("chest_press")
    private val barbell = optionId("chest_press", "barbell", "total_incl_bar")
    private val dumbbell = optionId("chest_press", "dumbbell", "per_hand")
    private var ids = 0

    @Before
    fun program() {
        data.seed(starterBundle())
        data.insert(programRow("p", "Strength"))
        data.insertPhases(phaseRow("ph", "p"))
        data.insertDays(dayRow("d", "p", "ph"))
        data.insertSessions(sessionRow("push", "p", "d", name = "Push"))
    }

    @After
    fun close() = data.close()

    private fun write(edit: PlanEdit) = runBlocking { data.planWriter.write("p", edit).await() }

    private fun tree() = checkNotNull(runBlocking { data.programRepository.observeTree("p").first() })

    private fun blocks(): List<Block> = checkNotNull(tree().session("push")).blocks

    private fun exercise(id: String): PlanExercise =
        runBlocking(Dispatchers.IO) { data.programRepository.observeExercises().first() }.single { it.id == id }

    private fun add(
        exerciseId: String = chestPress,
        option: String = dumbbell,
    ): Block {
        val block = PlanBlocks.new(exercise(exerciseId), option) { "id${ids++}" }
        assertThat(write(PlanEdit.InsertBlock("push", block, blocks().size))).isTrue()
        return block
    }

    @Test
    fun anAddedBlockIsStoredWithItsOptionAndThreeWorkingSets() {
        add()

        val stored = blocks().single()
        assertThat(stored.optionId).isEqualTo(dumbbell)
        assertThat(stored.exerciseName?.full).isEqualTo("Dumbbell Chest Press")
        assertThat(stored.sets.map { it.kind.code }).containsExactly("working", "working", "working")
    }

    @Test
    fun aRemovedOptionFallsBackWithoutChangingWhatIsStored() {
        add()

        data.update(checkNotNull(data.optionRow(dumbbell)).copy(deletedAt = NOW))

        val stored = blocks().single()
        assertThat(stored.effectiveOptionId).isEqualTo(barbell)
        assertThat(stored.exerciseName?.full).isEqualTo("Barbell Chest Press")
        assertThat(stored.optionId).isEqualTo(dumbbell)
    }

    @Test
    fun targetsAndTheNumberOfSetsAreStoredAndShrunkSetsComeBack() {
        val block = add()
        val all = block.sets.associate { it.id to 8.0 }
        assertThat(write(PlanEdit.SetTargets(block.id, TargetField.REPS, all))).isTrue()
        val before = blocks().single().sets

        assertThat(write(PlanEdit.ResizeWorkingSets(block.id, before.take(1)))).isTrue()
        assertThat(blocks().single().sets.size).isEqualTo(1)
        val added = before + before.last().copy(id = "extra")
        assertThat(write(PlanEdit.ResizeWorkingSets(block.id, added))).isTrue()

        val sets = blocks().single().sets
        assertThat(sets.map { it.id }).isEqualTo(added.map { it.id })
        assertThat(sets.map { it.reps }).containsExactly(8, 8, 8, 8)
    }

    @Test
    fun aTargetOutsideTheRulesIsNotStored() {
        val block = add()

        val stored = write(PlanEdit.SetTargets(block.id, TargetField.REPS, mapOf(block.sets[0].id to 1_001.0)))

        assertThat(stored).isFalse()
        assertThat(blocks().single().sets[0].reps).isNull()
    }

    @Test
    fun aSwapStoresTheExerciseAndOnlyTheTargetsItRecords() {
        val block = add()
        write(PlanEdit.SetTargets(block.id, TargetField.WEIGHT, block.sets.associate { it.id to 60.0 }))
        val other = exercise(exerciseId("plank"))

        assertThat(write(PlanBlocks.swap(blocks().single(), other, other.options.first().id))).isTrue()

        val stored = blocks().single()
        assertThat(stored.exerciseId).isEqualTo(other.id)
        assertThat(stored.sets.size).isEqualTo(3)
        assertThat(stored.sets.map { it.weightKg }.distinct()).containsExactly(null)
    }

    @Test
    fun blocksAreRemovedRestoredDuplicatedAndReordered() {
        val first = add()
        val second = add(option = barbell)
        val removal = PlanEdit.DeleteBlock(first.id)
        val undo = removal.inverse(tree())

        assertThat(write(removal)).isTrue()
        assertThat(blocks().map { it.id }).containsExactly(second.id)
        assertThat(write(undo)).isTrue()
        assertThat(blocks().map { it.id }).containsExactly(first.id, second.id)
        assertThat(blocks().first().sets.map { it.id }).isEqualTo(first.sets.map { it.id })

        assertThat(write(PlanEdit.Reorder("push", listOf(second.id, first.id)))).isTrue()
        assertThat(blocks().map { it.id }).containsExactly(second.id, first.id)
    }

    @Test
    fun aPlannedExerciseCannotBeDeletedUntilItsLastBlockIsGone() {
        data.addChestExercise("landmine", "Landmine Press")
        val block = add("landmine", "landmine-option")

        fun referenced() =
            runBlocking(Dispatchers.IO) { data.exerciseRepository.observeReferences("landmine").first() }.exercise

        assertThat(referenced()).isTrue()
        assertThat(runBlocking { data.exerciseRepository.delete("landmine") }).isNull()
        assertThat(checkNotNull(data.exerciseRow("landmine")).deletedAt).isNull()

        assertThat(write(PlanEdit.DeleteBlock(block.id))).isTrue()

        assertThat(referenced()).isFalse()
        assertThat(runBlocking { data.exerciseRepository.delete("landmine") }).isNotNull()
    }

    @Test
    fun cataloguePlansProtectAndDeletedProgramsDoNot() {
        data.addChestExercise("landmine", "Landmine Press")
        data.insert(programRow("c", "Catalogue").copy(defaultKey = "program.demo"))
        data.insertBlocks(blockRow("cb", "c", "any", "landmine"))
        val check = ProgramExerciseReferenceCheck(data.database)

        fun referenced() = runBlocking(Dispatchers.IO) { check.observeExerciseReferenced("landmine").first() }

        assertThat(referenced()).isTrue()

        data.update(checkNotNull(data.programRow("c")).copy(deletedAt = NOW))

        assertThat(referenced()).isFalse()
    }
}
