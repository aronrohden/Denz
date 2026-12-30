package dk.rohden.denz.schedule.ui

import dk.rohden.denz.R
import dk.rohden.denz.data.schedule.ScheduleRecoveryAdapter
import dk.rohden.denz.data.schedule.ScheduleRepository
import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.data.schedule.ScheduleWriter
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.designsystem.UndoPromptSuffix
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.recovery.RecoveryWarning
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.domain.schedule.ScheduleIntent
import dk.rohden.denz.domain.schedule.ScheduleIntents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import java.time.Clock
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

data class ScheduleActionReceipt(
    val prompt: UndoPrompt,
    val completion: Deferred<Boolean>,
)

interface ScheduleActionHandler {
    val undoPrompt: StateFlow<UndoPrompt?>

    fun apply(
        projection: Projection,
        intent: ScheduleIntent,
        today: LocalDate,
    ): ScheduleActionReceipt?

    fun undo(promptId: Long): Deferred<Boolean>?

    /** The program whose schedule the offer with this id takes back. */
    fun programOf(promptId: Long): String?

    fun dismiss(promptId: Long)
}

/** Applies an intent optimistically and keeps its exact inverse for the undo snackbar. */
@Singleton
class ScheduleActions
    @Inject
    constructor(
        private val schedules: ScheduleRepository,
        private val writer: ScheduleWriter,
        private val clock: Clock,
        private val ids: IdGenerator,
        @ApplicationScope private val applicationScope: CoroutineScope,
        private val recoveryAdapter: ScheduleRecoveryAdapter? = null,
    ) : ScheduleActionHandler {
        private val lock = Any()
        private val nextPromptId = AtomicLong()
        private val mutableUndoPrompt = MutableStateFlow<UndoPrompt?>(null)
        private var undo: PendingUndo? = null

        override val undoPrompt: StateFlow<UndoPrompt?> = mutableUndoPrompt

        override fun apply(
            projection: Projection,
            intent: ScheduleIntent,
            today: LocalDate,
        ): ScheduleActionReceipt? {
            val plan =
                ScheduleIntents.plan(
                    projection = projection,
                    intent = intent,
                    today = today,
                    createdAt = clock.instant(),
                    newId = ids::newId,
                ) ?: return null
            val mutationId =
                schedules.addOptimisticMutation(
                    projection.run.id,
                    additions = plan.decisions,
                )
            val prompt = UndoPrompt(nextPromptId.incrementAndGet(), intent.message, "")
            synchronized(lock) {
                undo = PendingUndo(prompt, projection.programId, projection.run.id, plan.inverse)
                mutableUndoPrompt.value = prompt
            }
            val receipt =
                writeAndTrack(mutationId, prompt) {
                    writer.write(projection.programId, projection.run.id, plan)
                }
            if (
                intent == ScheduleIntent.PickUpTheSlack || intent is ScheduleIntent.Push ||
                intent is ScheduleIntent.StartAhead
            ) {
                attachRecoveryWarning(projection, receipt)
            }
            return receipt
        }

        override fun undo(promptId: Long): Deferred<Boolean>? {
            val pending =
                synchronized(lock) {
                    undo?.takeIf { it.prompt.id == promptId }?.also {
                        undo = null
                        mutableUndoPrompt.value = null
                    }
                } ?: return null
            val mutationId =
                schedules.addOptimisticMutation(
                    pending.runId,
                    tombstoneIds = pending.inverse.decisionIds,
                )
            val completion = writer.undo(pending.programId, pending.inverse)
            applicationScope.launch {
                schedules.finishOptimisticMutation(mutationId, completion.await())
            }
            return completion
        }

        override fun programOf(promptId: Long): String? =
            synchronized(lock) { undo?.takeIf { it.prompt.id == promptId }?.programId }

        override fun dismiss(promptId: Long) {
            synchronized(lock) {
                if (undo?.prompt?.id == promptId) {
                    undo = null
                    mutableUndoPrompt.value = null
                }
            }
        }

        private fun writeAndTrack(
            mutationId: Long,
            prompt: UndoPrompt,
            write: () -> Deferred<Boolean>,
        ): ScheduleActionReceipt {
            val completion = write()
            applicationScope.launch {
                val committed = completion.await()
                schedules.finishOptimisticMutation(mutationId, committed)
                if (!committed) {
                    synchronized(lock) {
                        if (undo?.prompt?.id == prompt.id) {
                            undo = null
                            mutableUndoPrompt.value = null
                        }
                    }
                }
            }
            return ScheduleActionReceipt(prompt, completion)
        }

        private fun attachRecoveryWarning(
            before: Projection,
            receipt: ScheduleActionReceipt,
        ) {
            val adapter = recoveryAdapter ?: return
            applicationScope.launch {
                val updated = awaitMovedProjection(before, receipt.completion) ?: return@launch
                val after = updated.projections.firstOrNull { it.programId == before.programId } ?: return@launch
                val originalDates = before.sessions.associate { it.occurrence to it.date }
                val changed =
                    after.sessions
                        .filter { originalDates[it.occurrence] != it.date }
                        .sortedWith(compareBy<ProjectionEntry.Session> { it.date }.thenBy { it.planOrder })
                if (changed.isEmpty()) return@launch
                val recovery = adapter.warningsFor(updated)
                val firstWarning =
                    changed.firstNotNullOfOrNull { session ->
                        recovery.warningsByOccurrence[session.occurrence]
                            .orEmpty()
                            .firstNotNullOfOrNull { warning ->
                                recovery.inputs.muscles
                                    .firstOrNull { it.id == warning.muscleId }
                                    ?.let { it to warning }
                            }
                    } ?: return@launch
                updatePromptWithWarning(receipt.prompt.id, firstWarning.first.name, firstWarning.second)
            }
        }

        private suspend fun awaitMovedProjection(
            before: Projection,
            completion: Deferred<Boolean>,
        ): ScheduleSnapshot? =
            coroutineScope {
                val projection =
                    async {
                        schedules.observeProjections().first { snapshot ->
                            val after =
                                snapshot.projections.firstOrNull {
                                    it.programId == before.programId && it.run.id == before.run.id
                                }
                            after != null &&
                                before.sessions.any { original ->
                                    val movedSession =
                                        after.sessions.firstOrNull {
                                            it.occurrence == original.occurrence
                                        }
                                    movedSession?.date != original.date
                                }
                        }
                    }
                val writeResult = async { completion.await() }
                try {
                    select {
                        projection.onAwait { it }
                        writeResult.onAwait { committed -> if (committed) projection.await() else null }
                    }
                } finally {
                    projection.cancel()
                    writeResult.cancel()
                }
            }

        private fun updatePromptWithWarning(
            promptId: Long,
            muscleName: String,
            warning: RecoveryWarning,
        ) {
            synchronized(lock) {
                val pending = undo?.takeIf { it.prompt.id == promptId } ?: return
                val updated =
                    pending.prompt.copy(
                        suffix =
                            UndoPromptSuffix(
                                R.string.schedule_undo_recovery_warning,
                                listOf(muscleName, warning.elapsed.toHours(), warning.required.toHours()),
                            ),
                    )
                undo = pending.copy(prompt = updated)
                mutableUndoPrompt.value = updated
            }
        }

        private val ScheduleIntent.message: Int
            get() =
                when (this) {
                    is ScheduleIntent.Push -> R.string.schedule_applied_push
                    is ScheduleIntent.Skip -> R.string.schedule_applied_skip
                    ScheduleIntent.SkipPendingMissed -> R.string.schedule_applied_skip_missed
                    ScheduleIntent.PickUpTheSlack -> R.string.schedule_applied_pick_up
                    is ScheduleIntent.StartAhead -> R.string.schedule_applied_start_early
                    is ScheduleIntent.EndPhase -> R.string.schedule_applied_end_phase
                    is ScheduleIntent.SkipPhase -> R.string.schedule_applied_skip_phase
                    is ScheduleIntent.RepeatPhase -> R.string.schedule_applied_repeat_phase
                }
    }

private data class PendingUndo(
    val prompt: UndoPrompt,
    val programId: String,
    val runId: String,
    val inverse: dk.rohden.denz.domain.schedule.ScheduleInverse,
)
