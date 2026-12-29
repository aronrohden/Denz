package dk.rohden.denz.data.schedule

import androidx.room.withTransaction
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.metadata
import dk.rohden.denz.data.masterdata.unlessWriteFails
import dk.rohden.denz.data.program.withMetadata
import dk.rohden.denz.data.sync.changeField
import dk.rohden.denz.data.sync.deleteRecord
import dk.rohden.denz.data.sync.restoreRecord
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.domain.program.Lifecycle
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
    ) {
        fun write(
            programId: String,
            runId: String,
            plan: ScheduleIntentPlan,
        ): Deferred<Boolean> =
            enqueue {
                val run = database.programRunDao().findByIdIncludingDeleted(runId) ?: return@enqueue false
                if (run.deletedAt != null || run.programId != programId) return@enqueue false
                val program = database.programDao().findByIdIncludingDeleted(programId) ?: return@enqueue false
                if (
                    program.deletedAt != null || program.defaultKey != null ||
                    program.lifecycle != Lifecycle.Known.ACTIVE.code
                ) {
                    return@enqueue false
                }
                plan.decisions.forEach { database.scheduleDecisionDao().insert(it.toEntity(programId, runId)) }
                if (plan.completesRun) {
                    val now = clock.instant()
                    changeField(
                        program.metadata(),
                        program.lifecycle,
                        Lifecycle.Known.COMPLETED.code,
                        program.lifecycleChangedAt,
                        now,
                    )?.let { changed ->
                        database.programDao().update(
                            program
                                .withMetadata(changed.metadata)
                                .copy(
                                    lifecycle = Lifecycle.Known.COMPLETED.code,
                                    lifecycleChangedAt = changed.changedAt,
                                ),
                        )
                    }
                }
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
                if (inverse.restoreActiveProgram) {
                    database
                        .programDao()
                        .findByIdIncludingDeleted(programId)
                        ?.takeIf { it.deletedAt == null }
                        ?.let { program ->
                            if (program.lifecycle == Lifecycle.Known.COMPLETED.code) {
                                changeField(
                                    program.metadata(),
                                    program.lifecycle,
                                    Lifecycle.Known.ACTIVE.code,
                                    program.lifecycleChangedAt,
                                    now,
                                )?.let { changed ->
                                    database.programDao().update(
                                        program
                                            .withMetadata(changed.metadata)
                                            .copy(
                                                lifecycle = Lifecycle.Known.ACTIVE.code,
                                                lifecycleChangedAt = changed.changedAt,
                                            ),
                                    )
                                }
                            }
                        }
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
    }
