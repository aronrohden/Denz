package dk.rohden.denz.data.user

import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LocalUserEdits
    @Inject
    constructor(
        user: LocalUserRepository,
        preferences: UserPreferencesRepository,
        @ApplicationScope applicationScope: CoroutineScope,
    ) {
        internal val queue = LocalUserWriteQueue(applicationScope)
        internal val name = NameEdits(queue, user.observe(), user::setDisplayName)
        internal val units =
            UnitEdits(queue, preferences.observe(), preferences::setWeightUnit, preferences::setDistanceUnit)
    }

internal class NameEdits(
    queue: LocalUserWriteQueue,
    observed: Flow<LocalUser?>,
    private val write: suspend (String?) -> Unit,
) {
    private val edits = RoomEdits(queue, null, observed.map { it?.displayName })
    val state = edits.state

    fun save(name: String?) = edits.submit(EditField.NAME, { write(name) }) { name }
}

internal data class UnitSelections(
    val weight: WeightUnit? = null,
    val distance: DistanceUnit? = null,
)

internal class UnitEdits(
    queue: LocalUserWriteQueue,
    observed: Flow<UserPreferences?>,
    private val writeWeight: suspend (WeightUnit) -> Unit,
    private val writeDistance: suspend (DistanceUnit) -> Unit,
) {
    private val edits =
        RoomEdits(queue, UnitSelections(), observed.map { UnitSelections(it?.weightUnit, it?.distanceUnit) })
    val state = edits.state

    fun selectWeight(unit: WeightUnit) =
        edits.submit(EditField.WEIGHT, { writeWeight(unit) }) { it.copy(weight = unit) }

    fun selectDistance(unit: DistanceUnit) =
        edits.submit(EditField.DISTANCE, { writeDistance(unit) }) { it.copy(distance = unit) }
}

// Keep identity so a fast rollback still wakes collectors that last saw the same confirmed value.
internal class EditState<T>(
    val value: T,
    val ready: Boolean = false,
)

private enum class EditField {
    NAME,
    WEIGHT,
    DISTANCE,
}

private class RoomEdits<T>(
    private val queue: LocalUserWriteQueue,
    initial: T,
    observed: Flow<T>,
) {
    private val mutableState = MutableStateFlow(EditState(initial))
    val state = mutableState.asStateFlow()

    private val lock = Any()
    private var confirmed = EditState(initial)
    private val pending = mutableMapOf<EditField, Change<T>>()
    private val readGeneration = MutableStateFlow(0L)

    init {
        queue.scope.launch {
            readGeneration.collectLatest { generation ->
                observed.collect { value ->
                    synchronized(lock) {
                        if (readGeneration.value == generation) {
                            confirmed = EditState(value, ready = true)
                            publish()
                        }
                    }
                }
            }
        }
    }

    fun submit(
        field: EditField,
        write: suspend () -> Unit,
        apply: (T) -> T,
    ) {
        synchronized(lock) {
            val change = Change(apply)
            pending[field] = change
            queue.enqueue {
                var written = false
                try {
                    write()
                    written = true
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    // Keep the last confirmed value if storage rejects the edit.
                } finally {
                    synchronized(lock) {
                        if (pending[field] === change) pending.remove(field)
                        if (written) {
                            confirmed = EditState(change.apply(confirmed.value), ready = confirmed.ready)
                            // An observation already in flight may predate this commit. Re-query Room
                            // so only a snapshot from after the commit can replace the confirmed value.
                            readGeneration.value += 1
                        }
                        publish()
                    }
                }
            }
            publish()
        }
    }

    private fun publish() {
        val shown = pending.values.fold(confirmed.value) { value, change -> change.apply(value) }
        mutableState.value = EditState(shown, ready = confirmed.ready)
    }

    private class Change<T>(
        val apply: (T) -> T,
    )
}

/** Enqueue on the caller's thread; the application scope drains accepted writes in FIFO order. */
internal class LocalUserWriteQueue(
    val scope: CoroutineScope,
) {
    private val lock = Any()
    private val writes = ArrayDeque<suspend () -> Unit>()
    private var draining = false

    fun enqueue(write: suspend () -> Unit) {
        val startDrain =
            synchronized(lock) {
                writes.addLast(write)
                if (draining) {
                    false
                } else {
                    draining = true
                    true
                }
            }
        if (startDrain) scope.launch { drain() }
    }

    private suspend fun drain() {
        try {
            while (true) {
                val write = synchronized(lock) { writes.removeFirstOrNull() } ?: break
                write()
            }
        } finally {
            val restart =
                synchronized(lock) {
                    draining = writes.isNotEmpty()
                    draining
                }
            if (restart) scope.launch { drain() }
        }
    }
}
