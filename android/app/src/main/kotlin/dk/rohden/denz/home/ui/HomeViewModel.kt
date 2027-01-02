package dk.rohden.denz.home.ui

import android.os.LocaleList
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.device.DevicePreferences
import dk.rohden.denz.data.device.DevicePreferencesRepository
import dk.rohden.denz.data.schedule.ScheduleSnapshot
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
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.units.defaultUnitsFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.Locale
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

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

private const val SELECTED_VIEW_KEY = "home_view"

/** Until the screen has told how the region writes dates and times. */
private val INITIAL_FORMATS get() = HomeFormats(Locale.getDefault(), "EEE d MMM y", "HH:mm")

@HiltViewModel
class HomeViewModel internal constructor(
    private val stores: HomeStores,
    private val workouts: HomeWorkouts,
    private val schedule: HomeSchedule,
    private val savedState: SavedStateHandle,
    private val writes: LocalUserWriteQueue,
    private val name: NameEdits,
    private val units: UnitEdits,
    private val initialUnits: UnitDefaults,
    private val observationScope: CoroutineScope? = null,
    /** Where the cards are put together. */
    private val computation: CoroutineContext = EmptyCoroutineContext,
) : ViewModel() {
    internal constructor(
        stores: HomeStores,
        applicationScope: CoroutineScope,
        workouts: HomeWorkouts,
        schedule: HomeSchedule,
        savedState: SavedStateHandle,
        initialUnits: UnitDefaults = UnitDefaults(WeightUnit.KG, DistanceUnit.KM),
        observationScope: CoroutineScope? = null,
        queue: LocalUserWriteQueue = LocalUserWriteQueue(applicationScope),
        computation: CoroutineContext = EmptyCoroutineContext,
    ) : this(
        stores,
        workouts,
        schedule,
        savedState,
        queue,
        NameEdits(queue, stores.observeUser(), stores::setDisplayName),
        UnitEdits(queue, stores.observePreferences(), stores::setWeightUnit, stores::setDistanceUnit),
        initialUnits,
        observationScope,
        computation,
    )

    @Inject
    internal constructor(
        localUser: LocalUserRepository,
        preferences: UserPreferencesRepository,
        device: DevicePreferencesRepository,
        edits: LocalUserEdits,
        workouts: StoreHomeWorkouts,
        schedule: StoreHomeSchedule,
        savedState: SavedStateHandle,
        @DefaultDispatcher dispatcher: CoroutineDispatcher,
    ) : this(
        stores = RepositoryHomeStores(localUser, preferences, device),
        workouts = workouts,
        schedule = schedule,
        savedState = savedState,
        writes = edits.queue,
        name = edits.name,
        units = edits.units,
        initialUnits = defaultUnitsFor(LocaleList.getDefault()[0].country),
        computation = dispatcher.limitedParallelism(1),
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

    /** Null until the welcome card's inputs have been read. */
    private val welcomeShown = MutableStateFlow<Boolean?>(null)
    private val snapshot = MutableStateFlow<ScheduleSnapshot?>(null)
    private val formats = MutableStateFlow(INITIAL_FORMATS)

    private val scope get() = observationScope ?: viewModelScope

    internal val reviews = HomeReviews(workouts, scope)
    internal val starts = HomeStarts(schedule, scope, mutableUiState, snapshot::value)

    internal val missed = HomeMissed(schedule.actions, scope, mutableUiState, snapshot::value)

    val formatIn: (HomeFormats) -> Unit = { formats.value = it }

    /** The id of the workout whose log shows the given log. */
    val logDestination: (String) -> String? = schedule::logDestination

    val elapsedMillis: (Instant) -> Long = workouts::elapsedMillis
    val restMillisLeft: (RestTimer) -> Long = workouts::restMillisLeft

    init {
        scope.launch {
            workouts.observeActive().catch {}.collect { active ->
                mutableUiState.update {
                    // The bridge has reported the started workout, so Start is free again once it ends.
                    it.copy(workoutLive = active != null, starting = it.starting && active == null)
                }
            }
        }
        // A failed read of the schedule or the live workout leaves what was last shown.
        scope.launch(computation) {
            schedule.observeSchedule().catch {}.collect { snapshot.value = it }
        }
        scope.launch {
            currentState().flowOn(computation).conflate().collect { current ->
                mutableUiState.update { it.copy(current = current) }
            }
        }
        scope.launch {
            reviews.writeFailed.collect { failed -> mutableUiState.update { it.copy(writeFailed = failed) } }
        }
        scope.launch {
            schedule.actions.undoPrompt.collect { prompt -> mutableUiState.update { it.copy(undoPrompt = prompt) } }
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

    private fun currentState(): Flow<CurrentState> {
        val active = workouts.activeCard().catch {}
        val liveWorkoutId = workouts.observeActive().map { it?.workoutId }.catch {}
        val cards = schedule.cards(snapshot.filterNotNull(), liveWorkoutId, formats, workouts::observeExercises)
        val notes = reviews.notes.catch { emit(emptyList()) }
        return combine(active, notes, welcomeShown.filterNotNull(), cards) { workout, reviewNotes, welcome, planned ->
            CurrentState.Loaded(
                activeWorkout = workout,
                reviewNotes = reviewNotes,
                todayCards = planned.today,
                nextUp = planned.nextUp,
                noActiveProgram = planned.noActiveProgram,
                standaloneMissed = planned.standaloneMissed,
                otherCards = listOfNotNull(OtherCard.Welcome.takeIf { welcome }),
            )
        }.distinctUntilChanged()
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

    fun writeFailureShown() {
        reviews.writeFailureShown()
        mutableUiState.update { it.copy(scheduleWriteFailed = false) }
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
        // After the state, so that the Current view has the card from the moment it has loaded.
        if (name.ready && units.ready && storedHandled != null) welcomeShown.value = showCard
    }
}
