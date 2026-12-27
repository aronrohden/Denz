package dk.rohden.denz.domain.program

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.testing.generatedProgram
import dk.rohden.denz.testing.plannedPhase
import dk.rohden.denz.testing.plannedProgram
import org.junit.Test
import kotlin.random.Random

private const val GENERATED_TREES = 500

class PlanEditTest {
    private val base = plannedPhase("Base", days = 7)
    private val peak = plannedPhase("Peak", length = PhaseLength.Forever)
    private val program = plannedProgram(base, peak)

    private fun names(program: Program) = program.phases.map { it.name }

    private fun lengths(program: Program) = program.phases.map { it.length }

    private fun made(
        edit: PlanEdit,
        before: Program = program,
    ) = PlanInvariants.normalise(before, edit).apply(before)

    private fun randomEdit(
        program: Program,
        random: Random,
    ): PlanEdit {
        val phase = program.phases.random(random)
        return when (random.nextInt(8)) {
            0 -> {
                PlanEdit.SetProgramName("Other")
            }

            1 -> {
                val added = plannedPhase("new", length = PhaseLength.Once)
                PlanEdit.InsertPhase(added, random.nextInt(program.phases.size + 1))
            }

            2 -> {
                var ids = 0
                PlanEdit.InsertPhase(
                    PlanCopier.copy(phase) { "copy${ids++}" },
                    program.phases.indexOf(phase) + 1,
                )
            }

            3 -> {
                PlanEdit.DeletePhase(phase.id)
            }

            4 -> {
                PlanEdit.Reorder(program.id, program.phases.map { it.id }.shuffled(random))
            }

            5 -> {
                PlanEdit.SetPhaseName(phase.id, "Renamed")
            }

            6 -> {
                val lengths = listOf(PhaseLength.Once, PhaseLength.Repeat(4), PhaseLength.Forever)
                PlanEdit.SetPhaseLength(phase.id, lengths.random(random))
            }

            else -> {
                PlanEdit.SetPhaseGap(phase.id, random.nextInt(0, 91))
            }
        }
    }

    @Test
    fun applyingAnEditAndThenItsInverseRestoresTheTree() {
        repeat(GENERATED_TREES) { seed ->
            val random = Random(seed)
            val before = generatedProgram(random)
            val edit = randomEdit(before, random)
            if (!PlanInvariants.allows(before, edit)) return@repeat
            val full = PlanInvariants.normalise(before, edit)
            val after = full.apply(before)

            assertThat(full.inverse(before).apply(after), "seed $seed, $edit").isEqualTo(before)
            assertThat(full.apply(after), "seed $seed, $edit applied twice").isEqualTo(after)
            assertThat(
                after.phases.dropLast(1).none { it.length == PhaseLength.Forever },
                "seed $seed, $edit",
            ).isTrue()
            assertThat(
                after.phases.none { it.length == PhaseLength.Forever && it.gapDays != 0 },
                "seed $seed, $edit",
            ).isTrue()
        }
    }

    @Test
    fun aForeverPhaseThatGetsAPhaseAfterItRunsOnce() {
        val after = made(PlanEdit.InsertPhase(plannedPhase("Build"), 2))

        assertThat(lengths(after)).containsExactly(PhaseLength.Once, PhaseLength.Once, PhaseLength.Once)
    }

    @Test
    fun aForeverPhaseThatIsMovedForwardRunsOnce() {
        val after = made(PlanEdit.Reorder("p", listOf("Peak", "Base")))

        assertThat(names(after)).containsExactly("Peak", "Base")
        assertThat(lengths(after)).containsExactly(PhaseLength.Once, PhaseLength.Once)
    }

    @Test
    fun aPhaseThatStartsToRepeatForeverLosesItsGap() {
        val gapped = plannedProgram(base, plannedPhase("Peak", gapDays = 7))

        val after = made(PlanEdit.SetPhaseLength("Peak", PhaseLength.Forever), gapped)

        assertThat(after.phases.last().gapDays).isEqualTo(0)
    }

    @Test
    fun onlyTheLastPhaseMayBeSetToRepeatForever() {
        assertThat(PlanInvariants.allows(program, PlanEdit.SetPhaseLength("Base", PhaseLength.Forever))).isFalse()
        assertThat(PlanInvariants.allows(program, PlanEdit.SetPhaseLength("Peak", PhaseLength.Forever))).isTrue()
    }

    @Test
    fun aRepeatCountAndAGapStayWithinTheirRanges() {
        listOf(1 to false, 2 to true, 99 to true, 100 to false).forEach { (count, allowed) ->
            val edit = PlanEdit.SetPhaseLength("Base", PhaseLength.Repeat(count))
            assertThat(PlanInvariants.allows(program, edit), "repeat $count").isEqualTo(allowed)
        }
        listOf(-1 to false, 0 to true, 90 to true, 91 to false).forEach { (days, allowed) ->
            assertThat(PlanInvariants.allows(program, PlanEdit.SetPhaseGap("Base", days)), "gap $days")
                .isEqualTo(allowed)
        }
    }

    @Test
    fun aForeverPhaseHasNoGap() {
        assertThat(PlanInvariants.allows(program, PlanEdit.SetPhaseGap("Peak", 7))).isFalse()
    }

    @Test
    fun theLastPhaseCannotBeDeleted() {
        val single = plannedProgram(base)

        assertThat(PlanInvariants.allows(single, PlanEdit.DeletePhase("Base"))).isFalse()
        assertThat(PlanInvariants.allows(program, PlanEdit.DeletePhase("Base"))).isTrue()
    }

    @Test
    fun aProgramHoldsAtMostTwentyPhases() {
        val full = plannedProgram(*(1..MAX_PHASES).map { plannedPhase("$it") }.toTypedArray())

        assertThat(PlanInvariants.allows(full, PlanEdit.InsertPhase(plannedPhase("more"), MAX_PHASES))).isFalse()
    }

    @Test
    fun aCopyHasTheSameContentUnderNewIds() {
        var next = 0

        val copy = PlanCopier.copy(base) { "new${next++}" }

        assertThat(copy.ids().intersect(base.ids())).isEqualTo(emptySet())
        assertThat(copy.ids().size).isEqualTo(base.ids().size)
        var old = 0
        assertThat(PlanCopier.copy(copy) { base.ids().elementAt(old++) }).isEqualTo(base)
    }

    @Test
    fun aCopiedNameSaysSoAndStaysWithinTheLimit() {
        assertThat(PlanCopier.copyName("Base", PLAN_NAME_MAX_CODE_POINTS)).isEqualTo("Base (copy)")
        assertThat(PlanCopier.copyName(null, PLAN_NAME_MAX_CODE_POINTS)).isEqualTo(null)
        val long = "a".repeat(PLAN_NAME_MAX_CODE_POINTS)
        assertThat(PlanCopier.copyName(long, PLAN_NAME_MAX_CODE_POINTS)).isEqualTo("a".repeat(33) + " (copy)")
    }
}
