package dk.rohden.denz.domain.recovery

import assertk.assertThat
import assertk.assertions.isLessThan
import dk.rohden.denz.domain.program.Program
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.measureTime

private const val TIMING_RUNS = 21

class PlanRecoveryCheckerTimingTest {
    @Test
    fun typicalIncrementalAndLargeColdChecksMeetTheirBudgets() {
        val typical = referenceProgram(phases = 3, days = 7, sessionsPerDay = 2, blocksPerSession = 8)
        val large = referenceProgram(phases = 3, days = 7, sessionsPerDay = 3, blocksPerSession = 10)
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

    private fun referenceInputs() =
        RecoveryInputs.create(
            listOf(
                RecoveryMuscle("chest", "Chest", 48),
                RecoveryMuscle("triceps", "Triceps", 48),
                RecoveryMuscle("quads", "Quads", 24),
            ),
            mapOf(
                "exercise-0" to listOf("chest"),
                "exercise-1" to listOf("triceps"),
                "exercise-2" to listOf("quads"),
                "exercise-3" to listOf("chest", "triceps", "quads"),
            ),
        )

    private fun median(block: () -> Unit): Duration = List(TIMING_RUNS) { measureTime(block) }.sorted()[TIMING_RUNS / 2]
}
