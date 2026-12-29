package dk.rohden.denz.programs.ui

import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.Day
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.MAX_DAYS_PER_PHASE
import dk.rohden.denz.domain.program.Phase
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.PlanExercise
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.Session
import dk.rohden.denz.domain.recovery.RecoveryInputs
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.domain.recovery.RecoveryMuscle
import dk.rohden.denz.recovery.ui.MoveDayPosition
import dk.rohden.denz.recovery.ui.MoveDaySheetState
import dk.rohden.denz.recovery.ui.RecoveryPillMapper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Test
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

@OptIn(ExperimentalCoroutinesApi::class)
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

                val program =
                    Program(
                        id = "program",
                        name = "Plan",
                        lifecycle = Lifecycle.Known.DRAFT,
                        creditName = null,
                        defaultKey = null,
                        phases =
                            listOf(
                                Phase("phase", null, PhaseLength.Once, 0, listOf(Day("day", true, emptyList()))),
                            ),
                    )
                RecoveryEvaluator(dispatcher = dispatcher).refusalConflict(
                    before = program,
                    edit = PlanEdit.SetProgramName("Renamed"),
                    inputs = RecoveryInputs.empty().copy(mode = RecoveryMode.REFUSE),
                    locale = Locale.US,
                )

                assertThat(workerThread.get() != null && workerThread.get() !== callerThread).isEqualTo(true)
            } finally {
                dispatcher.close()
            }
        }

    @Test
    fun aRealSixtyDayPhaseEvaluatesTheMoveAgainstItsSessionTiming() =
        runBlocking {
            val program = sixtyDayProgram()
            val inputs =
                RecoveryInputs.create(
                    muscles = listOf(RecoveryMuscle("chest", "Chest", 72)),
                    exerciseTags = mapOf("press" to listOf("chest")),
                )
            val report = RecoveryEvaluator().evaluate(program, inputs)
            val conflicts =
                RecoveryPillMapper
                    .map(
                        program,
                        report,
                        inputs,
                        Locale.US,
                    ).sessionPills
                    .getValue("later")
                    .conflicts

            val evaluations =
                RecoveryEvaluator().evaluateMoveDayPositions(
                    program = program,
                    phaseId = "phase",
                    dayId = "day-2",
                    inputs = inputs,
                    conflicts = conflicts,
                )

            assertThat(report.conflicts.single().elapsedMinutes).isEqualTo(48 * 60)
            assertThat(evaluations.size).isEqualTo(60)
            assertThat(evaluations.map { it.clearsConflict }).isEqualTo(List(3) { false } + List(57) { true })
            assertThat(evaluations.all { !it.unavailable }).isEqualTo(true)
        }

    @Test
    fun dismissCancelsAnUnstartedMoveDayCalculation() =
        runTest {
            val editorScope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler))
            val evaluator = RecoveryEvaluator(dispatcher = StandardTestDispatcher(testScheduler))
            val actions = RecoveryMoveDayActions(editorScope, evaluator)
            val program =
                Program(
                    id = "program",
                    name = "Plan",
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
                                listOf(Day("day-1", true, emptyList()), Day("day-2", true, emptyList())),
                            ),
                        ),
                )
            val sheet =
                MoveDaySheetState(
                    calculationId = 1,
                    dayId = "day-2",
                    dayNumber = 2,
                    positions = listOf(MoveDayPosition(1, listOf("day-2", "day-1"))),
                )

            actions.open(PendingMoveDayCalculation(sheet, program, "phase", RecoveryInputs.empty(), emptyList()))
            assertThat(actions.state.value).isEqualTo(sheet)
            val calculation =
                editorScope.coroutineContext.job.children
                    .single()
            assertThat(calculation.isActive).isEqualTo(true)

            actions.dismiss()
            assertThat(calculation.isCancelled).isEqualTo(true)
            runCurrent()

            assertThat(actions.state.value).isEqualTo(null)
            editorScope.cancel()
        }

    private fun sixtyDayProgram(): Program {
        val exercise =
            PlanExercise(
                id = "press",
                cooldownSeconds = 0.0,
                options = emptyList(),
                trackingType = TrackingType.Known.REPS_WEIGHT,
                name = ExerciseName("", "Press", "Press"),
            )

        fun session(id: String) =
            Session(
                id = id,
                name = id,
                timeOfDayMinutes = null,
                blocks = listOf(Block("$id-block", "press", exercise, null, null, null, false, emptyList())),
            )
        return Program(
            id = "program",
            name = "Long phase",
            lifecycle = Lifecycle.Known.DRAFT,
            creditName = null,
            defaultKey = null,
            phases =
                listOf(
                    Phase(
                        id = "phase",
                        name = null,
                        length = PhaseLength.Once,
                        gapDays = 0,
                        days =
                            List(MAX_DAYS_PER_PHASE) { index ->
                                val sessions =
                                    when (index) {
                                        0 -> listOf(session("earlier"))
                                        2 -> listOf(session("later"))
                                        else -> emptyList()
                                    }
                                Day("day-$index", rest = sessions.isEmpty(), sessions = sessions)
                            },
                    ),
                ),
        )
    }
}
