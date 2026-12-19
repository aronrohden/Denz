package dk.rohden.denz.data.user

import androidx.room.withTransaction
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.sync.SyncedMetadata
import dk.rohden.denz.data.sync.changeField
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import javax.inject.Inject

data class UserPreferences(
    val weightUnit: WeightUnit,
    val distanceUnit: DistanceUnit,
)

class UserPreferencesRepository
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val localUserRepository: LocalUserRepository,
        private val clock: Clock,
    ) {
        fun observe(): Flow<UserPreferences?> =
            database.userPreferencesDao().observeLive().map { preferences ->
                preferences?.let {
                    UserPreferences(it.weightUnit.toWeightUnit(), it.distanceUnit.toDistanceUnit())
                }
            }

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
    }

private fun UserPreferencesEntity.metadata() =
    SyncedMetadata(id, createdAt, updatedAt, deletedAt, localRevision, syncedRevision)

private fun String.toWeightUnit(): WeightUnit = WeightUnit.entries.firstOrNull { it.code == this } ?: WeightUnit.KG

private fun String.toDistanceUnit(): DistanceUnit =
    DistanceUnit.entries.firstOrNull { it.code == this } ?: DistanceUnit.KM
