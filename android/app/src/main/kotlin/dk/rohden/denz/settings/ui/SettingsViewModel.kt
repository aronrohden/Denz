package dk.rohden.denz.settings.ui

import android.os.LocaleList
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.BuildConfig
import dk.rohden.denz.data.device.DevicePreferencesRepository
import dk.rohden.denz.data.device.ThemeApplier
import dk.rohden.denz.data.device.ThemePreference
import dk.rohden.denz.data.device.ThemeWriteQueue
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val weightUnit: WeightUnit = WeightUnit.KG,
    val distanceUnit: DistanceUnit = DistanceUnit.KM,
    val theme: ThemePreference = ThemePreference.SYSTEM,
    val versionName: String = BuildConfig.VERSION_NAME,
    val versionCode: Int = BuildConfig.VERSION_CODE,
)

internal interface SettingsPreferences {
    fun observe(): Flow<UserPreferences?>

    suspend fun setWeightUnit(weightUnit: WeightUnit)

    suspend fun setDistanceUnit(distanceUnit: DistanceUnit)
}

internal interface SettingsThemePreferences {
    fun observeTheme(): Flow<ThemePreference>

    suspend fun setTheme(theme: ThemePreference)

    suspend fun applyTheme(theme: ThemePreference)
}

private class RepositorySettingsPreferences(
    private val repository: UserPreferencesRepository,
) : SettingsPreferences {
    override fun observe(): Flow<UserPreferences?> = repository.observe()

    override suspend fun setWeightUnit(weightUnit: WeightUnit) = repository.setWeightUnit(weightUnit)

    override suspend fun setDistanceUnit(distanceUnit: DistanceUnit) = repository.setDistanceUnit(distanceUnit)
}

private class RepositorySettingsThemePreferences(
    private val repository: DevicePreferencesRepository,
    private val themeApplier: ThemeApplier,
) : SettingsThemePreferences {
    override fun observeTheme(): Flow<ThemePreference> = repository.observe().map { it.theme }

    override suspend fun setTheme(theme: ThemePreference) = repository.setTheme(theme)

    override suspend fun applyTheme(theme: ThemePreference) = themeApplier.applyAndAwaitConfiguration(theme)
}

@HiltViewModel
class SettingsViewModel internal constructor(
    private val preferences: SettingsPreferences,
    private val themePreferences: SettingsThemePreferences,
    @ApplicationScope private val applicationScope: CoroutineScope,
    private val themeWriteQueue: ThemeWriteQueue = ThemeWriteQueue(applicationScope),
    initialUnits: UnitDefaults = UnitDefaults(WeightUnit.KG, DistanceUnit.KM),
    observationScope: CoroutineScope? = null,
) : ViewModel() {
    @Inject
    constructor(
        repository: UserPreferencesRepository,
        devicePreferencesRepository: DevicePreferencesRepository,
        themeApplier: ThemeApplier,
        themeWriteQueue: ThemeWriteQueue,
        @ApplicationScope applicationScope: CoroutineScope,
    ) : this(
        preferences = RepositorySettingsPreferences(repository),
        themePreferences = RepositorySettingsThemePreferences(devicePreferencesRepository, themeApplier),
        applicationScope = applicationScope,
        themeWriteQueue = themeWriteQueue,
        initialUnits = defaultUnitsFor(LocaleList.getDefault()[0].country),
    )

    private val mutableUiState = MutableStateFlow(SettingsUiState(initialUnits.weightUnit, initialUnits.distanceUnit))
    val uiState: StateFlow<SettingsUiState> = mutableUiState.asStateFlow()

    private val stateScope = observationScope ?: viewModelScope
    private val lock = Any()
    private var observedPreferences = UserPreferences(initialUnits.weightUnit, initialUnits.distanceUnit)
    private var pendingWeightUnit: WeightUnit? = null
    private var pendingDistanceUnit: DistanceUnit? = null
    private var pendingTheme: ThemePreference? = null
    private var weightSelectionVersion = 0L
    private var distanceSelectionVersion = 0L
    private var themeSelectionVersion = 0L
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
        stateScope.launch {
            themePreferences.observeTheme().collect { stored ->
                themeWriteQueue.initializeCompletedTheme(stored)
                synchronized(lock) {
                    mutableUiState.update { it.copy(theme = pendingTheme ?: stored) }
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

    fun selectTheme(theme: ThemePreference) {
        val version =
            synchronized(lock) {
                themeSelectionVersion += 1
                pendingTheme = theme
                mutableUiState.update { it.copy(theme = theme) }
                themeSelectionVersion
            }
        themeWriteQueue.enqueueTheme(
            reconcile = ::restoreLastCompletedTheme,
            write = { writeTheme(theme, version) },
            reject = { writeThemeFailed(theme, version) },
        )
    }

    private suspend fun writeTheme(
        theme: ThemePreference,
        version: Long,
    ): Boolean {
        try {
            themePreferences.applyTheme(theme)
            themePreferences.setTheme(theme)
            themeWriteQueue.recordCompletedTheme(theme)
            synchronized(lock) {
                if (themeSelectionVersion == version && pendingTheme == theme) {
                    pendingTheme = null
                }
            }
            return true
        } catch (cancellation: CancellationException) {
            writeThemeFailed(theme, version)
            throw cancellation
        } catch (_: Exception) {
            val restored = restoreLastCompletedTheme()
            writeThemeFailed(theme, version)
            return restored
        }
    }

    private suspend fun restoreLastCompletedTheme(): Boolean {
        val theme = themeWriteQueue.lastCompletedTheme()
        try {
            themePreferences.applyTheme(theme)
            return true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            return false
        }
    }

    private fun writeThemeFailed(
        theme: ThemePreference,
        version: Long,
    ) {
        synchronized(lock) {
            if (themeSelectionVersion == version && pendingTheme == theme) {
                pendingTheme = null
                mutableUiState.update { it.copy(theme = themeWriteQueue.lastCompletedTheme()) }
            }
        }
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
