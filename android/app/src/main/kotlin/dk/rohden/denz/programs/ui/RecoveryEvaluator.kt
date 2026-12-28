package dk.rohden.denz.programs.ui

import dk.rohden.denz.domain.program.MAX_DAYS_PER_PHASE
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.recovery.NewConflicts
import dk.rohden.denz.domain.recovery.RecoveryConflict
import dk.rohden.denz.domain.recovery.RecoveryInputs
import dk.rohden.denz.domain.recovery.RecoveryMemo
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.domain.recovery.RecoveryReport
import dk.rohden.denz.recovery.ui.RecoveryConflictDetail
import dk.rohden.denz.recovery.ui.RecoveryPillMapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale

/** The memo belongs to one editor; the mutex serializes checks even when the dispatcher is parallel. */
internal class RecoveryEvaluator(
    private val memo: RecoveryMemo = RecoveryMemo(),
    private val dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Default,
) {
    private val memoMutex = Mutex()

    suspend fun evaluate(
        program: Program?,
        inputs: RecoveryInputs,
    ): RecoveryReport =
        withContext(dispatcher) {
            memoMutex.withLock {
                if (program == null || inputs.mode == RecoveryMode.OFF) {
                    RecoveryReport()
                } else {
                    memo.check(program, inputs)
                }
            }
        }

    suspend fun evaluateMoveDayPositions(
        program: Program,
        phaseId: String,
        dayId: String,
        inputs: RecoveryInputs,
        conflicts: List<RecoveryConflictDetail>,
    ): List<MoveDayEvaluation> =
        withContext(dispatcher) {
            memoMutex.withLock {
                val phase = program.phases.firstOrNull { it.id == phaseId } ?: return@withLock emptyList()
                val currentDays = phase.days
                if (currentDays.size > MAX_DAYS_PER_PHASE) return@withLock emptyList()
                val movingDay = currentDays.firstOrNull { it.id == dayId } ?: return@withLock emptyList()
                val remaining = currentDays.filterNot { it.id == dayId }
                val existing = if (inputs.mode == RecoveryMode.REFUSE) memo.check(program, inputs) else null
                val coroutineContext = currentCoroutineContext()
                buildList {
                    for (position in currentDays.indices) {
                        coroutineContext.ensureActive()
                        val order =
                            (remaining.take(position) + movingDay + remaining.drop(position)).map { it.id }
                        val candidate = PlanEdit.Reorder(phaseId, order).apply(program)
                        val report = memo.check(candidate, inputs)
                        add(
                            MoveDayEvaluation(
                                clearsConflict =
                                    conflicts.none { conflict -> report.conflicts.any { it.continues(conflict) } },
                                unavailable = existing != null && NewConflicts.between(existing, report).isNotEmpty(),
                            ),
                        )
                    }
                }
            }
        }

    suspend fun refusalConflict(
        before: Program,
        edit: PlanEdit,
        inputs: RecoveryInputs,
        locale: Locale,
    ): RecoveryConflictDetail? =
        withContext(dispatcher) {
            memoMutex.withLock {
                if (inputs.mode != RecoveryMode.REFUSE) return@withLock null
                val candidate = edit.apply(before)
                val conflict =
                    NewConflicts
                        .between(memo.check(before, inputs), memo.check(candidate, inputs))
                        .minWithOrNull { left, right ->
                            (left.elapsedMinutes.toLong() * right.requiredMinutes)
                                .compareTo(right.elapsedMinutes.toLong() * left.requiredMinutes)
                        } ?: return@withLock null
                RecoveryPillMapper
                    .map(candidate, RecoveryReport(listOf(conflict)), inputs, locale)
                    .warnings
                    .firstNotNullOfOrNull { warning -> warning.conflicts.firstOrNull() }
            }
        }

    suspend fun newConflicts(
        before: Program,
        candidate: Program,
        inputs: RecoveryInputs,
    ): List<RecoveryConflict> =
        withContext(dispatcher) {
            memoMutex.withLock {
                NewConflicts.between(memo.check(before, inputs), memo.check(candidate, inputs))
            }
        }
}

// Moved before the other session, the flagged one is the earlier of the same two sessions that are still too close.
private fun RecoveryConflict.continues(conflict: RecoveryConflictDetail): Boolean =
    muscleId == conflict.muscleId &&
        (
            laterSessionId == conflict.laterSessionId ||
                (earlierSessionId == conflict.laterSessionId && laterSessionId == conflict.earlierSessionId)
        )

internal data class MoveDayEvaluation(
    val clearsConflict: Boolean,
    val unavailable: Boolean,
)
