package dk.rohden.denz.programs.ui

import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.recovery.RecoveryInputs
import dk.rohden.denz.domain.recovery.RecoveryMemo
import dk.rohden.denz.domain.recovery.RecoveryReport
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
}
