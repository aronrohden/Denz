package dk.rohden.denz.home.ui

import android.os.LocaleList
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.R
import dk.rohden.denz.data.device.DevicePreferences
import dk.rohden.denz.data.device.DevicePreferencesRepository
import dk.rohden.denz.data.user.DisplayNameResult
import dk.rohden.denz.data.user.LocalUser
import dk.rohden.denz.data.user.LocalUserRepository
import dk.rohden.denz.data.user.UserPreferences
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.data.user.validateDisplayName
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.units.defaultUnitsFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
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

@HiltViewModel
class HomeViewModel internal constructor(
    private val stores: HomeStores,
    @ApplicationScope applicationScope: CoroutineScope,
    initialUnits: UnitDefaults = UnitDefaults(WeightUnit.KG, DistanceUnit.KM),
    observationScope: CoroutineScope? = null,
) : ViewModel() {
    @Inject
    constructor(
        localUser: LocalUserRepository,
        preferences: UserPreferencesRepository,
        device: DevicePreferencesRepository,
        @ApplicationScope applicationScope: CoroutineScope,
    ) : this(
        stores = RepositoryHomeStores(localUser, preferences, device),
        applicationScope = applicationScope,
        initialUnits = defaultUnitsFor(LocaleList.getDefault()[0].country),
    )

    private val mutableUiState =
        MutableStateFlow(
            HomeUiState(
                welcome =
                    WelcomeUiState(weightUnit = initialUnits.weightUnit, distanceUnit = initialUnits.distanceUnit),
            ),
        )
    val uiState: StateFlow<HomeUiState> = mutableUiState.asStateFlow()

    private val lock = Any()
    private var lastPromptId = 0L
    private var undoableRemoval: UndoableRemoval? = null

    private var storesReady = false
    private val name = OptimisticValue<String?>(null)
    private val weightUnit = OptimisticValue(initialUnits.weightUnit)
    private val distanceUnit = OptimisticValue(initialUnits.distanceUnit)
    private val handled = OptimisticValue(false)
    private val writes = Channel<WelcomeWrite>(Channel.UNLIMITED)

    init {
        (observationScope ?: viewModelScope).launch {
            combine(
                stores.observeUser(),
                stores.observePreferences(),
                stores.observeDevice(),
            ) { user, preferences, device -> Triple(user, preferences, device) }
                .collect { (user, preferences, device) ->
                    synchronized(lock) {
                        storesReady = true
                        name.observed(user?.displayName)
                        weightUnit.observed(preferences?.weightUnit ?: initialUnits.weightUnit)
                        distanceUnit.observed(preferences?.distanceUnit ?: initialUnits.distanceUnit)
                        handled.observed(device.welcomeCardHandled)
                        publishWelcome()
                    }
                }
        }
        applicationScope.launch {
            for (write in writes) perform(write)
        }
    }

    fun removeRow(id: Int): Unit =
        synchronized(lock) {
            val state = mutableUiState.value
            val index = state.rows.indexOfFirst { it.id == id }
            if (index < 0) return
            val prompt = UndoPrompt(++lastPromptId, R.string.home_row_removed, id.toString())
            undoableRemoval = UndoableRemoval(prompt.id, state.rows[index], index)
            mutableUiState.value =
                state.copy(
                    rows = state.rows.filterIndexed { position, _ -> position != index },
                    undoPrompt = prompt,
                )
        }

    fun undoRemoval(promptId: Long): Unit =
        synchronized(lock) {
            val removal = undoableRemoval?.takeIf { it.promptId == promptId } ?: return
            val state = mutableUiState.value
            undoableRemoval = null
            mutableUiState.value =
                state.copy(
                    rows = state.rows.toMutableList().apply { add(removal.index, removal.row) },
                    undoPrompt = null,
                )
        }

    fun undoPromptHandled(promptId: Long) =
        synchronized(lock) {
            val state = mutableUiState.value
            if (state.undoPrompt?.id == promptId) mutableUiState.value = state.copy(undoPrompt = null)
        }

    fun restoreRows() =
        synchronized(lock) {
            undoableRemoval = null
            mutableUiState.update { it.copy(rows = HomeUiState().rows, undoPrompt = null) }
        }

    fun saveDisplayName(input: String): DisplayNameResult {
        val result = validateDisplayName(input)
        if (result is DisplayNameResult.Accepted) {
            synchronized(lock) {
                name.request(result.displayName)
                publishWelcome()
            }
            writes.trySend(WelcomeWrite.Name(result.displayName))
        }
        return result
    }

    fun selectWeightUnit(unit: WeightUnit) {
        synchronized(lock) {
            weightUnit.request(unit)
            publishWelcome()
        }
        writes.trySend(WelcomeWrite.Weight(unit))
    }

    fun selectDistanceUnit(unit: DistanceUnit) {
        synchronized(lock) {
            distanceUnit.request(unit)
            publishWelcome()
        }
        writes.trySend(WelcomeWrite.Distance(unit))
    }

    fun markWelcomeHandled() {
        synchronized(lock) {
            if (handled.shown) return
            handled.request(true)
            publishWelcome()
        }
        writes.trySend(WelcomeWrite.Handled)
    }

    override fun onCleared() {
        writes.close()
    }

    private suspend fun perform(write: WelcomeWrite) {
        val written =
            try {
                when (write) {
                    is WelcomeWrite.Name -> stores.setDisplayName(write.value)
                    is WelcomeWrite.Weight -> stores.setWeightUnit(write.value)
                    is WelcomeWrite.Distance -> stores.setDistanceUnit(write.value)
                    WelcomeWrite.Handled -> stores.setWelcomeCardHandled(true)
                }
                true
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                false
            }
        synchronized(lock) {
            when (write) {
                is WelcomeWrite.Name -> name.finished(write.value, written)
                is WelcomeWrite.Weight -> weightUnit.finished(write.value, written)
                is WelcomeWrite.Distance -> distanceUnit.finished(write.value, written)
                WelcomeWrite.Handled -> handled.finished(true, written)
            }
            publishWelcome()
        }
    }

    private fun publishWelcome() {
        val displayName = name.shown
        mutableUiState.update {
            it.copy(
                welcome =
                    WelcomeUiState(
                        cardVisible = storesReady && !handled.shown && displayName == null,
                        displayName = displayName,
                        weightUnit = weightUnit.shown,
                        distanceUnit = distanceUnit.shown,
                    ),
            )
        }
    }

    private class UndoableRemoval(
        val promptId: Long,
        val row: SampleRow,
        val index: Int,
    )
}

private sealed interface WelcomeWrite {
    data class Name(
        val value: String?,
    ) : WelcomeWrite

    data class Weight(
        val value: WeightUnit,
    ) : WelcomeWrite

    data class Distance(
        val value: DistanceUnit,
    ) : WelcomeWrite

    data object Handled : WelcomeWrite
}

private class OptimisticValue<T>(
    private var stored: T,
) {
    private var requested: T = stored
    private var pending = 0

    val shown: T get() = if (pending > 0) requested else stored

    fun observed(value: T) {
        stored = value
    }

    fun request(value: T) {
        requested = value
        pending += 1
    }

    fun finished(
        value: T,
        written: Boolean,
    ) {
        if (written) stored = value
        pending -= 1
    }
}
