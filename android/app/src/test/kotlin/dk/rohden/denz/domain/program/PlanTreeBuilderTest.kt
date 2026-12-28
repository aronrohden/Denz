package dk.rohden.denz.domain.program

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.testing.plannedExercise
import org.junit.Test
import kotlin.random.Random

class PlanTreeBuilderTest {
    private val program = ProgramRow("program", "Split", "draft", null, null)

    private fun phase(
        id: String,
        position: Int,
        name: String? = null,
    ) = PhaseRow(id, position, name, "once", null, 0)

    private fun session(
        id: String,
        dayId: String,
        position: Int = 0,
        name: String? = null,
    ) = SessionRow(id, dayId, position, name, null)

    private fun block(
        id: String,
        sessionId: String = "session",
        position: Int = 0,
        optionId: String? = null,
    ) = BlockRow(id, sessionId, position, "exercise", optionId, null, false)

    private fun set(
        id: String,
        position: Int,
        kind: String = "working",
        cooldown: Double? = null,
    ) = SetRow(id, "block", position, kind, 5, null, null, null, cooldown)

    private fun oneBlock(
        sets: List<SetRow> = emptyList(),
        optionId: String? = null,
        exercises: List<PlanExercise> = listOf(plannedExercise("exercise", options = listOf("first", "second"))),
    ) = checkNotNull(
        PlanTreeBuilder.build(
            PlanRows(
                program = program,
                phases = listOf(phase("phase", 0)),
                days = listOf(DayRow("day", "phase", 0, false)),
                sessions = listOf(session("session", "day")),
                blocks = listOf(block("block", optionId = optionId)),
                sets = sets,
                exercises = exercises,
            ),
        ),
    ).phases.single().days.single().sessions.single().blocks.single()

    @Test
    fun phasesDaysAndSessionsAreShownInTheirOrder() {
        val tree =
            PlanTreeBuilder.build(
                PlanRows(
                    program = program,
                    phases = listOf(phase("peak", 1, "Peak"), phase("base", 0, "Base")),
                    days =
                        listOf(
                            DayRow("three", "base", 2, false),
                            DayRow("one", "base", 0, false),
                            DayRow("two", "base", 1, true),
                        ),
                    sessions = listOf(session("pull", "three", name = "Pull"), session("push", "one", name = "Push")),
                ),
            )

        val phases = checkNotNull(tree).phases
        assertThat(phases.map { it.name }).containsExactly("Base", "Peak")
        val days = phases.first().days
        assertThat(days.map { it.rest }).containsExactly(false, true, false)
        assertThat(days.map { day -> day.sessions.map { it.name } })
            .containsExactly(listOf("Push"), emptyList<String>(), listOf("Pull"))
    }

    @Test
    fun theOrderDoesNotDependOnTheOrderOfTheRows() {
        repeat(50) { seed ->
            val random = Random(seed)
            val phases = List(random.nextInt(1, 5)) { phase("p$it", random.nextInt(0, 3)) }
            val days =
                List(random.nextInt(0, 12)) {
                    DayRow("d$it", phases.random(random).id, random.nextInt(0, 4), false)
                }
            val rows = PlanRows(program = program, phases = phases, days = days)
            val shuffled =
                PlanRows(program = program, phases = phases.shuffled(random), days = days.shuffled(random))

            val tree = checkNotNull(PlanTreeBuilder.build(rows))

            assertThat(PlanTreeBuilder.build(shuffled), "seed $seed").isEqualTo(tree)
            val expected = phases.sortedWith(compareBy({ it.position }, { it.id }))
            assertThat(tree.phases.map { it.id }, "seed $seed").isEqualTo(expected.map { it.id })
            tree.phases.forEach { phase ->
                assertThat(phase.days.map { it.id }, "seed $seed").isEqualTo(
                    days
                        .filter { it.phaseId == phase.id }
                        .sortedWith(compareBy({ it.position }, { it.id }))
                        .map { it.id },
                )
            }
        }
    }

    @Test
    fun warmUpsComeFirst() {
        val block = oneBlock(sets = listOf(set("a", 0), set("c", 2, "warmup"), set("b", 1, "warmup")))

        assertThat(block.sets.map { it.id }).containsExactly("b", "c", "a")
    }

    @Test
    fun aRowWithoutItsParentIsLeftOut() {
        val tree =
            PlanTreeBuilder.build(
                PlanRows(
                    program = program,
                    phases = listOf(phase("phase", 0)),
                    days = listOf(DayRow("day", "gone", 0, false)),
                    sessions = listOf(session("session", "day")),
                ),
            )

        assertThat(checkNotNull(tree).phases.single().days).isEmpty()
    }

    @Test
    fun withoutAProgramThereIsNoTree() {
        assertThat(PlanTreeBuilder.build(PlanRows(program = null, phases = listOf(phase("phase", 0))))).isNull()
    }

    @Test
    fun aBlockOfAMissingExerciseIsKept() {
        val block = oneBlock(sets = listOf(set("a", 0)), optionId = "second", exercises = emptyList())

        assertThat(block.exercise).isNull()
        assertThat(block.effectiveOptionId).isNull()
        assertThat(block.sets.single().effectiveCooldownSeconds).isNull()
    }

    @Test
    fun theStoredOptionIsUsedWhileItIsThereAndTheFirstOneOtherwise() {
        assertThat(oneBlock(optionId = "second").effectiveOptionId).isEqualTo("second")
        assertThat(oneBlock(optionId = "gone").effectiveOptionId).isEqualTo("first")
        assertThat(oneBlock(optionId = null).effectiveOptionId).isEqualTo("first")
        assertThat(oneBlock(optionId = "gone").optionId).isEqualTo("gone")
    }

    @Test
    fun aSetWithoutItsOwnCooldownFollowsTheExercise() {
        val block = oneBlock(sets = listOf(set("own", 0, cooldown = 30.0), set("follows", 1)))

        assertThat(block.sets.map { it.effectiveCooldownSeconds }).containsExactly(30.0, 90.0)
    }

    @Test
    fun valuesOfAnotherVersionAreKept() {
        val tree =
            PlanTreeBuilder.build(
                PlanRows(
                    program = program.copy(lifecycle = "paused"),
                    phases = listOf(PhaseRow("phase", 0, null, "weekly", null, 0)),
                ),
            )

        assertThat(checkNotNull(tree).lifecycle).isEqualTo(Lifecycle.Unknown("paused"))
        assertThat(tree.phases.single().length).isEqualTo(PhaseLength.Unknown("weekly"))
        assertThat(oneBlock(sets = listOf(set("a", 0, "drop"))).sets.single().kind)
            .isEqualTo(SetKind.Unknown("drop"))
    }
}
