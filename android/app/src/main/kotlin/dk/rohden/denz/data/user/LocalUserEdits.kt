package dk.rohden.denz.data.user

import dk.rohden.denz.data.device.DevicePreferencesRepository
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.AutoFinishSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Duration
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LocalUserEdits
    @Inject
    constructor(
        user: LocalUserRepository,
        preferences: UserPreferencesRepository,
        internal val queue: LocalUserWriteQueue,
    ) {
        internal val name = NameEdits(queue, user.observe(), user::setDisplayName)
        internal val units =
            UnitEdits(queue, preferences.observe(), preferences::setWeightUnit, preferences::setDistanceUnit)
        internal val planning =
            PlanningEdits(
                queue,
                preferences.observe(),
                preferences::setPbMinRepsDefault,
                preferences::setRecoveryMode,
                preferences::setCrossProgramRecovery,
            )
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

internal class PlanningEdits(
    queue: LocalUserWriteQueue,
    observed: Flow<UserPreferences?>,
    private val writePbMinReps: suspend (Int) -> Unit,
    private val writeRecoveryMode: suspend (RecoveryMode) -> Unit,
    private val writeCrossProgramRecovery: suspend (Boolean) -> Unit,
) {
    private val edits =
        RoomEdits(
            queue,
            PlanningSelections(),
            observed.map {
                PlanningSelections(
                    it?.pbMinRepsDefault,
                    it?.recoveryMode,
                    it?.crossProgramRecovery,
                )
            },
        )
    val state = edits.state

    fun selectPbMinReps(reps: Int) =
        edits.submit(EditField.PB_MIN_REPS, { writePbMinReps(reps) }) { it.copy(pbMinRepsDefault = reps) }

    fun selectRecoveryMode(mode: RecoveryMode) =
        edits.submit(EditField.RECOVERY_MODE, { writeRecoveryMode(mode) }) { it.copy(recoveryMode = mode) }

    fun selectCrossProgramRecovery(enabled: Boolean) =
        edits.submit(EditField.CROSS_PROGRAM_RECOVERY, { writeCrossProgramRecovery(enabled) }) {
            it.copy(crossProgramRecovery = enabled)
        }
}

internal data class PlanningSelections(
    val pbMinRepsDefault: Int? = null,
    val recoveryMode: RecoveryMode? = null,
    val crossProgramRecovery: Boolean? = null,
)

internal data class AutoFinishSelections(
    val afterInactivity: Boolean? = null,
    val timeout: Duration? = null,
    val atMidnight: Boolean? = null,
    val onNewStart: Boolean? = null,
)

internal data class DeviceWorkoutSelections(
    val keepScreenOn: Boolean? = null,
    val setDoneHaptics: Boolean? = null,
    val restEndVibrate: Boolean? = null,
    val restEndSound: Boolean? = null,
)

/** The Workout settings: when workouts finish themselves, which syncs, and how this device behaves during one. */
internal class WorkoutSettingsEdits(
    queue: LocalUserWriteQueue,
    private val preferences: UserPreferencesRepository,
    private val device: DevicePreferencesRepository,
) {
    private val synced =
        RoomEdits(
            queue,
            AutoFinishSelections(),
            preferences.observe().map {
                val stored = it?.autoFinish ?: AutoFinishSettings()
                AutoFinishSelections(stored.afterInactivity, stored.timeout, stored.atMidnight, stored.onNewStart)
            },
        )
    private val local =
        RoomEdits(
            queue,
            DeviceWorkoutSelections(),
            device.observe().map {
                DeviceWorkoutSelections(
                    it.keepScreenOnDuringWorkouts,
                    it.setDoneHaptics,
                    it.restEndVibrate,
                    it.restEndSound,
                )
            },
        )
    val autoFinish = synced.state
    val deviceState = local.state

    fun selectAfterInactivity(enabled: Boolean) =
        synced.submit(
            EditField.AFTER_INACTIVITY,
            { preferences.setAutoFinish(AutoFinishChoice.AfterInactivity(enabled)) },
        ) {
            it.copy(afterInactivity = enabled)
        }

    fun selectTimeout(timeout: Duration) =
        synced.submit(EditField.TIMEOUT, {
            preferences.setAutoFinish(AutoFinishChoice.Timeout(timeout))
        }) { it.copy(timeout = timeout) }

    fun selectAtMidnight(enabled: Boolean) =
        synced.submit(EditField.AT_MIDNIGHT, { preferences.setAutoFinish(AutoFinishChoice.AtMidnight(enabled)) }) {
            it.copy(atMidnight = enabled)
        }

    fun selectOnNewStart(enabled: Boolean) =
        synced.submit(EditField.ON_NEW_START, { preferences.setAutoFinish(AutoFinishChoice.OnNewStart(enabled)) }) {
            it.copy(onNewStart = enabled)
        }

    fun selectKeepScreenOn(enabled: Boolean) =
        local.submit(EditField.KEEP_SCREEN_ON, { device.setKeepScreenOnDuringWorkouts(enabled) }) {
            it.copy(keepScreenOn = enabled)
        }

    fun selectSetDoneHaptics(enabled: Boolean) =
        local.submit(EditField.SET_DONE_HAPTICS, { device.setSetDoneHaptics(enabled) }) {
            it.copy(setDoneHaptics = enabled)
        }

    fun selectRestEndVibrate(enabled: Boolean) =
        local.submit(EditField.REST_END_VIBRATE, { device.setRestEndVibrate(enabled) }) {
            it.copy(restEndVibrate = enabled)
        }

    fun selectRestEndSound(enabled: Boolean) =
        local.submit(EditField.REST_END_SOUND, { device.setRestEndSound(enabled) }) {
            it.copy(restEndSound = enabled)
        }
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
    PB_MIN_REPS,
    RECOVERY_MODE,
    CROSS_PROGRAM_RECOVERY,
    AFTER_INACTIVITY,
    TIMEOUT,
    AT_MIDNIGHT,
    ON_NEW_START,
    KEEP_SCREEN_ON,
    SET_DONE_HAPTICS,
    REST_END_VIBRATE,
    REST_END_SOUND,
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
