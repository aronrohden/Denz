package dk.rohden.denz.data.workout

import androidx.room.withTransaction
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.domain.workout.ActiveWorkoutSnapshot
import dk.rohden.denz.domain.workout.ContinueHere
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutEdit
import dk.rohden.denz.domain.workout.WorkoutEvent
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.domain.workout.event
import dk.rohden.denz.domain.workout.snapshot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton

private const val BUFFERED_EVENTS = 64

/**
 * The active workout of this install. Edits show at once and are written behind the screen. Stored rows that arrive,
 * such as from sync, get the writes they do not yet include applied on top.
 */
@Singleton
class ActiveWorkoutStore
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val writer: WorkoutWriter,
        private val installId: InstallId,
        private val clock: Clock,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        private val state = MutableStateFlow<Workout?>(null)
        private val published = MutableStateFlow<ActiveWorkoutSnapshot?>(null)
        private val happened =
            MutableSharedFlow<WorkoutEvent>(
                extraBufferCapacity = BUFFERED_EVENTS,
                onBufferOverflow = BufferOverflow.DROP_OLDEST,
            )
        private val failed = MutableStateFlow(false)
        private val loaded = CompletableDeferred<Unit>()
        private val refreshRequests = Channel<Unit>(Channel.CONFLATED)

        // Only touched on the main thread.
        private var observing = false

        /** The workout the last start or reading was about, which an undo may still be for. */
        private var trackedId: String? = null
        private var stored: Workout? = null
        private var thisInstall: String? = null
        private val pending = ArrayDeque<Pending>()

        val workout: StateFlow<Workout?> = state.asStateFlow()

        /** [workout] for other features. Call [ensureLoaded] first where no screen is open. */
        val active: StateFlow<ActiveWorkoutSnapshot?> = published.asStateFlow()

        /** Told after an edit shows. A slow collector loses the oldest events and never delays logging. */
        val events: SharedFlow<WorkoutEvent> = happened.asSharedFlow()

        /** True from a rejected write until [writeFailureShown]. */
        val writeFailed: StateFlow<Boolean> = failed.asStateFlow()

        /** Returns once [workout] reflects storage, so that code without a screen can apply an edit. */
        suspend fun ensureLoaded() {
            withContext(Dispatchers.Main.immediate) { observe() }
            loaded.await()
        }

        /** Reads storage now, so that [workout] includes what was committed before this call. */
        suspend fun reload() {
            ensureLoaded()
            refresh()
        }

        /** Shows a new workout at once and stores it. The caller has checked that none is active. */
        suspend fun start(workout: Workout): Deferred<Boolean> =
            withContext(Dispatchers.Main.immediate) {
                observe()
                trackedId = workout.id
                enqueue({ workout }) { writer.insert(workout, it) }
            }

        /** Makes [other], active on another install, this one's. The caller has checked that none is active. */
        suspend fun takeOver(other: Workout) {
            val edit = ContinueHere(installId.get())
            withContext(Dispatchers.Main.immediate) {
                observe()
                trackedId = other.id
                val at = clock.instant().truncatedTo(ChronoUnit.MILLIS)
                enqueue({ edit.apply(it?.takeIf { current -> current.id == other.id } ?: other, at) }) {
                    writer.write(other.id, edit, at, it)
                }
            }
        }

        /** Applies [edit] to the active workout, or to the one it was last applied to. Call on the main thread. */
        fun apply(edit: WorkoutEdit) {
            val id = state.value?.id ?: trackedId ?: return
            val at = clock.instant().truncatedTo(ChronoUnit.MILLIS)
            val event = state.value?.event(edit, at)
            enqueue({ it?.takeIf { current -> current.id == id }?.let { current -> edit.apply(current, at) } ?: it }) {
                writer.write(id, edit, at, it)
            }
            event?.let(happened::tryEmit)
        }

        fun writeFailureShown() {
            failed.value = false
        }

        private fun enqueue(
            change: (Workout?) -> Workout?,
            write: (Long) -> Deferred<Boolean>,
        ): Deferred<Boolean> {
            val entry = Pending(writer.nextSequence(), change)
            pending.addLast(entry)
            publish()
            val result = write(entry.sequence)
            scope.launch {
                val written = result.await()
                if (!written) {
                    withContext(Dispatchers.Main.immediate) {
                        pending.remove(entry)
                        failed.value = true
                        publish()
                    }
                }
                // A write that changed nothing invalidates nothing, so the pending entry is dropped by this reading.
                refreshRequests.send(Unit)
            }
            return result
        }

        private fun observe() {
            if (observing) return
            observing = true
            scope.launch {
                merge(
                    database.invalidationTracker.createFlow("workout_log", "workout_exercise", "workout_set").map { },
                    refreshRequests.receiveAsFlow(),
                ).collect { refresh() }
            }
        }

        private suspend fun refresh() {
            // Not made here: every process reads the store, and none needs to write before there is a workout.
            val install = installId.find()
            val tracked = withContext(Dispatchers.Main.immediate) { trackedId }
            val (committed, rows) =
                database.withTransaction {
                    val dao = database.workoutDao()
                    writer.committed to
                        (install?.let { dao.findActive(it) } ?: tracked?.let { dao.findIncludingDeleted(it) })
                }
            withContext(Dispatchers.Main.immediate) {
                thisInstall = install
                stored = rows?.toWorkout()
                // A start made while reading keeps its own id.
                if (trackedId == tracked) trackedId = stored?.id ?: trackedId
                pending.removeAll { it.sequence <= committed }
                publish()
                loaded.complete(Unit)
            }
        }

        private fun publish() {
            val current = pending.fold(stored) { workout, entry -> entry.change(workout) }
            val shown = current?.takeIf { it.isActiveHere() }
            state.value = shown
            published.value = shown?.snapshot()
        }

        /** Not one that was continued on another install, which is read for as long as it is tracked. */
        private fun Workout.isActiveHere(): Boolean =
            state == WorkoutState.Known.ACTIVE &&
                discardedAt == null &&
                (thisInstall == null || ownerInstallId == thisInstall)

        private class Pending(
            val sequence: Long,
            val change: (Workout?) -> Workout?,
        )
    }
