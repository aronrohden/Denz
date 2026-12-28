package dk.rohden.denz.data.program

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.program.TargetField
import dk.rohden.denz.domain.program.exerciseName
import dk.rohden.denz.domain.program.session
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.MasterDataFixture.Companion.optionId
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.setRow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Changes to the sets and notes of a block, read back from storage. */
@RunWith(RobolectricTestRunner::class)
class PlanWriterSetTest {
    private val data = MasterDataFixture()
    private val chestPress = exerciseId("chest_press")
    private val barbell = optionId("chest_press", "barbell", "total_incl_bar")
    private val dumbbell = optionId("chest_press", "dumbbell", "per_hand")

    @Before
    fun program() {
        data.seed()
        data.insert(programRow("p", "Strength"))
        data.insertPhases(phaseRow("ph", "p"))
        data.insertDays(dayRow("d", "p", "ph"))
        data.insertSessions(sessionRow("push", "p", "d", name = "Push"))
        data.insertBlocks(blockRow("b", "p", "push", chestPress).copy(optionId = barbell))
        data.insertSets(*Array(3) { setRow("s$it", "p", "b", it) })
    }

    @After
    fun close() = data.close()

    private fun write(edit: PlanEdit) = runBlocking { data.planWriter.write("p", edit).await() }

    private fun block(): Block =
        checkNotNull(runBlocking { data.programRepository.observeTree("p").first() }?.session("push")).blocks.single()

    private fun cooldowns() = block().sets.map { it.effectiveCooldownSeconds }

    private fun cooldown(
        id: String,
        seconds: Double?,
    ) = assertThat(write(PlanEdit.SetTargets("b", TargetField.COOLDOWN, mapOf(id to seconds)))).isTrue()

    private fun exerciseCooldown(seconds: Int) =
        data.update(checkNotNull(data.exerciseRow(chestPress)).copy(cooldownSeconds = seconds.toDouble()))

    @Test
    fun aWarmupIsStoredAndShownBeforeTheWorkingSetsAndMarked() {
        val warmup = block().sets.first().copy(id = "w", kind = SetKind.Known.WARMUP, reps = 10, weightKg = 40.0)

        assertThat(write(PlanEdit.ResizeSets("b", listOf(warmup), SetKind.Known.WARMUP))).isTrue()

        val sets = block().sets
        assertThat(sets.map { it.kind.code }).containsExactly("warmup", "working", "working", "working")
        assertThat(sets.first().reps).isEqualTo(10)
        assertThat(sets.first().weightKg).isEqualTo(40.0)
    }

    @Test
    fun aRemovedSetComesBackAtItsPlace() {
        val before = block()
        val remove = PlanEdit.ResizeSets("b", before.sets.filter { it.id != "s1" })

        assertThat(write(remove)).isTrue()
        assertThat(block().sets.map { it.id }).containsExactly("s0", "s2")
        assertThat(write(PlanEdit.ResizeSets("b", before.sets))).isTrue()

        assertThat(block().sets.map { it.id }).containsExactly("s0", "s1", "s2")
    }

    @Test
    fun theLastWorkingSetAndAFiftyFirstSetAreRefused() {
        val set = block().sets.first()
        val warmups = List(48) { set.copy(id = "w$it", kind = SetKind.Known.WARMUP) }

        assertThat(write(PlanEdit.ResizeSets("b", emptyList()))).isFalse()
        assertThat(write(PlanEdit.ResizeSets("b", warmups, SetKind.Known.WARMUP))).isFalse()

        assertThat(block().sets.map { it.id }).containsExactly("s0", "s1", "s2")
    }

    @Test
    fun anOverriddenCooldownStaysWhenTheExercisesCooldownChanges() {
        assertThat(cooldowns()).containsExactly(90.0, 90.0, 90.0)

        cooldown("s2", 180.0)
        assertThat(cooldowns()).containsExactly(90.0, 90.0, 180.0)

        exerciseCooldown(120)
        assertThat(cooldowns()).containsExactly(120.0, 120.0, 180.0)

        cooldown("s2", null)
        assertThat(block().sets.last().cooldownSeconds).isNull()
        assertThat(cooldowns()).containsExactly(120.0, 120.0, 120.0)
    }

    @Test
    fun anotherEquipmentOptionKeepsTheTargetsAndChangesNameAndConvention() {
        val before = block()

        val edit = PlanEdit.SwapExercise("b", chestPress, before.exercise, dumbbell, before.sets)
        assertThat(write(edit)).isTrue()

        val stored = block()
        assertThat(stored.optionId).isEqualTo(dumbbell)
        assertThat(stored.exerciseName?.full).isEqualTo("Dumbbell Chest Press")
        assertThat(stored.sets.map { it.weightKg }).containsExactly(60.0, 60.0, 60.0)
        assertThat(stored.sets.map { it.reps }).containsExactly(8, 8, 8)
    }

    @Test
    fun timeAndDistanceTargetsAndNotesAreStored() {
        val ids = block().sets.map { it.id }

        assertThat(write(PlanEdit.SetTargets("b", TargetField.DISTANCE, ids.associateWith { 5_000.0 }))).isTrue()
        assertThat(write(PlanEdit.SetTargets("b", TargetField.DURATION, ids.associateWith { 1_500.0 }))).isTrue()
        assertThat(write(PlanEdit.SetNotes("b", "Slow\nhttps://example.com"))).isTrue()
        assertThat(write(PlanEdit.SetCustomised("b", true))).isTrue()

        val stored = block()
        assertThat(stored.sets.map { it.distanceM }).containsExactly(5_000.0, 5_000.0, 5_000.0)
        assertThat(stored.sets.map { it.durationSeconds }).containsExactly(1_500.0, 1_500.0, 1_500.0)
        assertThat(stored.notes).isEqualTo("Slow\nhttps://example.com")
        assertThat(stored.customised).isTrue()
    }

    @Test
    fun notesAndTargetsOutsideTheRulesAreNotStored() {
        assertThat(write(PlanEdit.SetNotes("b", "a".repeat(1_001)))).isFalse()
        assertThat(write(PlanEdit.SetNotes("b", "a\u0007"))).isFalse()
        assertThat(write(PlanEdit.SetTargets("b", TargetField.DISTANCE, mapOf("s0" to 0.0)))).isFalse()
        assertThat(write(PlanEdit.SetTargets("b", TargetField.COOLDOWN, mapOf("s0" to 602.0)))).isFalse()

        val stored = block()
        assertThat(stored.notes).isNull()
        assertThat(stored.sets.first().distanceM).isNull()
        assertThat(stored.sets.first().cooldownSeconds).isNull()
    }
}
