package dk.rohden.denz.settings.ui

import android.os.LocaleList
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.BuildConfig
import dk.rohden.denz.data.device.DevicePreferencesRepository
import dk.rohden.denz.data.device.ThemeApplier
import dk.rohden.denz.data.device.ThemePreference
import dk.rohden.denz.data.device.ThemeWriteQueue
import dk.rohden.denz.data.user.LocalUserEdits
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.data.user.PlanningEdits
import dk.rohden.denz.data.user.UnitEdits
import dk.rohden.denz.data.user.UserPreferences
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.data.user.WorkoutSettingsEdits
import dk.rohden.denz.designsystem.MessagePrompt
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.domain.exercise.DEFAULT_PB_MIN_REPS
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.units.defaultUnitsFor
import dk.rohden.denz.domain.workout.AutoFinishSettings
import dk.rohden.denz.notifications.NotificationGate
import dk.rohden.denz.notifications.NotificationPermission
import dk.rohden.denz.notifications.NotificationPrefs
import dk.rohden.denz.notifications.NotificationSettingsEdits
import dk.rohden.denz.portable.data.DEFAULT_CONTENT_HAS_PROGRAMS
import dk.rohden.denz.portable.data.DefaultContentControls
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

@Immutable
data class SettingsUiState(
    val weightUnit: WeightUnit = WeightUnit.KG,
    val distanceUnit: DistanceUnit = DistanceUnit.KM,
    val theme: ThemePreference = ThemePreference.SYSTEM,
    val versionName: String = BuildConfig.VERSION_NAME,
    val versionCode: Int = BuildConfig.VERSION_CODE,
    val pbMinRepsDefault: Int = DEFAULT_PB_MIN_REPS,
    val recoveryMode: RecoveryMode = RecoveryMode.WARN,
    val crossProgramRecovery: Boolean = false,
    val showDefaultExercises: Boolean = true,
    val showDefaultPrograms: Boolean = true,
    val offersDefaultPrograms: Boolean = DEFAULT_CONTENT_HAS_PROGRAMS,
    val autoFinish: AutoFinishSettings = AutoFinishSettings(),
    val keepScreenOnDuringWorkouts: Boolean = true,
    val setDoneHaptics: Boolean = true,
    val restEndVibrate: Boolean = true,
    val restEndSound: Boolean = false,
    val notifications: NotificationsUi = NotificationsUi(),
    /** Set after a restore, while it can be taken back. */
    val undoPrompt: UndoPrompt? = null,
    /** Set when a restore failed. */
    val messagePrompt: MessagePrompt? = null,
)

internal class NotificationSources(
    val edits: NotificationSettingsEdits,
    val gate: NotificationGate,
    val permission: NotificationPermission,
)

private fun NotificationSources.observeInto(
    scope: CoroutineScope,
    state: MutableStateFlow<SettingsUiState>,
) {
    fun update(change: (NotificationsUi) -> NotificationsUi) =
        state.update { it.copy(notifications = change(it.notifications)) }
    scope.launch {
        edits.state.collect { edited -> update { it.copy(settings = edited.value) } }
    }
    scope.launch {
        gate.system.collect { system ->
            update {
                it.copy(
                    permitted = system.permitted,
                    channelsOff = system.channelsOff,
                    liveUpdatesOff = system.liveUpdatesOff,
                )
            }
        }
    }
    scope.launch {
        permission.observeRequested().collect { requested -> update { it.copy(permissionRequested = requested) } }
    }
}

internal interface SettingsPreferences {
    fun observe(): Flow<UserPreferences?>

    suspend fun setWeightUnit(weightUnit: WeightUnit)

    suspend fun setDistanceUnit(distanceUnit: DistanceUnit)

    suspend fun setPbMinRepsDefault(reps: Int)

    suspend fun setRecoveryMode(mode: RecoveryMode)

    suspend fun setCrossProgramRecovery(enabled: Boolean)
}

internal interface SettingsThemePreferences {
    fun observeTheme(): Flow<ThemePreference>

    suspend fun setTheme(theme: ThemePreference)

    suspend fun applyTheme(theme: ThemePreference)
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
class SettingsViewModel private constructor(
    private val units: UnitEdits,
    private val planning: PlanningEdits,
    private val themePreferences: SettingsThemePreferences,
    private val themeWriteQueue: ThemeWriteQueue,
    private val initialUnits: UnitDefaults,
    observationScope: CoroutineScope? = null,
    defaultContentControls: DefaultContentControls? = null,
    private val workoutSettings: WorkoutSettingsEdits? = null,
    private val notificationSources: NotificationSources? = null,
) : ViewModel() {
    internal constructor(
        preferences: SettingsPreferences,
        themePreferences: SettingsThemePreferences,
        applicationScope: CoroutineScope,
        themeWriteQueue: ThemeWriteQueue = ThemeWriteQueue(applicationScope),
        initialUnits: UnitDefaults = UnitDefaults(WeightUnit.KG, DistanceUnit.KM),
        observationScope: CoroutineScope? = null,
        queue: LocalUserWriteQueue = LocalUserWriteQueue(applicationScope),
        defaultContent: DefaultContentControls? = null,
        workoutSettings: WorkoutSettingsEdits? = null,
        notifications: NotificationSources? = null,
    ) : this(
        units = UnitEdits(queue, preferences.observe(), preferences::setWeightUnit, preferences::setDistanceUnit),
        planning =
            PlanningEdits(
                queue,
                preferences.observe(),
                preferences::setPbMinRepsDefault,
                preferences::setRecoveryMode,
                preferences::setCrossProgramRecovery,
            ),
        themePreferences = themePreferences,
        themeWriteQueue = themeWriteQueue,
        initialUnits = initialUnits,
        observationScope = observationScope,
        defaultContentControls = defaultContent,
        workoutSettings = workoutSettings,
        notificationSources = notifications,
    )

    @Inject
    constructor(
        edits: LocalUserEdits,
        devicePreferencesRepository: DevicePreferencesRepository,
        themeApplier: ThemeApplier,
        themeWriteQueue: ThemeWriteQueue,
        defaultContent: DefaultContentControls,
        userPreferencesRepository: UserPreferencesRepository,
        notificationPrefs: NotificationPrefs,
        notificationGate: NotificationGate,
        notificationPermission: NotificationPermission,
    ) : this(
        units = edits.units,
        planning = edits.planning,
        themePreferences = RepositorySettingsThemePreferences(devicePreferencesRepository, themeApplier),
        themeWriteQueue = themeWriteQueue,
        initialUnits = defaultUnitsFor(LocaleList.getDefault()[0].country),
        defaultContentControls = defaultContent,
        workoutSettings = WorkoutSettingsEdits(edits.queue, userPreferencesRepository, devicePreferencesRepository),
        notificationSources =
            NotificationSources(
                NotificationSettingsEdits(edits.queue, notificationPrefs),
                notificationGate,
                notificationPermission,
            ),
    )

    private val mutableUiState = MutableStateFlow(SettingsUiState(initialUnits.weightUnit, initialUnits.distanceUnit))
    val uiState: StateFlow<SettingsUiState> = mutableUiState.asStateFlow()

    private val stateScope = observationScope ?: viewModelScope
    private val lock = Any()
    private var pendingTheme: ThemePreference? = null
    private var themeSelectionVersion = 0L

    val defaultContent = DefaultContentRequests(defaultContentControls, stateScope, mutableUiState)

    init {
        notificationSources?.observeInto(stateScope, mutableUiState)
        stateScope.launch {
            units.state.collect { publishUnits() }
        }
        stateScope.launch {
            planning.state.collect { publishPlanning() }
        }
        workoutSettings?.let { settings ->
            stateScope.launch {
                settings.autoFinish.collect { edited ->
                    val synced = edited.value
                    val defaults = AutoFinishSettings()
                    val autoFinish =
                        AutoFinishSettings(
                            afterInactivity = synced.afterInactivity ?: defaults.afterInactivity,
                            timeout = synced.timeout ?: defaults.timeout,
                            atMidnight = synced.atMidnight ?: defaults.atMidnight,
                            onNewStart = synced.onNewStart ?: defaults.onNewStart,
                        )
                    mutableUiState.update { it.copy(autoFinish = autoFinish) }
                }
            }
            stateScope.launch {
                settings.deviceState.collect { edited ->
                    val device = edited.value
                    mutableUiState.update {
                        it.copy(
                            keepScreenOnDuringWorkouts = device.keepScreenOn ?: true,
                            setDoneHaptics = device.setDoneHaptics ?: true,
                            restEndVibrate = device.restEndVibrate ?: true,
                            restEndSound = device.restEndSound ?: false,
                        )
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

    val notificationActions =
        NotificationSettingsActions(
            onStyleSelect = { notificationSources?.edits?.selectStyle(it) },
            onReminderTimeSet = { notificationSources?.edits?.selectReminderMinutes(it) },
            onCategoryChange = { category, on -> notificationSources?.edits?.selectCategory(category, on) },
            onPermissionRequest = { stateScope.launch { notificationSources?.permission?.markRequested() } },
            onSystemStateChange = { notificationSources?.gate?.refresh() },
        )

    fun selectWeightUnit(weightUnit: WeightUnit) {
        units.selectWeight(weightUnit)
        publishUnits()
    }

    fun selectDistanceUnit(distanceUnit: DistanceUnit) {
        units.selectDistance(distanceUnit)
        publishUnits()
    }

    fun selectPbMinRepsDefault(reps: Int) {
        planning.selectPbMinReps(reps)
        publishPlanning()
    }

    fun selectRecoveryMode(mode: RecoveryMode) {
        planning.selectRecoveryMode(mode)
        publishPlanning()
    }

    fun selectCrossProgramRecovery(enabled: Boolean) {
        planning.selectCrossProgramRecovery(enabled)
        publishPlanning()
    }

    val workoutActions =
        WorkoutSettingsActions(
            onAfterInactivityChange = { workoutSettings?.selectAfterInactivity(it) },
            onTimeoutChange = { workoutSettings?.selectTimeout(it) },
            onAtMidnightChange = { workoutSettings?.selectAtMidnight(it) },
            onNewStartChange = { workoutSettings?.selectOnNewStart(it) },
            onKeepScreenOnChange = { workoutSettings?.selectKeepScreenOn(it) },
            onSetDoneHapticsChange = { workoutSettings?.selectSetDoneHaptics(it) },
            onRestEndVibrateChange = { workoutSettings?.selectRestEndVibrate(it) },
            onRestEndSoundChange = { workoutSettings?.selectRestEndSound(it) },
        )

    private fun publishPlanning() {
        synchronized(lock) {
            val shown = planning.state.value.value
            mutableUiState.update {
                it.copy(
                    pbMinRepsDefault = shown.pbMinRepsDefault ?: DEFAULT_PB_MIN_REPS,
                    recoveryMode = shown.recoveryMode ?: RecoveryMode.WARN,
                    crossProgramRecovery = shown.crossProgramRecovery ?: false,
                )
            }
        }
    }

    private fun publishUnits() {
        synchronized(lock) {
            val shown = units.state.value.value
            mutableUiState.update {
                it.copy(
                    weightUnit = shown.weight ?: initialUnits.weightUnit,
                    distanceUnit = shown.distance ?: initialUnits.distanceUnit,
                )
            }
        }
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
}
