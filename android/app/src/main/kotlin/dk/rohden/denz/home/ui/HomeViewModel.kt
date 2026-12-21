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
import dk.rohden.denz.data.user.LocalUserEdits
import dk.rohden.denz.data.user.LocalUserRepository
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.data.user.NameEdits
import dk.rohden.denz.data.user.UnitEdits
import dk.rohden.denz.data.user.UserPreferences
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.data.user.validateDisplayName
import dk.rohden.denz.designsystem.UndoPrompt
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
    private val writes: LocalUserWriteQueue,
    private val name: NameEdits,
    private val units: UnitEdits,
    private val initialUnits: UnitDefaults,
    observationScope: CoroutineScope? = null,
) : ViewModel() {
    internal constructor(
        stores: HomeStores,
        applicationScope: CoroutineScope,
        initialUnits: UnitDefaults = UnitDefaults(WeightUnit.KG, DistanceUnit.KM),
        observationScope: CoroutineScope? = null,
        queue: LocalUserWriteQueue = LocalUserWriteQueue(applicationScope),
    ) : this(
        stores,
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
    ) : this(
        stores = RepositoryHomeStores(localUser, preferences, device),
        writes = edits.queue,
        name = edits.name,
        units = edits.units,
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

    private var storedHandled: Boolean? = null
    private var handlingWelcome = false

    init {
        (observationScope ?: viewModelScope).launch {
            combine(name.state, units.state) { _, _ -> Unit }.collect {
                synchronized(lock) { publishWelcome() }
            }
        }
        (observationScope ?: viewModelScope).launch {
            stores.observeDevice().collect { device ->
                synchronized(lock) {
                    storedHandled = device.welcomeCardHandled
                    publishWelcome()
                }
            }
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

    private class UndoableRemoval(
        val promptId: Long,
        val row: SampleRow,
        val index: Int,
    )
}
