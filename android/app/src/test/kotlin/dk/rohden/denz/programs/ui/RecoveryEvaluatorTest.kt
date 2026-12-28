package dk.rohden.denz.programs.ui

import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.domain.program.Day
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.MAX_DAYS_PER_PHASE
import dk.rohden.denz.domain.program.Phase
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.recovery.RecoveryInputs
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

class RecoveryEvaluatorTest {
    @Test
    fun evaluatingAllPositionsOfASixtyDayPhaseCompletesWithinTheBound() =
        runBlocking {
            val program =
                Program(
                    id = "program",
                    name = "Large",
                    lifecycle = Lifecycle.Known.DRAFT,
                    creditName = null,
                    defaultKey = null,
                    phases =
                        listOf(
                            Phase(
                                "phase",
                                null,
                                PhaseLength.Once,
                                0,
                                List(
                                    MAX_DAYS_PER_PHASE,
                                ) { index -> Day("day-$index", rest = true, sessions = emptyList()) },
                            ),
                        ),
                )
            val elapsed =
                kotlin.system.measureTimeMillis {
                    val evaluations =
                        withTimeout(5_000) {
                            RecoveryEvaluator().evaluateMoveDayPositions(
                                program = program,
                                phaseId = "phase",
                                dayId = "day-30",
                                inputs = RecoveryInputs.empty(),
                                conflicts = emptyList(),
                            )
                        }

                    assertThat(evaluations.size).isEqualTo(MAX_DAYS_PER_PHASE)
                    assertThat(evaluations.all { it.clearsConflict && !it.unavailable }).isEqualTo(true)
                }

            assertThat(elapsed < 5_000L).isEqualTo(true)
        }

    @Test
    fun recoveryEvaluationUsesItsProvidedBackgroundDispatcher() =
        runBlocking {
            val workerThread = AtomicReference<Thread?>()
            val executor =
                Executors.newSingleThreadExecutor { runnable ->
                    Thread(runnable, "recovery-background-test").also(workerThread::set)
                }
            val dispatcher = executor.asCoroutineDispatcher()
            try {
                val callerThread = Thread.currentThread()

                RecoveryEvaluator(dispatcher = dispatcher).evaluate(program = null, inputs = RecoveryInputs.empty())

                assertThat(workerThread.get() != null && workerThread.get() !== callerThread).isEqualTo(true)
            } finally {
                dispatcher.close()
            }
        }
}
