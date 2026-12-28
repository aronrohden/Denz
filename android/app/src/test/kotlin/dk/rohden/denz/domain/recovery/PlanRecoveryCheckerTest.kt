package dk.rohden.denz.domain.recovery

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import assertk.assertions.isNull
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.Day
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.Phase
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.PlanExercise
import dk.rohden.denz.domain.program.PlanSet
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.Session
import dk.rohden.denz.domain.program.SetKind
import org.junit.Test
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.measureTime

private const val CHEST = "chest"
private const val TRICEPS = "triceps"
private const val QUADS = "quads"
private const val MINUTES_PER_DAY = 24 * 60
private const val RECOVERY_PROPERTY_HISTORIES = 500
private const val TIMING_RUNS = 21

class PlanRecoveryCheckerTest {
    private val chest = RecoveryMuscle(CHEST, "Chest", 48)
    private val triceps = RecoveryMuscle(TRICEPS, "Triceps", 48)
    private val quads = RecoveryMuscle(QUADS, "Quads", 24)

    private fun inputs(
        muscles: List<RecoveryMuscle> = listOf(chest),
        tags: Map<String, List<String?>> = mapOf("press" to listOf(CHEST)),
        version: Long = 0,
    ) = RecoveryInputs.create(muscles, tags, version = version)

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

    private fun program(
        vararg days: Day,
        length: PhaseLength = PhaseLength.Once,
        gapDays: Int = 0,
    ) = Program(
        id = "program",
        name = "Strength",
        lifecycle = Lifecycle.Known.DRAFT,
        creditName = null,
        defaultKey = null,
        phases = listOf(Phase("phase", null, length, gapDays, days.toList())),
    )

    @Test
    fun eachLaterSessionComparesWithOnlyThePreviousSession() {
        val report =
            PlanRecoveryChecker.check(
                program(
                    day("day-1", session("upper-1")),
                    day("day-2", session("push-2")),
                    day("day-3", session("push-3")),
                ),
                inputs(),
            )

        assertThat(report.conflicts.map { Triple(it.laterSessionId, it.earlierSessionId, it.elapsedMinutes) })
            .containsExactly(Triple("push-2", "upper-1", 24 * 60), Triple("push-3", "push-2", 24 * 60))
    }

    @Test
    fun exactlyEnoughRecoveryDoesNotConflict() {
        val report =
            PlanRecoveryChecker.check(
                program(day("day-1", session("first")), day("day-2"), day("day-3", session("last"))),
                inputs(),
            )

        assertThat(report.conflicts).isEmpty()
    }

    @Test
    fun zeroHourMusclesAreOmittedAndNeverConflict() {
        val noRecovery = RecoveryInputs.create(listOf(chest.copy(recoveryHours = 0)), mapOf("press" to listOf(CHEST)))

        val report =
            PlanRecoveryChecker.check(
                program(day("day-1", session("first")), day("day-2", session("second"))),
                noRecovery,
            )

        assertThat(noRecovery.muscleIndex(CHEST)).isNull()
        assertThat(report.conflicts).isEmpty()
    }

    @Test
    fun differentMusclesNeverConflictWithEachOther() {
        val report =
            PlanRecoveryChecker.check(
                program(
                    day("day-1", session("biceps", exerciseId = "curl")),
                    day("day-2", session("triceps", exerciseId = "pushdown")),
                ),
                inputs(
                    muscles = listOf(chest, triceps),
                    tags = mapOf("curl" to listOf(CHEST), "pushdown" to listOf(TRICEPS)),
                ),
            )

        assertThat(report.conflicts).isEmpty()
    }

    @Test
    fun aSessionUsesTheUnionOfItsBlocksAndAllMappedMuscleTags() {
        val report =
            PlanRecoveryChecker.check(
                program(
                    day(
                        "day-1",
                        session("upper", exerciseId = "press", blocks = 2),
                    ),
                    day("day-2", session("push", exerciseId = "triceps")),
                ),
                inputs(
                    muscles = listOf(chest, triceps, quads),
                    tags = mapOf("press" to listOf(CHEST, TRICEPS, QUADS), "triceps" to listOf(TRICEPS)),
                ),
            )

        assertThat(report.conflicts.map { it.muscleId to it.laterSessionId })
            .containsExactly(TRICEPS to "push")
    }

    @Test
    fun untaggedAndUnresolvedExercisesDoNotCreateSlots() {
        val noTags = inputs(tags = mapOf("mobility" to emptyList()))
        val report =
            PlanRecoveryChecker.check(
                program(
                    day("day-1", session("untagged", exerciseId = "mobility")),
                    day("day-2", session("missing", resolved = false)),
                ),
                noTags,
            )

        assertThat(report.conflicts).isEmpty()
        assertThat(
            SequenceCompiler
                .compile(program(day("day", session("missing", resolved = false))), noTags)
                .single()
                .slots,
        ).isEmpty()
    }

    @Test
    fun restDaysCountAsFullPlanDays() {
        val report =
            PlanRecoveryChecker.check(
                program(day("day-1", session("first")), day("day-2"), day("day-3", session("last"))),
                inputs(),
            )

        assertThat(report.conflicts).isEmpty()
    }

    @Test
    fun timesAcrossDaysCanLeaveLessThanOneWholeDayOfRecovery() {
        val report =
            PlanRecoveryChecker.check(
                program(
                    day("day-1", session("evening", time = 18 * 60)),
                    day("day-2", session("morning", time = 7 * 60)),
                ),
                inputs(muscles = listOf(chest.copy(recoveryHours = 24))),
            )

        assertThat(report.conflicts.map { it.elapsedMinutes to it.requiredMinutes })
            .containsExactly(13 * 60 to 24 * 60)
    }

    @Test
    fun sameDayTimedSessionsAreSortedByTimeAndUseTheTimeDifference() {
        val report =
            PlanRecoveryChecker.check(
                program(day("day", session("legs", time = 18 * 60), session("run", time = 7 * 60))),
                inputs(muscles = listOf(quads), tags = mapOf("press" to listOf(QUADS))),
            )

        assertThat(report.conflicts.map { Triple(it.earlierSessionId, it.laterSessionId, it.elapsedMinutes) })
            .containsExactly(Triple("run", "legs", 11 * 60))
    }

    @Test
    fun untimedSessionsOnOneDayCountAsTheSameMoment() {
        val report =
            PlanRecoveryChecker.check(
                program(day("day", session("run"), session("legs"))),
                inputs(muscles = listOf(quads), tags = mapOf("press" to listOf(QUADS))),
            )

        assertThat(report.conflicts.map { it.elapsedMinutes to it.laterSessionId }).containsExactly(0 to "legs")
    }

    @Test
    fun whenEitherTimeIsUntimedDifferentDaysCountAsWholeDays() {
        val report =
            PlanRecoveryChecker.check(
                program(day("day-1", session("untimed")), day("day-2", session("timed", time = 7 * 60))),
                inputs(muscles = listOf(chest.copy(recoveryHours = 24))),
            )

        assertThat(report.conflicts).isEmpty()
    }

    @Test
    fun invalidTimesAreUntimedAndUnknownLengthsRunOnce() {
        val phase =
            program(
                day("day-1", session("invalid", time = MINUTES_PER_DAY)),
                day("day-2", session("valid", time = 7 * 60)),
                length = PhaseLength.Unknown("future"),
                gapDays = -5,
            )
        val compiled = SequenceCompiler.compile(phase, inputs()).single()

        assertThat(compiled.repetitions).isEqualTo(1)
        assertThat(compiled.forever).isEqualTo(false)
        assertThat(compiled.gapDays).isEqualTo(0)
        assertThat(compiled.slots.map { it.timeMinutes }).containsExactly(null, 7 * 60)
        val conflict = PlanRecoveryChecker.check(phase, inputs()).conflicts.single()
        assertThat(conflict.elapsedMinutes).isEqualTo(24 * 60)
        assertThat(conflict.requiredMinutes).isEqualTo(48 * 60)
    }

    @Test
    fun memoReusesSessionAndPhaseWorkUntilRelevantInputsChange() {
        val original = twoPhaseProgram()
        val inputs = inputs()
        val memo = RecoveryMemo()
        val initial = memo.check(original, inputs)
        assertThat(memo.sessionMuscleBuildCount).isEqualTo(2)
        assertThat(memo.phaseBuildCount).isEqualTo(2)

        val fieldOnly = withChangedSetFields(original)
        assertThat(memo.check(fieldOnly, inputs)).isEqualTo(initial)
        assertThat(memo.sessionMuscleBuildCount).isEqualTo(2)
        assertThat(memo.phaseBuildCount).isEqualTo(2)

        val onePhaseChanged = withSecondPhaseTime(original)
        val changedReport = memo.check(onePhaseChanged, inputs)
        assertThat(changedReport).isEqualTo(PlanRecoveryChecker.check(onePhaseChanged, inputs))
        assertThat(memo.sessionMuscleBuildCount).isEqualTo(2)
        assertThat(memo.phaseBuildCount).isEqualTo(3)

        val newerInputs = inputs.copy(version = 1)
        assertThat(memo.check(onePhaseChanged, newerInputs))
            .isEqualTo(PlanRecoveryChecker.check(onePhaseChanged, newerInputs))
        assertThat(memo.sessionMuscleBuildCount).isEqualTo(4)
        assertThat(memo.phaseBuildCount).isEqualTo(5)
    }

    @Test
    fun memoRebuildsSessionMusclesWhenAnExerciseReferenceBecomesResolved() {
        val unresolved = program(day("day-1", session("earlier")), day("day-2", session("later", resolved = false)))
        val resolved =
            unresolved.copy(
                phases =
                    unresolved.phases.map { phase ->
                        phase.copy(
                            days =
                                phase.days.map { day ->
                                    day.copy(
                                        sessions =
                                            day.sessions.map { session ->
                                                if (session.id == "later") session("later") else session
                                            },
                                    )
                                },
                        )
                    },
            )
        val memo = RecoveryMemo()

        assertThat(memo.check(unresolved, inputs()).conflicts).isEmpty()
        val resolvedReport = memo.check(resolved, inputs())

        assertThat(resolvedReport.conflicts.map { it.laterSessionId }).containsExactly("later")
        assertThat(memo.sessionMuscleBuildCount).isEqualTo(3)
    }

    private fun twoPhaseProgram(): Program =
        program(
            day("day-1", session("first")),
            day("day-2", session("second")),
        ).copy(
            phases =
                listOf(
                    Phase("phase-a", null, PhaseLength.Once, 0, listOf(day("a-day", session("a-session")))),
                    Phase("phase-b", null, PhaseLength.Once, 0, listOf(day("b-day", session("b-session")))),
                ),
        )

    private fun withChangedSetFields(program: Program): Program =
        program.copy(
            phases =
                program.phases.map { phase ->
                    phase.copy(
                        days =
                            phase.days.map { day ->
                                day.copy(
                                    sessions =
                                        day.sessions.map { session ->
                                            session.copy(
                                                blocks =
                                                    session.blocks.map { block ->
                                                        block.copy(
                                                            sets =
                                                                listOf(
                                                                    PlanSet(
                                                                        "set",
                                                                        SetKind.Known.WORKING,
                                                                        12,
                                                                        50.0,
                                                                        null,
                                                                        null,
                                                                        null,
                                                                        null,
                                                                    ),
                                                                ),
                                                        )
                                                    },
                                            )
                                        },
                                )
                            },
                    )
                },
        )

    private fun withSecondPhaseTime(program: Program): Program =
        program.copy(
            phases =
                program.phases.mapIndexed { index, phase ->
                    if (index != 1) {
                        phase
                    } else {
                        phase.copy(
                            days =
                                phase.days.map { day ->
                                    day.copy(
                                        sessions =
                                            day.sessions.map { session ->
                                                session.copy(timeOfDayMinutes = 8 * 60)
                                            },
                                    )
                                },
                        )
                    }
                },
        )

    @Test
    fun memoizedResultsMatchColdEvaluationAcrossSeededPlanAndInputHistories() {
        repeat(RECOVERY_PROPERTY_HISTORIES) { seed ->
            val random = Random(seed)
            val inputs = propertyInputs(random, version = seed.toLong())
            val program = randomProgram(random, seed)
            val memo = RecoveryMemo()
            assertThat(memo.check(program, inputs), "seed $seed initial")
                .isEqualTo(PlanRecoveryChecker.check(program, inputs))

            val edited = randomTimeEdit(program, random)
            assertThat(memo.check(edited, inputs), "seed $seed after time edit")
                .isEqualTo(PlanRecoveryChecker.check(edited, inputs))

            val changedInputs = propertyInputs(random, version = seed.toLong() + RECOVERY_PROPERTY_HISTORIES)
            assertThat(memo.check(edited, changedInputs), "seed $seed after input change")
                .isEqualTo(PlanRecoveryChecker.check(edited, changedInputs))
        }
    }

    @Test
    fun typicalIncrementalAndLargeColdChecksMeetTheirBudgets() {
        val typical = referenceProgram(phases = 3, days = 7, sessionsPerDay = 2, blocksPerSession = 8)
        val large = referenceProgram(phases = 3, days = 7, sessionsPerDay = 3, blocksPerSession = 10)
        assertLargeReferenceProgram(large)
        val inputs = referenceInputs()
        val memo = RecoveryMemo()
        memo.check(typical, inputs)
        var nextTime = 8 * 60
        val incremental =
            median {
                memo.check(withFirstSessionTime(typical, nextTime), inputs)
                nextTime = if (nextTime == 8 * 60) 9 * 60 else 8 * 60
            }
        val cold = median { PlanRecoveryChecker.check(large, inputs) }

        println("Recovery check typical incremental: $incremental; large cold: $cold")
        assertThat(incremental.inWholeMilliseconds).isLessThan(16L)
        assertThat(cold.inWholeMilliseconds).isLessThan(50L)
    }

    private fun assertLargeReferenceProgram(program: Program) {
        val sessions = program.phases.flatMap { phase -> phase.days.flatMap { day -> day.sessions } }
        val blocks = sessions.flatMap { it.blocks }
        assertThat(sessions.size).isEqualTo(63)
        assertThat(blocks.size).isEqualTo(630)
        val rows =
            1 +
                program.phases.sumOf { phase ->
                    1 +
                        phase.days.sumOf { day ->
                            1 +
                                day.sessions.sumOf { session ->
                                    1 + session.blocks.sumOf { block -> 1 + block.sets.size }
                                }
                        }
                }
        assertThat(rows).isEqualTo(4_498)
    }

    private fun withFirstSessionTime(
        program: Program,
        time: Int,
    ): Program =
        program.copy(
            phases =
                program.phases.mapIndexed { phaseAt, phase ->
                    if (phaseAt != 0) {
                        phase
                    } else {
                        phase.copy(
                            days =
                                phase.days.mapIndexed { dayAt, day ->
                                    if (dayAt != 0) {
                                        day
                                    } else {
                                        day.copy(
                                            sessions =
                                                day.sessions.mapIndexed { sessionAt, session ->
                                                    if (sessionAt ==
                                                        0
                                                    ) {
                                                        session.copy(timeOfDayMinutes = time)
                                                    } else {
                                                        session
                                                    }
                                                },
                                        )
                                    }
                                },
                        )
                    }
                },
        )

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
        val phases =
            List(random.nextInt(1, 4)) { phaseIndex ->
                val days =
                    List(random.nextInt(1, 6)) { dayIndex ->
                        val sessions =
                            List(random.nextInt(0, 4)) { sessionIndex ->
                                val id = "$seed-$phaseIndex-$dayIndex-$sessionIndex"
                                val blocks =
                                    List(random.nextInt(0, 5)) { blockIndex ->
                                        val exerciseId = "exercise-${random.nextInt(0, 4)}"
                                        block("$id-$blockIndex", exerciseId, random.nextBoolean())
                                    }
                                Session(
                                    id,
                                    id,
                                    random.nextInt(-2, MINUTES_PER_DAY + 2).takeIf { random.nextBoolean() },
                                    blocks,
                                )
                            }
                        Day("$seed-$phaseIndex-day-$dayIndex", sessions.isEmpty(), sessions)
                    }
                Phase("$seed-phase-$phaseIndex", null, PhaseLength.Once, 0, days)
            }
        return Program("$seed", "Property", Lifecycle.Known.DRAFT, null, null, phases)
    }

    private fun randomTimeEdit(
        program: Program,
        random: Random,
    ): Program {
        val phaseAt = random.nextInt(program.phases.size)
        val phase = program.phases[phaseAt]
        val dayAt = phase.days.indexOfFirst { it.sessions.isNotEmpty() }
        if (dayAt < 0) return program
        val day = phase.days[dayAt]
        val sessionAt = random.nextInt(day.sessions.size)
        val changedSessions = day.sessions.toMutableList()
        changedSessions[sessionAt] =
            changedSessions[sessionAt].copy(
                timeOfDayMinutes = random.nextInt(-5, MINUTES_PER_DAY + 5),
            )
        val changedDays = phase.days.toMutableList()
        changedDays[dayAt] = day.copy(sessions = changedSessions)
        val changedPhases = program.phases.toMutableList()
        changedPhases[phaseAt] = phase.copy(days = changedDays)
        return program.copy(phases = changedPhases)
    }

    private fun referenceProgram(
        phases: Int,
        days: Int,
        sessionsPerDay: Int,
        blocksPerSession: Int,
    ): Program =
        Program(
            id = "reference",
            name = "Reference",
            lifecycle = Lifecycle.Known.DRAFT,
            creditName = null,
            defaultKey = null,
            phases =
                List(phases) { phaseAt ->
                    Phase(
                        "phase-$phaseAt",
                        null,
                        PhaseLength.Once,
                        0,
                        List(days) { dayAt ->
                            Day(
                                "phase-$phaseAt-day-$dayAt",
                                false,
                                List(sessionsPerDay) { sessionAt ->
                                    val sessionId = "$phaseAt-$dayAt-$sessionAt"
                                    Session(
                                        sessionId,
                                        null,
                                        7 * 60,
                                        List(blocksPerSession) { blockAt ->
                                            referenceBlock(sessionId, blockAt)
                                        },
                                    )
                                },
                            )
                        },
                    )
                },
        )

    private fun referenceBlock(
        sessionId: String,
        blockAt: Int,
    ): Block =
        block("$sessionId-$blockAt", "exercise-${blockAt % 4}").copy(
            sets =
                List(6) { setAt ->
                    PlanSet(
                        id = "$sessionId-$blockAt-set-$setAt",
                        kind = SetKind.Known.WORKING,
                        reps = 8,
                        weightKg = 60.0,
                        durationSeconds = null,
                        distanceM = null,
                        cooldownSeconds = null,
                        effectiveCooldownSeconds = null,
                    )
                },
        )

    private fun referenceInputs() =
        RecoveryInputs.create(
            listOf(chest, triceps, quads),
            mapOf(
                "exercise-0" to listOf(CHEST),
                "exercise-1" to listOf(TRICEPS),
                "exercise-2" to listOf(QUADS),
                "exercise-3" to listOf(CHEST, TRICEPS, QUADS),
            ),
        )

    private fun median(block: () -> Unit): Duration = List(TIMING_RUNS) { measureTime(block) }.sorted()[TIMING_RUNS / 2]
}
