package dk.rohden.denz.settings.ui

import android.os.LocaleList
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.user.UserPreferences
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.di.ApplicationScope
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
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.ArrayDeque
import javax.inject.Inject

data class SettingsUiState(
    val weightUnit: WeightUnit = WeightUnit.KG,
    val distanceUnit: DistanceUnit = DistanceUnit.KM,
)

internal interface SettingsPreferences {
    fun observe(): Flow<UserPreferences?>

    suspend fun setWeightUnit(weightUnit: WeightUnit)

    suspend fun setDistanceUnit(distanceUnit: DistanceUnit)
}

private class RepositorySettingsPreferences(
    private val repository: UserPreferencesRepository,
) : SettingsPreferences {
    override fun observe(): Flow<UserPreferences?> = repository.observe()

    override suspend fun setWeightUnit(weightUnit: WeightUnit) = repository.setWeightUnit(weightUnit)

    override suspend fun setDistanceUnit(distanceUnit: DistanceUnit) = repository.setDistanceUnit(distanceUnit)
}

@HiltViewModel
class SettingsViewModel internal constructor(
    private val preferences: SettingsPreferences,
    @ApplicationScope private val applicationScope: CoroutineScope,
    initialUnits: UnitDefaults = UnitDefaults(WeightUnit.KG, DistanceUnit.KM),
    observationScope: CoroutineScope? = null,
) : ViewModel() {
    @Inject
    constructor(
        repository: UserPreferencesRepository,
        @ApplicationScope applicationScope: CoroutineScope,
    ) : this(
        preferences = RepositorySettingsPreferences(repository),
        applicationScope = applicationScope,
        initialUnits = defaultUnitsFor(LocaleList.getDefault()[0].country),
    )

    private val mutableUiState = MutableStateFlow(SettingsUiState(initialUnits.weightUnit, initialUnits.distanceUnit))
    val uiState: StateFlow<SettingsUiState> = mutableUiState.asStateFlow()

    private val stateScope = observationScope ?: viewModelScope
    private val lock = Any()
    private var observedPreferences = UserPreferences(initialUnits.weightUnit, initialUnits.distanceUnit)
    private var pendingWeightUnit: WeightUnit? = null
    private var pendingDistanceUnit: DistanceUnit? = null
    private var weightSelectionVersion = 0L
    private var distanceSelectionVersion = 0L
    private val writes = SettingsWriteQueue(preferences, applicationScope, ::writeCompleted, ::writeFailed)

    init {
        stateScope.launch {
            preferences.observe().collect { stored ->
                if (stored != null) {
                    synchronized(lock) {
                        observedPreferences = stored
                        mutableUiState.update { state ->
                            state.copy(
                                weightUnit = pendingWeightUnit ?: stored.weightUnit,
                                distanceUnit = pendingDistanceUnit ?: stored.distanceUnit,
                            )
                        }
                    }
                }
            }
        }
    }

    fun selectWeightUnit(weightUnit: WeightUnit) {
        val version =
            synchronized(lock) {
                weightSelectionVersion += 1
                pendingWeightUnit = weightUnit
                mutableUiState.update { it.copy(weightUnit = weightUnit) }
                weightSelectionVersion
            }
        writes.enqueue(UnitChange.Weight(weightUnit, version))
    }

    fun selectDistanceUnit(distanceUnit: DistanceUnit) {
        val version =
            synchronized(lock) {
                distanceSelectionVersion += 1
                pendingDistanceUnit = distanceUnit
                mutableUiState.update { it.copy(distanceUnit = distanceUnit) }
                distanceSelectionVersion
            }
        writes.enqueue(UnitChange.Distance(distanceUnit, version))
    }

    private fun writeCompleted(change: UnitChange) {
        synchronized(lock) {
            when (change) {
                is UnitChange.Weight -> {
                    if (weightSelectionVersion == change.version && pendingWeightUnit == change.value) {
                        pendingWeightUnit = null
                    }
                }

                is UnitChange.Distance -> {
                    if (distanceSelectionVersion == change.version && pendingDistanceUnit == change.value) {
                        pendingDistanceUnit = null
                    }
                }
            }
        }
    }

    private fun writeFailed(change: UnitChange) {
        synchronized(lock) {
            when (change) {
                is UnitChange.Weight -> {
                    if (weightSelectionVersion == change.version && pendingWeightUnit == change.value) {
                        pendingWeightUnit = null
                        mutableUiState.update { it.copy(weightUnit = observedPreferences.weightUnit) }
                    }
                }

                is UnitChange.Distance -> {
                    if (distanceSelectionVersion == change.version && pendingDistanceUnit == change.value) {
                        pendingDistanceUnit = null
                        mutableUiState.update { it.copy(distanceUnit = observedPreferences.distanceUnit) }
                    }
                }
            }
        }
    }
}

private class SettingsWriteQueue(
    private val preferences: SettingsPreferences,
    private val applicationScope: CoroutineScope,
    private val onWriteCompleted: (UnitChange) -> Unit,
    private val onWriteFailed: (UnitChange) -> Unit,
) {
    private val lock = Any()
    private val queuedChanges = ArrayDeque<UnitChange>()
    private var draining = false

    fun enqueue(change: UnitChange) {
        val startDrain =
            synchronized(lock) {
                queuedChanges.addLast(change)
                if (draining) {
                    false
                } else {
                    draining = true
                    true
                }
            }
        if (startDrain) applicationScope.launch { drain() }
    }

    private suspend fun drain() {
        var currentChange: UnitChange? = null
        try {
            while (true) {
                val nextChange =
                    synchronized(lock) {
                        if (queuedChanges.isEmpty()) {
                            null
                        } else {
                            queuedChanges.removeFirst()
                        }
                    }
                        ?: break
                currentChange = nextChange
                val writeSucceeded =
                    try {
                        when (nextChange) {
                            is UnitChange.Weight -> preferences.setWeightUnit(nextChange.value)
                            is UnitChange.Distance -> preferences.setDistanceUnit(nextChange.value)
                        }
                        true
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (_: Exception) {
                        false
                    }
                if (writeSucceeded) {
                    onWriteCompleted(nextChange)
                } else {
                    onWriteFailed(nextChange)
                }
                currentChange = null
            }
        } catch (cancellation: CancellationException) {
            currentChange?.let(onWriteFailed)
            throw cancellation
        } finally {
            val restartDrain =
                synchronized(lock) {
                    if (queuedChanges.isEmpty()) {
                        draining = false
                        false
                    } else {
                        true
                    }
                }
            if (restartDrain) applicationScope.launch { drain() }
        }
    }
}

private sealed interface UnitChange {
    data class Weight(
        val value: WeightUnit,
        val version: Long,
    ) : UnitChange

    data class Distance(
        val value: DistanceUnit,
        val version: Long,
    ) : UnitChange
}
