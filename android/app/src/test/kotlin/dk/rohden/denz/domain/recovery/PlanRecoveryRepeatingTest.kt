package dk.rohden.denz.domain.recovery

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.Day
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.Phase
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.PlanExercise
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.Session
import org.junit.Test
import kotlin.random.Random

private const val CHEST = "chest"
private const val TRICEPS = "triceps"
private const val QUADS = "quads"
private const val MINUTES_PER_DAY = 24 * 60
private const val PROPERTY_HISTORIES = 500

class PlanRecoveryRepeatingTest {
    private val chest = RecoveryMuscle(CHEST, "Chest", 48)
    private val triceps = RecoveryMuscle(TRICEPS, "Triceps", 48)
    private val quads = RecoveryMuscle(QUADS, "Quads", 24)

    @Test
    fun repeatingPhaseWrapsFromDaySevenBackToDayOne() {
        val phase =
            Phase(
                "phase",
                null,
                PhaseLength.Repeat(4),
                0,
                List(7) { dayAt ->
                    when (dayAt) {
                        0 -> day("day-1", session("day-1-session"))
                        6 -> day("day-7", session("day-7-session"))
                        else -> day("day-${dayAt + 1}")
                    }
                },
            )
        val report =
            PlanRecoveryChecker.check(
                program(phase),
                inputs(
                    muscles = listOf(quads.copy(recoveryHours = 48)),
                    tags = mapOf("press" to listOf(QUADS)),
                ),
            )

        val conflict = report.conflicts.single()
        assertThat(conflict.key.kind).isEqualTo(ConflictKind.WRAP_AROUND)
        assertThat(conflict.earlierSessionId).isEqualTo("day-7-session")
        assertThat(conflict.laterSessionId).isEqualTo("day-1-session")
        assertThat(conflict.elapsedMinutes to conflict.requiredMinutes).isEqualTo(24 * 60 to 48 * 60)
    }

    @Test
    fun oncePhaseDoesNotWrapFromItsLastDayToDayOne() {
        val phase =
            Phase(
                "phase",
                null,
                PhaseLength.Once,
                0,
                List(7) { dayAt ->
                    when (dayAt) {
                        0 -> day("day-1", session("day-1-session"))
                        6 -> day("day-7", session("day-7-session"))
                        else -> day("day-${dayAt + 1}")
                    }
                },
            )

        val report =
            PlanRecoveryChecker.check(
                program(phase),
                inputs(
                    muscles = listOf(quads.copy(recoveryHours = 48)),
                    tags = mapOf("press" to listOf(QUADS)),
                ),
            )

        assertThat(report.conflicts).isEmpty()
    }

    @Test
    fun aSingleOccurrenceInARepeatingPhaseWrapsToTheSameSession() {
        val report =
            PlanRecoveryChecker.check(
                program(Phase("phase", null, PhaseLength.Repeat(4), 0, listOf(day("day-1", session("only-session"))))),
                inputs(),
            )

        val conflict = report.conflicts.single()
        assertThat(conflict.key.kind).isEqualTo(ConflictKind.WRAP_AROUND)
        assertThat(conflict.earlierSessionId).isEqualTo("only-session")
        assertThat(conflict.laterSessionId).isEqualTo("only-session")
        assertThat(conflict.elapsedMinutes to conflict.requiredMinutes).isEqualTo(24 * 60 to 48 * 60)
    }

    @Test
    fun oneDayForeverPhaseWrapsAUniqueMuscleOccurrence() {
        val report =
            PlanRecoveryChecker.check(
                program(Phase("phase", null, PhaseLength.Forever, 0, listOf(day("day-1", session("chest-session"))))),
                inputs(),
            )

        val conflict = report.conflicts.single()
        assertThat(conflict.key.kind).isEqualTo(ConflictKind.WRAP_AROUND)
        assertThat(conflict.earlierSessionId).isEqualTo("chest-session")
        assertThat(conflict.laterSessionId).isEqualTo("chest-session")
        assertThat(conflict.elapsedMinutes to conflict.requiredMinutes).isEqualTo(24 * 60 to 48 * 60)
    }

    @Test
    fun firstDayOfNextPhaseChecksAgainstLastDayOfPreviousPhase() {
        val report =
            PlanRecoveryChecker.check(
                program(
                    Phase("base", null, PhaseLength.Once, 0, listOf(day("base-day", session("base-session")))),
                    Phase("peak", null, PhaseLength.Once, 0, listOf(day("peak-day", session("peak-session")))),
                ),
                inputs(),
            )

        val conflict = report.conflicts.single()
        assertThat(conflict.key.kind).isEqualTo(ConflictKind.TRANSITION)
        assertThat(conflict.earlierSessionId).isEqualTo("base-session")
        assertThat(conflict.laterSessionId).isEqualTo("peak-session")
        assertThat(conflict.elapsedMinutes to conflict.requiredMinutes).isEqualTo(24 * 60 to 48 * 60)
    }

    @Test
    fun transitionUsesTheLastRepetitionOfThePreviousPhase() {
        val report =
            PlanRecoveryChecker.check(
                program(
                    Phase("base", null, PhaseLength.Repeat(4), 0, listOf(day("base-day", session("base-session")))),
                    Phase("peak", null, PhaseLength.Once, 0, listOf(day("peak-day", session("peak-session")))),
                ),
                inputs(),
            )

        val conflict = report.conflicts.single { it.key.kind == ConflictKind.TRANSITION }
        assertThat(conflict.earlierSessionId).isEqualTo("base-session")
        assertThat(conflict.laterSessionId).isEqualTo("peak-session")
        assertThat(conflict.elapsedMinutes to conflict.requiredMinutes).isEqualTo(24 * 60 to 48 * 60)
    }

    @Test
    fun phaseGapDaysCountTowardRecoveryBeforeTheNextPhase() {
        val report =
            PlanRecoveryChecker.check(
                program(
                    Phase("base", null, PhaseLength.Once, 2, listOf(day("base-day", session("base-session")))),
                    Phase("peak", null, PhaseLength.Once, 0, listOf(day("peak-day", session("peak-session")))),
                ),
                inputs(),
            )

        assertThat(report.conflicts).isEmpty()
    }

    @Test
    fun phasesWithoutTheMuscleDoNotReplaceTheLastSeenOccurrence() {
        val longRecoveryInputs = inputs(muscles = listOf(chest.copy(recoveryHours = 168)))
        val report =
            PlanRecoveryChecker.check(
                program(
                    Phase("base", null, PhaseLength.Once, 0, listOf(day("base-day", session("base-session")))),
                    Phase("deload", null, PhaseLength.Once, 0, List(3) { day("deload-day-$it") }),
                    Phase("peak", null, PhaseLength.Once, 0, listOf(day("peak-day", session("peak-session")))),
                ),
                longRecoveryInputs,
            )

        val conflict = report.conflicts.single()
        assertThat(conflict.key.kind).isEqualTo(ConflictKind.TRANSITION)
        assertThat(conflict.earlierSessionId).isEqualTo("base-session")
        assertThat(conflict.laterSessionId).isEqualTo("peak-session")
        assertThat(conflict.elapsedMinutes to conflict.requiredMinutes).isEqualTo(96 * 60 to 168 * 60)
    }

    @Test
    fun unknownPhaseLengthRunsOnceAndDoesNotWrap() {
        val phase =
            Phase(
                "phase",
                null,
                PhaseLength.Unknown("future"),
                0,
                List(7) { dayAt ->
                    when (dayAt) {
                        0 -> day("day-1", session("day-1-session"))
                        6 -> day("day-7", session("day-7-session"))
                        else -> day("day-${dayAt + 1}")
                    }
                },
            )
        val compiled = SequenceCompiler.compile(program(phase), inputs()).single()

        assertThat(compiled.repetitions).isEqualTo(1)
        assertThat(compiled.forever).isEqualTo(false)
        assertThat(PlanRecoveryChecker.check(program(phase), inputs()).conflicts).isEmpty()
    }

    @Test
    fun invalidRepeatCountsAndGapsAreSanitized() {
        val tooFew =
            SequenceCompiler
                .compile(
                    program(Phase("phase", null, PhaseLength.Repeat(1), -10, listOf(day("day", session("session"))))),
                    inputs(),
                ).single()
        val tooMany =
            SequenceCompiler
                .compile(
                    program(Phase("phase", null, PhaseLength.Repeat(100), 100, listOf(day("day", session("session"))))),
                    inputs(),
                ).single()
        val missingCount =
            SequenceCompiler
                .compile(
                    program(Phase("phase", null, PhaseLength.Repeat(null), 0, listOf(day("day", session("session"))))),
                    inputs(),
                ).single()

        assertThat(tooFew.repetitions).isEqualTo(2)
        assertThat(tooFew.gapDays).isEqualTo(0)
        assertThat(tooMany.repetitions).isEqualTo(99)
        assertThat(tooMany.gapDays).isEqualTo(90)
        assertThat(missingCount.repetitions).isEqualTo(2)
    }

    @Test
    fun memoRebuildsWhenLengthRepeatCountOrGapChanges() {
        val original =
            program(
                Phase("base", null, PhaseLength.Once, 0, listOf(day("base-day", session("base-session")))),
                Phase("peak", null, PhaseLength.Once, 0, listOf(day("peak-day", session("peak-session")))),
            )
        val recoveryInputs = inputs()
        val memo = RecoveryMemo()
        val initial = memo.check(original, recoveryInputs)
        assertThat(
            initial.conflicts
                .single()
                .key.kind,
        ).isEqualTo(ConflictKind.TRANSITION)
        assertThat(memo.phaseBuildCount).isEqualTo(2)

        val repeating = original.withPhase(0) { copy(length = PhaseLength.Repeat(2)) }
        val repeatingReport = memo.check(repeating, recoveryInputs)
        assertThat(repeatingReport).isEqualTo(PlanRecoveryChecker.check(repeating, recoveryInputs))
        assertThat(repeatingReport.conflicts.map { it.key.kind })
            .containsExactly(ConflictKind.WRAP_AROUND, ConflictKind.TRANSITION)
        assertThat(memo.phaseBuildCount).isEqualTo(3)

        val differentRepeatCount = repeating.withPhase(0) { copy(length = PhaseLength.Repeat(4)) }
        assertThat(memo.check(differentRepeatCount, recoveryInputs))
            .isEqualTo(PlanRecoveryChecker.check(differentRepeatCount, recoveryInputs))
        assertThat(memo.phaseBuildCount).isEqualTo(4)

        val gap = differentRepeatCount.withPhase(0) { copy(gapDays = 2) }
        val gapReport = memo.check(gap, recoveryInputs)
        assertThat(gapReport).isEqualTo(PlanRecoveryChecker.check(gap, recoveryInputs))
        assertThat(gapReport.conflicts.filter { it.key.kind == ConflictKind.TRANSITION }).isEmpty()
        assertThat(memo.phaseBuildCount).isEqualTo(5)
    }

    @Test
    fun memoizedResultsMatchColdEvaluationAfterLengthRepeatCountAndGapEdits() {
        repeat(PROPERTY_HISTORIES) { seed ->
            val random = Random(seed)
            val inputs = propertyInputs(random, version = seed.toLong())
            val memo = RecoveryMemo()
            val initial = randomProgram(random, seed).withPhase(0) { copy(length = PhaseLength.Once, gapDays = 0) }
            assertThat(memo.check(initial, inputs), "seed $seed initial")
                .isEqualTo(PlanRecoveryChecker.check(initial, inputs))

            val repeating = initial.withPhase(0) { copy(length = PhaseLength.Repeat(2)) }
            assertThat(memo.check(repeating, inputs), "seed $seed length edit")
                .isEqualTo(PlanRecoveryChecker.check(repeating, inputs))

            val repeatCountChanged = repeating.withPhase(0) { copy(length = PhaseLength.Repeat(3)) }
            assertThat(memo.check(repeatCountChanged, inputs), "seed $seed repeat-count edit")
                .isEqualTo(PlanRecoveryChecker.check(repeatCountChanged, inputs))

            val gapChanged = repeatCountChanged.withPhase(0) { copy(gapDays = 2) }
            assertThat(memo.check(gapChanged, inputs), "seed $seed gap edit")
                .isEqualTo(PlanRecoveryChecker.check(gapChanged, inputs))
        }
    }

    @Test
    fun repeatingPhaseChecksMatchASeededBruteForceUnrolling() {
        repeat(PROPERTY_HISTORIES) { seed ->
            val random = Random(seed + PROPERTY_HISTORIES)
            val inputs = propertyInputs(random, version = seed.toLong())
            val program = randomProgram(random, seed)
            val expected = bruteForceUnrolled(program, inputs)
            val actual = PlanRecoveryChecker.check(program, inputs).conflicts

            assertThat(actual.toSet(), "seed $seed conflicts").isEqualTo(expected)
            assertThat(actual.size, "seed $seed conflict count").isEqualTo(expected.size)
        }
    }

    private fun inputs(
        muscles: List<RecoveryMuscle> = listOf(chest),
        tags: Map<String, List<String?>> = mapOf("press" to listOf(CHEST)),
        version: Long = 0,
    ) = RecoveryInputs.create(muscles, tags, version = version)

    private fun program(vararg phases: Phase) =
        Program("program", "Strength", Lifecycle.Known.DRAFT, null, null, phases.toList())

    private fun Program.withPhase(
        index: Int,
        transform: Phase.() -> Phase,
    ) = copy(phases = phases.mapIndexed { phaseAt, phase -> if (phaseAt == index) phase.transform() else phase })

    private fun session(
        id: String,
        exerciseId: String = "press",
        time: Int? = null,
        resolved: Boolean = true,
        blocks: Int = 1,
    ) = Session(
        id = id,
        name = id,
        timeOfDayMinutes = time,
        blocks = List(blocks) { at -> block("$id-b$at", exerciseId, resolved) },
    )

    private fun block(
        id: String,
        exerciseId: String,
        resolved: Boolean = true,
    ) = Block(
        id = id,
        exerciseId = exerciseId,
        exercise = if (resolved) exercise(exerciseId) else null,
        optionId = null,
        effectiveOptionId = null,
        notes = null,
        customised = false,
        sets = emptyList(),
    )

    private fun exercise(id: String) =
        PlanExercise(
            id = id,
            cooldownSeconds = 0.0,
            options = emptyList(),
            trackingType = TrackingType.Known.REPS_WEIGHT,
            name = ExerciseName("", id, id),
        )

    private fun day(
        id: String,
        vararg sessions: Session,
        rest: Boolean = sessions.isEmpty(),
    ) = Day(id, rest, sessions.toList())

    private fun propertyInputs(
        random: Random,
        version: Long,
    ): RecoveryInputs {
        val muscles = listOf(chest, triceps, quads)
        val exercises =
            (0..3).associate { index ->
                "exercise-$index" to List(random.nextInt(0, 4)) { muscles.random(random).id }
            }
        return RecoveryInputs.create(muscles, exercises, version = version)
    }

    private fun randomProgram(
        random: Random,
        seed: Int,
    ): Program {
        val phaseCount = random.nextInt(1, 4)
        val phases =
            List(phaseCount) { phaseIndex ->
                val days =
                    List(random.nextInt(1, 6)) { dayIndex ->
                        val sessions =
                            List(random.nextInt(0, 3)) { sessionIndex ->
                                val sessionId = "$seed-$phaseIndex-$dayIndex-$sessionIndex"
                                val blocks =
                                    List(random.nextInt(0, 4)) { blockIndex ->
                                        val exerciseId = "exercise-${random.nextInt(0, 4)}"
                                        block("$sessionId-$blockIndex", exerciseId, random.nextBoolean())
                                    }
                                Session(
                                    sessionId,
                                    sessionId,
                                    random.nextInt(-10, MINUTES_PER_DAY + 10).takeIf { random.nextBoolean() },
                                    blocks,
                                )
                            }
                        Day("$seed-$phaseIndex-day-$dayIndex", sessions.isEmpty(), sessions)
                    }
                val length =
                    when (random.nextInt(4)) {
                        0 -> PhaseLength.Once
                        1 -> PhaseLength.Repeat(listOf(-5, 0, 1, 2, 3, 4, 100, null).random(random))
                        2 -> PhaseLength.Unknown("future-$phaseIndex")
                        else -> if (phaseIndex == phaseCount - 1) PhaseLength.Forever else PhaseLength.Once
                    }
                Phase("$seed-phase-$phaseIndex", null, length, random.nextInt(-5, 95), days)
            }
        return Program("$seed", "Property", Lifecycle.Known.DRAFT, null, null, phases)
    }

    private data class BruteOccurrence(
        val phaseIndex: Int,
        val repetitionIndex: Int,
        val slot: SessionSlot,
    )

    private fun bruteForceUnrolled(
        program: Program,
        inputs: RecoveryInputs,
    ): Set<RecoveryConflict> {
        val previousByMuscle = mutableMapOf<Int, BruteOccurrence>()
        val conflicts = mutableSetOf<RecoveryConflict>()
        var phaseStartDay = 0

        program.phases.forEachIndexed { phaseIndex, phase ->
            val compiled = SequenceCompiler.compile(program.copy(phases = listOf(phase)), inputs).single()
            val repetitions = if (compiled.forever) 3 else compiled.repetitions ?: 1
            repeat(repetitions) { repetitionIndex ->
                compiled.slots.forEach { slot ->
                    val current =
                        slot.copy(
                            dayIndex = phaseStartDay + repetitionIndex * compiled.cycleDays + slot.dayIndex,
                        )
                    slot.muscles.indexes().forEach { muscleIndex ->
                        val previous = previousByMuscle[muscleIndex]
                        if (previous != null) {
                            val elapsed = elapsedMinutes(previous.slot, current)
                            val muscle = inputs.muscleAt(muscleIndex)
                            val required = muscle.recoveryHours * 60
                            if (elapsed < required) {
                                val kind =
                                    when {
                                        previous.phaseIndex != phaseIndex -> ConflictKind.TRANSITION
                                        previous.repetitionIndex != repetitionIndex -> ConflictKind.WRAP_AROUND
                                        else -> ConflictKind.IN_PHASE
                                    }
                                conflicts +=
                                    RecoveryConflict(
                                        key = ConflictKey(muscle.id, previous.slot.sessionId, current.sessionId, kind),
                                        muscleId = muscle.id,
                                        earlierSessionId = previous.slot.sessionId,
                                        laterSessionId = current.sessionId,
                                        elapsedMinutes = elapsed,
                                        requiredMinutes = required,
                                    )
                            }
                        }
                        previousByMuscle[muscleIndex] = BruteOccurrence(phaseIndex, repetitionIndex, current)
                    }
                }
            }
            if (!compiled.forever) {
                phaseStartDay += repetitions * compiled.cycleDays + compiled.gapDays
            }
        }
        return conflicts
    }
}
