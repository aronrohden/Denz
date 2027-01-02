package dk.rohden.denz.data.progress

import android.database.sqlite.SQLiteException
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.progress.CompletedSet
import dk.rohden.denz.domain.progress.WorkoutAggregate
import dk.rohden.denz.domain.workout.SetValues
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.yield
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

private const val BATCH = 200
private const val STOP_MILLIS = 5_000L

/** The finished workouts added up, as far as they are read. */
data class AggregateSnapshot(
    /** Newest first. */
    val workouts: List<WorkoutAggregate>,
    /** Every workout dated on or after this is in [workouts]; null while that is not so for any date. */
    val coveredFrom: LocalDate?,
    val complete: Boolean,
) {
    fun covers(date: LocalDate): Boolean = complete || (coveredFrom != null && date >= coveredFrom)
}

/**
 * Keeps each finished workout added up in memory and reads only the new and changed ones again, the newest first.
 * Nothing is read while it is not observed.
 */
@Singleton
class WorkoutAggregateStore
    @Inject
    constructor(
        private val reader: ProgressSetReader,
        @ApplicationScope scope: CoroutineScope,
        @DefaultDispatcher dispatcher: CoroutineDispatcher,
    ) {
        private class Memo(
            val fingerprint: WorkoutFingerprint,
            val aggregate: WorkoutAggregate,
        )

        // Only the one collection of the fingerprints, on a single thread at a time, touches it.
        private val memos = mutableMapOf<String, Memo>()

        val snapshots: Flow<AggregateSnapshot> =
            reader
                .observeFingerprints()
                .conflate()
                .transform { readChanged(it) }
                .flowOn(dispatcher.limitedParallelism(1))
                // The last snapshot stays.
                .catch { if (it !is SQLiteException) throw it }
                .shareIn(scope, SharingStarted.WhileSubscribed(STOP_MILLIS), replay = 1)

        /** Reads everything once, so that it is there when it is first shown. */
        suspend fun warmUp() {
            snapshots.first { it.complete }
        }

        private suspend fun FlowCollector<AggregateSnapshot>.readChanged(fingerprints: List<WorkoutFingerprint>) {
            val ids = fingerprints.mapTo(mutableSetOf()) { it.id }
            memos.keys.retainAll(ids)
            val stale = fingerprints.filter { memos[it.id]?.fingerprint != it }
            if (stale.isEmpty()) emit(snapshot(fingerprints))
            stale.chunked(BATCH).forEach { batch ->
                val rows = reader.readSets(batch.map { it.id }).groupBy { it.workoutId }
                batch.forEach { memos[it.id] = Memo(it, aggregate(it, rows[it.id].orEmpty())) }
                emit(snapshot(fingerprints))
                yield()
            }
        }

        // A changed workout keeps its old sums until it is read again, so only an unread one leaves a gap.
        private fun snapshot(fingerprints: List<WorkoutFingerprint>): AggregateSnapshot {
            val (read, unread) = fingerprints.partition { it.id in memos }
            val workouts = read.map { memos.getValue(it.id).aggregate }
            if (unread.isEmpty()) return AggregateSnapshot(workouts, coveredFrom = null, complete = true)
            val newestUnread =
                unread.maxOf {
                    WorkoutAggregate
                        .of(
                            it.id,
                            it.startedAt,
                            it.zoneId,
                            emptyList(),
                        ).localDate
                }
            return AggregateSnapshot(workouts, coveredFrom = newestUnread.plusDays(1), complete = false)
        }

        private fun aggregate(
            fingerprint: WorkoutFingerprint,
            rows: List<ProgressSetRow>,
        ) = WorkoutAggregate.of(
            fingerprint.id,
            fingerprint.startedAt,
            fingerprint.zoneId,
            rows.map {
                CompletedSet(
                    it.exerciseId,
                    it.optionId,
                    TrackingType.fromCode(it.trackingType),
                    WeightConvention.fromCode(it.convention),
                    SetKind.fromCode(it.kind),
                    SetValues(it.reps, it.weightKg, it.durationSeconds, it.distanceM),
                )
            },
        )
    }
