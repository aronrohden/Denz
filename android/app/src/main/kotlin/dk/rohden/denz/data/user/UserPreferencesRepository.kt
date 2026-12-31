package dk.rohden.denz.data.user

import android.os.LocaleList
import androidx.room.withTransaction
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.sync.SyncedMetadata
import dk.rohden.denz.data.sync.changeField
import dk.rohden.denz.domain.exercise.DEFAULT_PB_MIN_REPS
import dk.rohden.denz.domain.exercise.PB_MIN_REPS
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.units.defaultUnitsFor
import dk.rohden.denz.domain.workout.AUTO_FINISH_TIMEOUTS
import dk.rohden.denz.domain.workout.AutoFinishSettings
import dk.rohden.denz.domain.workout.DEFAULT_AUTO_FINISH_TIMEOUT
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject

/** One choice in the settings of when workouts finish themselves. */
sealed interface AutoFinishChoice {
    data class AfterInactivity(
        val enabled: Boolean,
    ) : AutoFinishChoice

    data class Timeout(
        val timeout: Duration,
    ) : AutoFinishChoice

    data class AtMidnight(
        val enabled: Boolean,
    ) : AutoFinishChoice

    data class OnNewStart(
        val enabled: Boolean,
    ) : AutoFinishChoice
}

data class UserPreferences(
    val weightUnit: WeightUnit,
    val distanceUnit: DistanceUnit,
    val pbMinRepsDefault: Int = DEFAULT_PB_MIN_REPS,
    val recoveryMode: RecoveryMode = RecoveryMode.WARN,
    val crossProgramRecovery: Boolean = false,
    val showDefaultExercises: Boolean = true,
    val showDefaultPrograms: Boolean = true,
    /** The user's choice, which may name a gym that is gone; see DefaultGymResolver. */
    val defaultGymId: String? = null,
    val autoFinish: AutoFinishSettings = AutoFinishSettings(),
)

class UserPreferencesRepository
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val localUserRepository: LocalUserRepository,
        private val clock: Clock,
    ) {
        fun observe(): Flow<UserPreferences?> =
            database.userPreferencesDao().observeLive().map { it?.toUserPreferences() }

        suspend fun setWeightUnit(weightUnit: WeightUnit) =
            change(weightUnit.code, { this.weightUnit }, { weightUnitChangedAt }) { value, at ->
                copy(weightUnit = value, weightUnitChangedAt = at)
            }

        suspend fun setDistanceUnit(distanceUnit: DistanceUnit) =
            change(distanceUnit.code, { this.distanceUnit }, { distanceUnitChangedAt }) { value, at ->
                copy(distanceUnit = value, distanceUnitChangedAt = at)
            }

        suspend fun setPbMinRepsDefault(reps: Int) {
            require(reps in PB_MIN_REPS)
            change(reps, { pbMinRepsDefault }, { pbMinRepsDefaultChangedAt }) { value, at ->
                copy(pbMinRepsDefault = value, pbMinRepsDefaultChangedAt = at)
            }
        }

        suspend fun setRecoveryMode(mode: RecoveryMode) =
            change(mode.code, { recoveryMode }, { recoveryModeChangedAt }) { value, at ->
                copy(recoveryMode = value, recoveryModeChangedAt = at)
            }

        suspend fun setCrossProgramRecovery(enabled: Boolean) =
            change(
                enabled,
                { crossProgramRecovery },
                { crossProgramRecoveryChangedAt },
            ) { value, at ->
                copy(crossProgramRecovery = value, crossProgramRecoveryChangedAt = at)
            }

        suspend fun setShowDefaultExercises(show: Boolean) =
            change(
                show,
                { showDefaultExercises.chosenOrShown(showDefaultExercisesChangedAt) },
                { showDefaultExercisesChangedAt },
            ) { value, at ->
                copy(showDefaultExercises = value, showDefaultExercisesChangedAt = at)
            }

        suspend fun setShowDefaultPrograms(show: Boolean) =
            change(
                show,
                { showDefaultPrograms.chosenOrShown(showDefaultProgramsChangedAt) },
                { showDefaultProgramsChangedAt },
            ) { value, at ->
                copy(showDefaultPrograms = value, showDefaultProgramsChangedAt = at)
            }

        suspend fun setDefaultGymId(gymId: String) =
            change(gymId, { defaultGymId }, { defaultGymIdChangedAt }) { value, at ->
                copy(defaultGymId = value, defaultGymIdChangedAt = at)
            }

        suspend fun setAutoFinish(choice: AutoFinishChoice) =
            when (choice) {
                is AutoFinishChoice.AfterInactivity -> {
                    change(
                        choice.enabled,
                        { autoFinishInactivity.chosenOrShown(autoFinishInactivityChangedAt) },
                        { autoFinishInactivityChangedAt },
                    ) { value, at ->
                        copy(autoFinishInactivity = value, autoFinishInactivityChangedAt = at)
                    }
                }

                is AutoFinishChoice.Timeout -> {
                    require(choice.timeout in AUTO_FINISH_TIMEOUTS)
                    change(
                        choice.timeout.seconds.toDouble(),
                        { autoFinishInactivitySeconds },
                        { autoFinishInactivitySecondsChangedAt },
                    ) { value, at ->
                        copy(autoFinishInactivitySeconds = value, autoFinishInactivitySecondsChangedAt = at)
                    }
                }

                is AutoFinishChoice.AtMidnight -> {
                    change(
                        choice.enabled,
                        { autoFinishMidnight.chosenOrShown(autoFinishMidnightChangedAt) },
                        { autoFinishMidnightChangedAt },
                    ) { value, at ->
                        copy(autoFinishMidnight = value, autoFinishMidnightChangedAt = at)
                    }
                }

                is AutoFinishChoice.OnNewStart -> {
                    change(
                        choice.enabled,
                        { autoFinishNewStart.chosenOrShown(autoFinishNewStartChangedAt) },
                        { autoFinishNewStartChangedAt },
                    ) { value, at ->
                        copy(autoFinishNewStart = value, autoFinishNewStartChangedAt = at)
                    }
                }
            }

        // A value that is already stored changes nothing.
        private suspend fun <T> change(
            value: T,
            stored: UserPreferencesEntity.() -> T,
            changedAt: UserPreferencesEntity.() -> Instant,
            apply: UserPreferencesEntity.(T, Instant) -> UserPreferencesEntity,
        ) {
            database.withTransaction {
                localUserRepository.ensureLocalUserInTransaction()
                val preferences = checkNotNull(database.userPreferencesDao().findLive())
                val change =
                    changeField(
                        preferences.metadata(),
                        preferences.stored(),
                        value,
                        preferences.changedAt(),
                        clock.instant(),
                    ) ?: return@withTransaction

                database.userPreferencesDao().update(
                    preferences.apply(value, change.changedAt).copy(
                        updatedAt = change.metadata.updatedAt,
                        localRevision = change.metadata.localRevision,
                    ),
                )
            }
        }
    }

/** The unit weights are shown and entered in, also before the preferences are stored. */
fun UserPreferencesRepository.observeWeightUnit(): Flow<WeightUnit> =
    observe().map { it?.weightUnit ?: defaultUnitsFor(LocaleList.getDefault()[0].country).weightUnit }

/** A stored value that this version cannot use is shown as the default. */
internal fun UserPreferencesEntity.toUserPreferences() =
    UserPreferences(
        weightUnit.toWeightUnit(),
        distanceUnit.toDistanceUnit(),
        pbMinRepsDefault.takeIf { it in PB_MIN_REPS } ?: DEFAULT_PB_MIN_REPS,
        RecoveryMode.fromCode(recoveryMode),
        crossProgramRecovery,
        showDefaultExercises.chosenOrShown(showDefaultExercisesChangedAt),
        showDefaultPrograms.chosenOrShown(showDefaultProgramsChangedAt),
        defaultGymId,
        AutoFinishSettings(
            afterInactivity = autoFinishInactivity.chosenOrShown(autoFinishInactivityChangedAt),
            timeout =
                Duration.ofSeconds(autoFinishInactivitySeconds.toLong()).takeIf { it in AUTO_FINISH_TIMEOUTS }
                    ?: DEFAULT_AUTO_FINISH_TIMEOUT,
            atMidnight = autoFinishMidnight.chosenOrShown(autoFinishMidnightChangedAt),
            onNewStart = autoFinishNewStart.chosenOrShown(autoFinishNewStartChangedAt),
        ),
    )

// A row pulled without the field holds false with no change time, which nobody chose.
private fun Boolean.chosenOrShown(changedAt: Instant) = this || changedAt == Instant.EPOCH

private fun UserPreferencesEntity.metadata() =
    SyncedMetadata(id, createdAt, updatedAt, deletedAt, localRevision, syncedRevision)

private fun String.toWeightUnit(): WeightUnit = WeightUnit.entries.firstOrNull { it.code == this } ?: WeightUnit.KG

private fun String.toDistanceUnit(): DistanceUnit =
    DistanceUnit.entries.firstOrNull { it.code == this } ?: DistanceUnit.KM
