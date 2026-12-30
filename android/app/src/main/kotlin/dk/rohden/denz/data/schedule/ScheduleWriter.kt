package dk.rohden.denz.data.schedule

import androidx.room.withTransaction
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.metadata
import dk.rohden.denz.data.masterdata.unlessWriteFails
import dk.rohden.denz.data.program.PlanWriter
import dk.rohden.denz.data.sync.deleteRecord
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.domain.schedule.ScheduleIntentPlan
import dk.rohden.denz.domain.schedule.ScheduleInverse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import java.time.Clock
import javax.inject.Inject

/** The single queued writer for schedule decisions and their undo tombstones. */
class ScheduleWriter
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val queue: LocalUserWriteQueue,
        private val clock: Clock,
        private val planWriter: PlanWriter,
    ) {
        fun write(
            programId: String,
            runId: String,
            plan: ScheduleIntentPlan,
        ): Deferred<Boolean> =
            enqueue {
                val run = database.programRunDao().findByIdIncludingDeleted(runId) ?: return@enqueue false
                if (run.deletedAt != null || run.programId != programId) return@enqueue false
                if (!isCurrentRun(programId, runId)) return@enqueue false
                if (!planWriter.scheduleLifecycle.isActiveOwnProgram(programId)) return@enqueue false
                plan.decisions.forEach { database.scheduleDecisionDao().insert(it.toEntity(programId, runId)) }
                if (plan.completesRun) planWriter.scheduleLifecycle.completeFromSchedule(programId)
                true
            }

        fun completeFromProjection(
            programId: String,
            runId: String,
            decisionIds: Set<String>,
        ): Deferred<Boolean> =
            enqueue {
                if (!isCurrentRun(programId, runId)) return@enqueue false
                // A projection from before an undo or another change says nothing about the run now.
                val stored =
                    database
                        .scheduleDecisionDao()
                        .findLiveForProgram(programId)
                        .filter { it.runId == runId }
                        .mapNotNull { it.toDecisionOrNull()?.id }
                        .toSet()
                if (stored != decisionIds) return@enqueue false
                if (!planWriter.scheduleLifecycle.isActiveOwnProgram(programId)) return@enqueue false
                planWriter.scheduleLifecycle.completeFromSchedule(programId)
                true
            }

        fun undo(
            programId: String,
            inverse: ScheduleInverse,
        ): Deferred<Boolean> =
            enqueue {
                val now = clock.instant()
                inverse.decisionIds.forEach { id ->
                    database.scheduleDecisionDao().findByIdIncludingDeleted(id)?.let { decision ->
                        if (decision.programId == programId && decision.deletedAt == null) {
                            database.scheduleDecisionDao().update(
                                decision.withMetadata(deleteRecord(decision.metadata(), now)),
                            )
                        }
                    }
                }
                if (inverse.restoreActiveProgram &&
                    (inverse.runId == null || isCurrentRun(programId, inverse.runId))
                ) {
                    planWriter.scheduleLifecycle.restoreActiveFromSchedule(programId)
                }
                true
            }

        private fun enqueue(write: suspend () -> Boolean): Deferred<Boolean> {
            val result = CompletableDeferred<Boolean>()
            queue.enqueue {
                val success = unlessWriteFails { database.withTransaction { write() } } == true
                result.complete(success)
            }
            return result
        }

        private suspend fun isCurrentRun(
            programId: String,
            runId: String,
        ): Boolean =
            database
                .programRunDao()
                .findLiveForProgram(programId)
                .firstOrNull()
                ?.id == runId
    }
