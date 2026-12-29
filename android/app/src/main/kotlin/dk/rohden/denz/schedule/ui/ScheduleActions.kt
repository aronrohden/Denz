package dk.rohden.denz.schedule.ui

import androidx.annotation.StringRes
import dk.rohden.denz.R
import dk.rohden.denz.data.schedule.ScheduleRepository
import dk.rohden.denz.data.schedule.ScheduleWriter
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ScheduleIntent
import dk.rohden.denz.domain.schedule.ScheduleIntentPlan
import dk.rohden.denz.domain.schedule.ScheduleIntents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

data class ScheduleActionReceipt(
    val prompt: UndoPrompt,
    val completion: Deferred<Boolean>,
)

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
    ) {
        private val lock = Any()
        private val nextPromptId = AtomicLong()
        private val mutableUndoPrompt = MutableStateFlow<UndoPrompt?>(null)
        private var undo: PendingUndo? = null

        val undoPrompt: StateFlow<UndoPrompt?> = mutableUndoPrompt

        fun apply(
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
                    projection.programId,
                    projection.run.id,
                    additions = plan.decisions,
                )
            val prompt = UndoPrompt(nextPromptId.incrementAndGet(), R.string.schedule_action_applied, intent.subject)
            synchronized(lock) {
                undo = PendingUndo(prompt, projection.programId, projection.run.id, plan.inverse)
                mutableUndoPrompt.value = prompt
            }
            return writeAndTrack(mutationId, prompt) { writer.write(projection.programId, projection.run.id, plan) }
        }

        fun undo(promptId: Long): Deferred<Boolean>? {
            val pending =
                synchronized(lock) {
                    undo?.takeIf { it.prompt.id == promptId }?.also {
                        undo = null
                        mutableUndoPrompt.value = null
                    }
                } ?: return null
            val mutationId =
                schedules.addOptimisticMutation(
                    pending.programId,
                    pending.runId,
                    tombstoneIds = pending.inverse.decisionIds,
                )
            val completion = writer.undo(pending.programId, pending.inverse)
            applicationScope.launch {
                schedules.finishOptimisticMutation(mutationId, completion.await())
            }
            return completion
        }

        fun dismiss(promptId: Long) {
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

        private val ScheduleIntent.subject: String
            get() =
                when (this) {
                    is ScheduleIntent.Push -> "Pushed"
                    is ScheduleIntent.Skip -> "Skipped"
                    ScheduleIntent.SkipPendingMissed -> "Skipped missed sessions"
                    ScheduleIntent.PickUpTheSlack -> "Picked up the slack"
                }
    }

private data class PendingUndo(
    val prompt: UndoPrompt,
    val programId: String,
    val runId: String,
    val inverse: dk.rohden.denz.domain.schedule.ScheduleInverse,
)
