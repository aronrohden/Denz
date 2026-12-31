package dk.rohden.denz.data.workout

import androidx.room.withTransaction
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutEdit
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * A workout of the log as it is edited, apart from the active one of this install. Edits show at once and are written
 * behind the screen. Stored rows that arrive, such as from sync, get the writes they do not yet include applied on top.
 */
class LoggedWorkout internal constructor(
    private val database: DenzDatabase,
    private val writer: WorkoutWriter,
    private val clock: Clock,
    private val id: String,
) {
    private val stored = MutableStateFlow(Reading())
    private val pending = MutableStateFlow<List<Pending>>(emptyList())
    private val written = MutableStateFlow(0)
    private val failed = MutableStateFlow(false)

    /** True from a rejected write until [writeFailureShown]. */
    val writeFailed = failed.asStateFlow()

    /** What [workout] shows now, with the edit that was just made; null before it is collected. */
    val current: Workout? get() = shown(stored.value, pending.value)

    /** Null once the workout is discarded. */
    val workout: Flow<Workout?> =
        combine(
            // A write that changed nothing invalidates nothing, so every write is also followed by a reading.
            combine(
                database.invalidationTracker.createFlow("workout_log", "workout_exercise", "workout_set"),
                written,
            ) { _, _ -> }.map {
                database
                    .withTransaction {
                        Reading(writer.committed, database.workoutDao().findIncludingDeleted(id)?.toWorkout())
                    }.also { stored.value = it }
            },
            pending,
            ::shown,
        ).distinctUntilChanged()

    private fun shown(
        reading: Reading,
        edits: List<Pending>,
    ): Workout? =
        edits
            .filter { it.sequence > reading.committed }
            .fold(reading.workout) { workout, entry -> workout?.let { entry.edit.apply(it, entry.at) } }
            ?.takeIf { it.discardedAt == null }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun apply(edit: WorkoutEdit) {
        val entry = Pending(writer.nextSequence(), edit, clock.instant().truncatedTo(ChronoUnit.MILLIS))
        pending.update { it + entry }
        val result = writer.write(id, edit, entry.at, entry.sequence)
        result.invokeOnCompletion {
            if (!result.getCompleted()) {
                pending.update { it - entry }
                failed.value = true
            }
            written.update { it + 1 }
        }
    }

    fun writeFailureShown() {
        failed.value = false
    }

    private data class Reading(
        val committed: Long = 0,
        val workout: Workout? = null,
    )

    private class Pending(
        val sequence: Long,
        val edit: WorkoutEdit,
        val at: Instant,
    )
}
