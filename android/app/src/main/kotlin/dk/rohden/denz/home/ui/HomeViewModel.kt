package dk.rohden.denz.home.ui

import android.os.LocaleList
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.R
import dk.rohden.denz.data.device.DevicePreferences
import dk.rohden.denz.data.device.DevicePreferencesRepository
import dk.rohden.denz.data.user.DisplayNameResult
import dk.rohden.denz.data.user.LocalUser
import dk.rohden.denz.data.user.LocalUserEdits
import dk.rohden.denz.data.user.LocalUserRepository
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.data.user.NameEdits
import dk.rohden.denz.data.user.UnitEdits
import dk.rohden.denz.data.user.UserPreferences
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.data.user.validateDisplayName
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.data.workout.WorkoutStarter
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.units.defaultUnitsFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

internal interface HomeStores {
    fun observeUser(): Flow<LocalUser?>

    fun observePreferences(): Flow<UserPreferences?>

    fun observeDevice(): Flow<DevicePreferences>

    suspend fun setDisplayName(displayName: String?)

    suspend fun setWeightUnit(weightUnit: WeightUnit)

    suspend fun setDistanceUnit(distanceUnit: DistanceUnit)

    suspend fun setWelcomeCardHandled(handled: Boolean)
}

internal class RepositoryHomeStores(
    private val localUser: LocalUserRepository,
    private val preferences: UserPreferencesRepository,
    private val device: DevicePreferencesRepository,
) : HomeStores {
    override fun observeUser(): Flow<LocalUser?> = localUser.observe()

    override fun observePreferences(): Flow<UserPreferences?> = preferences.observe()

    override fun observeDevice(): Flow<DevicePreferences> = device.observe()

    override suspend fun setDisplayName(displayName: String?) = localUser.setDisplayName(displayName)

    override suspend fun setWeightUnit(weightUnit: WeightUnit) = preferences.setWeightUnit(weightUnit)

    override suspend fun setDistanceUnit(distanceUnit: DistanceUnit) = preferences.setDistanceUnit(distanceUnit)

    override suspend fun setWelcomeCardHandled(handled: Boolean) = device.setWelcomeCardHandled(handled)
}

internal interface HomeWorkouts {
    /** Emits only once it is known whether this install has a live workout. */
    fun observeLive(): Flow<Boolean>

    /** The new workout's id, or null when it was refused. */
    suspend fun startQuick(): String?
}

internal class StoreHomeWorkouts(
    private val store: ActiveWorkoutStore,
    private val starter: WorkoutStarter,
) : HomeWorkouts {
    override fun observeLive(): Flow<Boolean> =
        flow {
            store.ensureLoaded()
            emitAll(store.active.map { it != null }.distinctUntilChanged())
        }

    override suspend fun startQuick(): String? = starter.startQuick()
}

private const val SELECTED_VIEW_KEY = "home_view"

@HiltViewModel
class HomeViewModel internal constructor(
    private val stores: HomeStores,
    private val workouts: HomeWorkouts,
    private val savedState: SavedStateHandle,
    private val writes: LocalUserWriteQueue,
    private val name: NameEdits,
    private val units: UnitEdits,
    private val initialUnits: UnitDefaults,
    private val observationScope: CoroutineScope? = null,
) : ViewModel() {
    internal constructor(
        stores: HomeStores,
        applicationScope: CoroutineScope,
        workouts: HomeWorkouts,
        savedState: SavedStateHandle,
        initialUnits: UnitDefaults = UnitDefaults(WeightUnit.KG, DistanceUnit.KM),
        observationScope: CoroutineScope? = null,
        queue: LocalUserWriteQueue = LocalUserWriteQueue(applicationScope),
    ) : this(
        stores,
        workouts,
        savedState,
        queue,
        NameEdits(queue, stores.observeUser(), stores::setDisplayName),
        UnitEdits(queue, stores.observePreferences(), stores::setWeightUnit, stores::setDistanceUnit),
        initialUnits,
        observationScope,
    )

    @Inject
    constructor(
        localUser: LocalUserRepository,
        preferences: UserPreferencesRepository,
        device: DevicePreferencesRepository,
        edits: LocalUserEdits,
        activeWorkout: ActiveWorkoutStore,
        starter: WorkoutStarter,
        savedState: SavedStateHandle,
    ) : this(
        stores = RepositoryHomeStores(localUser, preferences, device),
        workouts = StoreHomeWorkouts(activeWorkout, starter),
        savedState = savedState,
        writes = edits.queue,
        name = edits.name,
        units = edits.units,
        initialUnits = defaultUnitsFor(LocaleList.getDefault()[0].country),
    )

    private val mutableUiState =
        MutableStateFlow(
            HomeUiState(
                selectedView = savedState[SELECTED_VIEW_KEY] ?: HomeView.CURRENT,
                welcome =
                    WelcomeUiState(weightUnit = initialUnits.weightUnit, distanceUnit = initialUnits.distanceUnit),
            ),
        )
    val uiState: StateFlow<HomeUiState> = mutableUiState.asStateFlow()

    private val lock = Any()

    private var storedHandled: Boolean? = null
    private var handlingWelcome = false

    private val scope get() = observationScope ?: viewModelScope

    init {
        scope.launch {
            workouts.observeLive().collect { live -> mutableUiState.update { it.copy(workoutLive = live) } }
        }
        scope.launch {
            combine(name.state, units.state) { _, _ -> Unit }.collect {
                synchronized(lock) { publishWelcome() }
            }
        }
        scope.launch {
            stores.observeDevice().collect { device ->
                synchronized(lock) {
                    storedHandled = device.welcomeCardHandled
                    publishWelcome()
                }
            }
        }
    }

    fun selectView(view: HomeView) {
        savedState[SELECTED_VIEW_KEY] = view
        mutableUiState.update { it.copy(selectedView = view) }
    }

    fun startEmpty() {
        scope.launch {
            // A refused second tap must not take back the first tap's workout.
            val id = workouts.startQuick() ?: return@launch
            mutableUiState.update { it.copy(startedWorkoutId = id) }
        }
    }

    fun startedWorkoutOpened() {
        mutableUiState.update { it.copy(startedWorkoutId = null) }
    }

    fun saveDisplayName(input: String): DisplayNameResult {
        val result = validateDisplayName(input)
        if (result is DisplayNameResult.Accepted) {
            name.save(result.displayName)
            synchronized(lock) { publishWelcome() }
        }
        return result
    }

    fun selectWeightUnit(unit: WeightUnit) {
        units.selectWeight(unit)
        synchronized(lock) { publishWelcome() }
    }

    fun selectDistanceUnit(unit: DistanceUnit) {
        units.selectDistance(unit)
        synchronized(lock) { publishWelcome() }
    }

    fun markWelcomeHandled() {
        synchronized(lock) {
            if (handlingWelcome || storedHandled == true) return
            handlingWelcome = true
            publishWelcome()
            writes.enqueue { saveWelcomeHandled() }
        }
    }

    private suspend fun saveWelcomeHandled() {
        var written = false
        try {
            stores.setWelcomeCardHandled(true)
            written = true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // Keep the card available when the update cannot be saved.
        } finally {
            synchronized(lock) {
                if (written) storedHandled = true
                handlingWelcome = false
                publishWelcome()
            }
        }
    }

    private fun publishWelcome() {
        val name = name.state.value
        val units = units.state.value
        val showCard = name.ready && units.ready && storedHandled == false && !handlingWelcome && name.value == null
        mutableUiState.update {
            it.copy(
                welcome =
                    WelcomeUiState(
                        cardVisible = showCard,
                        displayName = name.value,
                        weightUnit = units.value.weight ?: initialUnits.weightUnit,
                        distanceUnit = units.value.distance ?: initialUnits.distanceUnit,
                    ),
            )
        }
    }
}
