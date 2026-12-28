package dk.rohden.denz.domain.program

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.containsOnly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.testing.plannedExercise
import dk.rohden.denz.testing.plannedPhase
import dk.rohden.denz.testing.plannedProgram
import org.junit.Test

/** What the sets of a block can plan, and the edits of the block editor. */
class BlockSetRulesTest {
    private var ids = 0

    private fun block(
        trackingType: TrackingType = TrackingType.Known.REPS_WEIGHT,
        convention: WeightConvention = WeightConvention.Known.TOTAL_INCL_BAR,
    ) = PlanBlocks.new(
        plannedExercise("e", trackingType = trackingType, convention = convention),
        "e-option",
    ) { "set${ids++}" }

    private fun program(block: Block): Program {
        val phase = plannedPhase("p")
        val day = phase.days.single()
        val session = day.sessions.single().copy(blocks = listOf(block))
        return plannedProgram(phase.copy(days = listOf(day.copy(sessions = listOf(session)))))
    }

    private fun Program.onlyBlock() =
        phases
            .single()
            .days
            .single()
            .sessions
            .single()
            .blocks
            .single()

    @Test
    fun theTargetsFollowTheTrackingType() {
        val expected =
            mapOf(
                TrackingType.Known.REPS_WEIGHT to listOf(TargetField.REPS, TargetField.WEIGHT),
                TrackingType.Known.REPS to listOf(TargetField.REPS),
                TrackingType.Known.DURATION to listOf(TargetField.DURATION),
                TrackingType.Known.DISTANCE to listOf(TargetField.DISTANCE),
                TrackingType.Known.DISTANCE_DURATION to listOf(TargetField.DISTANCE, TargetField.DURATION),
                TrackingType.Known.WEIGHT_DISTANCE to listOf(TargetField.WEIGHT, TargetField.DISTANCE),
            )

        expected.forEach { (type, fields) -> assertThat(block(type).targetFields()).isEqualTo(fields) }
        assertThat(block(TrackingType.Unknown("new")).targetFields()).isEmpty()
        assertThat(block(convention = WeightConvention.Known.BODYWEIGHT).targetFields())
            .containsOnly(TargetField.REPS)
    }

    @Test
    fun aWarmupIsKeptBeforeTheWorkingSetsAndUndoTakesItAway() {
        val block = block()
        val before = program(block)
        val warmup = block.sets.first().copy(id = "w", kind = SetKind.Known.WARMUP)
        val edit = PlanEdit.ResizeSets(block.id, listOf(warmup), SetKind.Known.WARMUP)

        val after = edit.apply(before)

        assertThat(after.onlyBlock().sets.map { it.kind.code })
            .containsExactly("warmup", "working", "working", "working")
        assertThat(edit.inverse(before).apply(after)).isEqualTo(before)
    }

    @Test
    fun theLastWorkingSetCannotBeRemovedAndAWarmupAlwaysCan() {
        val block = block()
        val warmup = block.sets.first().copy(id = "w", kind = SetKind.Known.WARMUP)
        val one = block.copy(sets = listOf(warmup, block.sets.first()))

        assertThat(canRemoveSet(one, one.sets[1])).isFalse()
        assertThat(canRemoveSet(one, warmup)).isTrue()
        assertThat(PlanInvariants.allows(program(one), PlanEdit.ResizeSets(one.id, emptyList()))).isFalse()
        assertThat(
            PlanInvariants.allows(program(one), PlanEdit.ResizeSets(one.id, emptyList(), SetKind.Known.WARMUP)),
        ).isTrue()
    }

    @Test
    fun aBlockHasAtMostFiftySetsOfBothKindsTogether() {
        val block = block()
        val set = block.sets.first()
        val warmups = List(47) { set.copy(id = "w$it", kind = SetKind.Known.WARMUP) }
        val full = block.copy(sets = warmups + block.sets)

        assertThat(canAddSet(full)).isFalse()
        val more = warmups + set.copy(id = "w47", kind = SetKind.Known.WARMUP)
        assertThat(
            PlanInvariants.allows(program(full), PlanEdit.ResizeSets(full.id, more, SetKind.Known.WARMUP)),
        ).isFalse()
        val working = block.sets + set.copy(id = "x")
        assertThat(PlanInvariants.allows(program(full), PlanEdit.ResizeSets(full.id, working))).isFalse()
    }

    @Test
    fun aCooldownOverrideIsTakenBackToTheExercisesCooldown() {
        val block = block()
        val id = block.sets.last().id
        val before = program(block)
        val override = PlanEdit.SetTargets(block.id, TargetField.COOLDOWN, mapOf(id to 180.0))

        val after = override.apply(before)

        assertThat(
            after
                .onlyBlock()
                .sets
                .last()
                .effectiveCooldownSeconds,
        ).isEqualTo(180.0)
        val followed = PlanEdit.SetTargets(block.id, TargetField.COOLDOWN, mapOf(id to null)).apply(after)
        assertThat(
            followed
                .onlyBlock()
                .sets
                .last()
                .cooldownSeconds,
        ).isNull()
        assertThat(
            followed
                .onlyBlock()
                .sets
                .last()
                .effectiveCooldownSeconds,
        ).isEqualTo(90.0)
        assertThat(override.inverse(before).apply(after)).isEqualTo(before)
    }

    @Test
    fun valuesOutsideTheRulesAreNotAccepted() {
        assertThat(TargetField.REPS.accepts(1_001.0)).isFalse()
        assertThat(TargetField.WEIGHT.accepts(1_000.1)).isFalse()
        assertThat(TargetField.DISTANCE.accepts(0.0)).isFalse()
        assertThat(TargetField.DURATION.accepts(0.5)).isFalse()
        assertThat(TargetField.COOLDOWN.accepts(601.0)).isFalse()
        assertThat(TargetField.COOLDOWN.accepts(7.0)).isFalse()
        assertThat(TargetField.entries.all { it.accepts(null) }).isTrue()
    }

    @Test
    fun theModeAndNotesAreTakenBackByTheirInverses() {
        val block = block()
        val before = program(block)

        listOf(PlanEdit.SetCustomised(block.id, true), PlanEdit.SetNotes(block.id, "Slow\nDeep")).forEach {
            val after = it.apply(before)
            assertThat(it.inverse(before).apply(after)).isEqualTo(before)
        }
    }

    @Test
    fun theRequiredEquipmentIsThatOfEveryBlocksEffectiveOption() {
        val exercise = plannedExercise("e", options = listOf("a", "b"))
        val named = exercise.copy(options = exercise.options.map { it.copy(equipmentId = it.id, equipment = it.id) })
        val block = PlanBlocks.new(named, "b") { "set${ids++}" }

        assertThat(RequiredEquipment.of(program(block))).isEqualTo(mapOf("b" to "b"))
        assertThat(RequiredEquipment.of(program(block.copy(effectiveOptionId = "gone")))).isEqualTo(emptyMap())
    }
}
