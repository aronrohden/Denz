package dk.rohden.denz.programs.ui

import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.recovery.RecoveryInputs
import dk.rohden.denz.domain.recovery.RecoveryMemo
import dk.rohden.denz.domain.recovery.RecoveryReport
import dk.rohden.denz.recovery.ui.RecoveryConflictDetail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The memo belongs to one editor and is accessed only on this evaluator's confined dispatcher. */
internal class RecoveryEvaluator(
    private val memo: RecoveryMemo = RecoveryMemo(),
    private val dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1),
) {
    suspend fun evaluate(
        program: Program?,
        inputs: RecoveryInputs,
    ): RecoveryReport =
        withContext(dispatcher) {
            if (program == null || inputs.mode == dk.rohden.denz.domain.recovery.RecoveryMode.OFF) {
                RecoveryReport()
            } else {
                memo.check(program, inputs)
            }
        }

    suspend fun evaluateMoveDayPositions(
        program: Program,
        phaseId: String,
        dayId: String,
        inputs: RecoveryInputs,
        conflicts: List<RecoveryConflictDetail>,
    ): List<Boolean> =
        withContext(dispatcher) {
            val phase = program.phases.firstOrNull { it.id == phaseId } ?: return@withContext emptyList()
            val currentDays = phase.days
            val movingDay = currentDays.firstOrNull { it.id == dayId } ?: return@withContext emptyList()
            val remaining = currentDays.filterNot { it.id == dayId }
            val affected = conflicts.map { it.laterSessionId to it.muscleId }.toSet()
            currentDays.indices.map { position ->
                val order =
                    (remaining.take(position) + movingDay + remaining.drop(position)).map { it.id }
                val candidate = PlanEdit.Reorder(phaseId, order).apply(program)
                val report = memo.check(candidate, inputs)
                affected.none { (sessionId, muscleId) ->
                    report.conflicts.any { it.laterSessionId == sessionId && it.muscleId == muscleId }
                }
            }
        }
}
