package dk.rohden.denz.data.user

import androidx.room.withTransaction
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.sync.SyncedMetadata
import dk.rohden.denz.data.sync.changeField
import dk.rohden.denz.domain.exercise.DEFAULT_PB_MIN_REPS
import dk.rohden.denz.domain.exercise.PB_MIN_REPS
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import javax.inject.Inject

data class UserPreferences(
    val weightUnit: WeightUnit,
    val distanceUnit: DistanceUnit,
    val pbMinRepsDefault: Int = DEFAULT_PB_MIN_REPS,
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

        suspend fun setWeightUnit(weightUnit: WeightUnit) {
            database.withTransaction {
                localUserRepository.ensureLocalUserInTransaction()
                val preferences = checkNotNull(database.userPreferencesDao().findLive())
                val change =
                    changeField(
                        preferences.metadata(),
                        preferences.weightUnit,
                        weightUnit.code,
                        preferences.weightUnitChangedAt,
                        clock.instant(),
                    ) ?: return@withTransaction

                database.userPreferencesDao().update(
                    preferences.copy(
                        weightUnit = weightUnit.code,
                        weightUnitChangedAt = change.changedAt,
                        updatedAt = change.metadata.updatedAt,
                        localRevision = change.metadata.localRevision,
                    ),
                )
            }
        }

        suspend fun setDistanceUnit(distanceUnit: DistanceUnit) {
            database.withTransaction {
                localUserRepository.ensureLocalUserInTransaction()
                val preferences = checkNotNull(database.userPreferencesDao().findLive())
                val change =
                    changeField(
                        preferences.metadata(),
                        preferences.distanceUnit,
                        distanceUnit.code,
                        preferences.distanceUnitChangedAt,
                        clock.instant(),
                    ) ?: return@withTransaction

                database.userPreferencesDao().update(
                    preferences.copy(
                        distanceUnit = distanceUnit.code,
                        distanceUnitChangedAt = change.changedAt,
                        updatedAt = change.metadata.updatedAt,
                        localRevision = change.metadata.localRevision,
                    ),
                )
            }
        }

        suspend fun setPbMinRepsDefault(reps: Int) {
            require(reps in PB_MIN_REPS)
            database.withTransaction {
                localUserRepository.ensureLocalUserInTransaction()
                val preferences = checkNotNull(database.userPreferencesDao().findLive())
                val change =
                    changeField(
                        preferences.metadata(),
                        preferences.pbMinRepsDefault,
                        reps,
                        preferences.pbMinRepsDefaultChangedAt,
                        clock.instant(),
                    ) ?: return@withTransaction

                database.userPreferencesDao().update(
                    preferences.copy(
                        pbMinRepsDefault = reps,
                        pbMinRepsDefaultChangedAt = change.changedAt,
                        updatedAt = change.metadata.updatedAt,
                        localRevision = change.metadata.localRevision,
                    ),
                )
            }
        }
    }

/** A stored value that this version cannot use is shown as the default. */
internal fun UserPreferencesEntity.toUserPreferences() =
    UserPreferences(
        weightUnit.toWeightUnit(),
        distanceUnit.toDistanceUnit(),
        pbMinRepsDefault.takeIf { it in PB_MIN_REPS } ?: DEFAULT_PB_MIN_REPS,
    )

private fun UserPreferencesEntity.metadata() =
    SyncedMetadata(id, createdAt, updatedAt, deletedAt, localRevision, syncedRevision)

private fun String.toWeightUnit(): WeightUnit = WeightUnit.entries.firstOrNull { it.code == this } ?: WeightUnit.KG

private fun String.toDistanceUnit(): DistanceUnit =
    DistanceUnit.entries.firstOrNull { it.code == this } ?: DistanceUnit.KM
