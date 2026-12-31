package dk.rohden.denz.data.workout

import androidx.room.withTransaction
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.unlessWriteFails
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.domain.workout.AutoFinish
import dk.rohden.denz.domain.workout.ContinueHere
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutEdit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import java.time.Clock
import java.time.Instant
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The single writer of workout rows. Writes run one at a time in the order they were made, each in one transaction.
 * The result is false when storage rejected the write.
 */
@Singleton
class WorkoutWriter
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val queue: LocalUserWriteQueue,
        private val clock: Clock,
    ) {
        private val sequences = AtomicLong()

        /** Numbers the writes in the order they are made. */
        fun nextSequence(): Long = sequences.incrementAndGet()

        /**
         * The number of the last write inside a committed transaction. A reader that reads it in a transaction of its
         * own knows which writes its rows include.
         */
        @Volatile
        var committed: Long = 0
            private set

        fun insert(
            workout: Workout,
            sequence: Long,
        ): Deferred<Boolean> =
            enqueue(sequence) {
                val now = clock.instant()
                database.workoutDao().insert(workout.toLogEntity(now))
                database.workoutDao().insertExercises(workout.exercises.map { it.toEntity(workout.id, now) })
                database.workoutDao().insertSets(
                    workout.exercises.flatMap { entry -> entry.sets.map { it.toEntity(workout.id, entry.id, now) } },
                )
            }

        /** Applies [edit] made at [at] to the stored workout and writes what it changed. */
        fun write(
            workoutId: String,
            edit: WorkoutEdit,
            at: Instant,
            sequence: Long,
        ): Deferred<Boolean> =
            enqueue(sequence) {
                val rows = database.workoutDao().findIncludingDeleted(workoutId) ?: return@enqueue
                val before = rows.toWorkout()
                val after = edit.apply(before, at)
                if (after != before) {
                    store(rows, before, after, stampTime(edit, before, at))
                    if (edit is ContinueHere) database.workoutDao().restampActive(workoutId, at)
                }
            }

        // An automatic finish counts as made at the last action this device knows of, so that what another device did
        // later wins over it. A takeover counts as made when it was chosen.
        private fun stampTime(
            edit: WorkoutEdit,
            before: Workout,
            at: Instant,
        ): Instant =
            when (edit) {
                is AutoFinish -> before.lastActivityAt
                is ContinueHere -> at
                else -> clock.instant()
            }

        private suspend fun store(
            rows: WorkoutRows,
            before: Workout,
            after: Workout,
            now: Instant,
        ) {
            storeExercises(rows, before, after, now)
            storeSets(rows, before, after, now)
            var log = rows.log.changed(before.toLogEntity(now), after.toLogEntity(now), now) ?: rows.log
            if (before.discardedAt != after.discardedAt) {
                val discardedAt = after.discardedAt?.let { rows.afterEarlierDeletions(it) }
                storeDeletion(rows, discardedAt, now)
                log = log.deletedSince(discardedAt, now)
            }
            if (log != rows.log) database.workoutDao().update(log)
        }

        private suspend fun storeExercises(
            rows: WorkoutRows,
            before: Workout,
            after: Workout,
            now: Instant,
        ) {
            val old = before.exercises.associate { it.id to it.toEntity(before.id, now) }
            val new = after.exercises.associate { it.id to it.toEntity(after.id, now) }
            val stored = rows.exercises.associateBy { it.id }
            val inserted = new.filterKeys { it !in stored }.values.toList()
            val updated =
                stored.values.mapNotNull { row ->
                    val was = old[row.id]
                    val becomes = new[row.id]
                    when {
                        was != null && becomes != null -> row.changed(was, becomes, now)
                        was != null -> row.deletedSince(now, now)
                        becomes != null -> row.deletedSince(null, now).let { it.changed(it, becomes, now) ?: it }
                        else -> null
                    }
                }
            if (inserted.isNotEmpty()) database.workoutDao().insertExercises(inserted)
            if (updated.isNotEmpty()) database.workoutDao().updateExercises(updated)
        }

        private suspend fun storeSets(
            rows: WorkoutRows,
            before: Workout,
            after: Workout,
            now: Instant,
        ) {
            val old = before.setEntities(now)
            val new = after.setEntities(now)
            val stored = rows.sets.associateBy { it.id }
            val inserted = new.filterKeys { it !in stored }.values.toList()
            val updated =
                stored.values.mapNotNull { row ->
                    val was = old[row.id]
                    val becomes = new[row.id]
                    when {
                        was != null && becomes != null -> row.changed(was, becomes, now)
                        was != null -> row.deletedSince(now, now)
                        becomes != null -> row.deletedSince(null, now).let { it.changed(it, becomes, now) ?: it }
                        else -> null
                    }
                }
            if (inserted.isNotEmpty()) database.workoutDao().insertSets(inserted)
            if (updated.isNotEmpty()) database.workoutDao().updateSets(updated)
        }

        /** The rows that go with the workout get its deletion time, so restoring it brings back exactly those. */
        private suspend fun storeDeletion(
            rows: WorkoutRows,
            discardedAt: Instant?,
            now: Instant,
        ) {
            val current = checkNotNull(database.workoutDao().findIncludingDeleted(rows.log.id))
            val from = if (discardedAt == null) rows.log.deletedAt else null
            database.workoutDao().updateExercises(
                current.exercises.filter { it.deletedAt == from }.map { it.deletedSince(discardedAt, now) },
            )
            database.workoutDao().updateSets(
                current.sets.filter { it.deletedAt == from }.map { it.deletedSince(discardedAt, now) },
            )
        }

        /** A time no row was deleted at, so that it tells the rows of a discard from those removed before it. */
        private fun WorkoutRows.afterEarlierDeletions(at: Instant): Instant {
            val latest = (exercises.mapNotNull { it.deletedAt } + sets.mapNotNull { it.deletedAt }).maxOrNull()
            return if (latest == null || at > latest) at else latest.plusMillis(1)
        }

        private fun Workout.setEntities(now: Instant): Map<String, WorkoutSetEntity> =
            exercises
                .flatMap { entry -> entry.sets.map { it.toEntity(id, entry.id, now) } }
                .associateBy { it.id }

        private fun enqueue(
            sequence: Long,
            write: suspend () -> Unit,
        ): Deferred<Boolean> {
            val result = CompletableDeferred<Boolean>()
            queue.enqueue {
                val written =
                    unlessWriteFails {
                        database.withTransaction {
                            write()
                            committed = sequence
                        }
                    }
                result.complete(written != null)
            }
            return result
        }
    }

/** Stamps the active state and the pending sets with [at], so that they win over an earlier finish elsewhere. */
private suspend fun WorkoutDao.restampActive(
    workoutId: String,
    at: Instant,
) {
    val rows = checkNotNull(findIncludingDeleted(workoutId))
    update(rows.log.restampedActive(at))
    updateSets(
        rows.sets
            .filter { it.deletedAt == null && it.status == SetStatus.Known.PENDING.code }
            .map { it.restampedStatus(at) },
    )
}
