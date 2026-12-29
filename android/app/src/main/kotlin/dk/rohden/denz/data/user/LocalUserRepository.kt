package dk.rohden.denz.data.user

import android.os.LocaleList
import androidx.room.withTransaction
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.sync.SyncedMetadata
import dk.rohden.denz.data.sync.changeField
import dk.rohden.denz.data.sync.newSyncedMetadata
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.exercise.DEFAULT_PB_MIN_REPS
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.domain.units.defaultUnitsFor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import javax.inject.Inject

data class LocalUser(
    val id: String,
    val displayName: String?,
)

class LocalUserRepository
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val clock: Clock,
        private val idGenerator: IdGenerator,
    ) {
        fun observe(): Flow<LocalUser?> =
            database.userProfileDao().observeLive().map { profile ->
                profile?.let {
                    val name = it.displayName?.let(::validateDisplayName) as? DisplayNameResult.Accepted
                    LocalUser(it.id, name?.displayName)
                }
            }

        suspend fun ensureLocalUser() {
            database.withTransaction {
                ensureLocalUserInTransaction()
            }
        }

        suspend fun setDisplayName(displayName: String?) {
            database.withTransaction {
                ensureLocalUserInTransaction()
                val profile = checkNotNull(database.userProfileDao().findLive())
                val change =
                    changeField(
                        profile.metadata(),
                        profile.displayName,
                        displayName,
                        profile.displayNameChangedAt,
                        clock.instant(),
                    ) ?: return@withTransaction

                database.userProfileDao().update(
                    profile.copy(
                        displayName = displayName,
                        displayNameChangedAt = change.changedAt,
                        updatedAt = change.metadata.updatedAt,
                        localRevision = change.metadata.localRevision,
                    ),
                )
            }
        }

        internal suspend fun ensureLocalUserInTransaction() {
            if (database.userProfileDao().findLive() != null) return

            val now = clock.instant()
            val profileMetadata = newSyncedMetadata(idGenerator.newId(), now)
            val preferencesMetadata = newSyncedMetadata(idGenerator.newId(), now)
            val defaults = defaultUnitsFor(LocaleList.getDefault()[0].country)
            database.userProfileDao().insert(
                UserProfileEntity(
                    id = profileMetadata.id,
                    createdAt = profileMetadata.createdAt,
                    updatedAt = profileMetadata.updatedAt,
                    deletedAt = profileMetadata.deletedAt,
                    localRevision = profileMetadata.localRevision,
                    syncedRevision = profileMetadata.syncedRevision,
                    displayName = null,
                    displayNameChangedAt = now,
                ),
            )
            database.userPreferencesDao().insert(
                UserPreferencesEntity(
                    id = preferencesMetadata.id,
                    createdAt = preferencesMetadata.createdAt,
                    updatedAt = preferencesMetadata.updatedAt,
                    deletedAt = preferencesMetadata.deletedAt,
                    localRevision = preferencesMetadata.localRevision,
                    syncedRevision = preferencesMetadata.syncedRevision,
                    weightUnit = defaults.weightUnit.code,
                    weightUnitChangedAt = now,
                    distanceUnit = defaults.distanceUnit.code,
                    distanceUnitChangedAt = now,
                    pbMinRepsDefault = DEFAULT_PB_MIN_REPS,
                    pbMinRepsDefaultChangedAt = now,
                    recoveryMode = RecoveryMode.WARN.code,
                    recoveryModeChangedAt = Instant.EPOCH,
                    crossProgramRecovery = false,
                    crossProgramRecoveryChangedAt = Instant.EPOCH,
                    showDefaultExercises = true,
                    showDefaultExercisesChangedAt = now,
                    showDefaultPrograms = true,
                    showDefaultProgramsChangedAt = now,
                    defaultGymId = null,
                    defaultGymIdChangedAt = Instant.EPOCH,
                ),
            )
        }
    }

private fun UserProfileEntity.metadata() =
    SyncedMetadata(id, createdAt, updatedAt, deletedAt, localRevision, syncedRevision)
