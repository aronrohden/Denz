package dk.rohden.denz.data.masterdata

import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.sync.SyncedMetadata
import dk.rohden.denz.data.sync.changeField
import dk.rohden.denz.data.sync.newSyncedMetadata
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.domain.exercise.ExistingName
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.exercise.recoveryHours
import dk.rohden.denz.domain.exercise.recoverySeconds
import dk.rohden.denz.domain.exercise.validateName
import dk.rohden.denz.domain.exercise.validateRecoveryHours
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import javax.inject.Inject

data class MuscleGroup(
    val id: String,
    val name: String,
    val recoveryHours: Int,
    val archived: Boolean,
    /** Set on default content only, and kept when the group is renamed. */
    val defaultKey: String? = null,
)

/** Writes are queued, so they are finished also when the screen that made them is gone. */
class MuscleGroupRepository
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val queue: LocalUserWriteQueue,
        private val clock: Clock,
    ) {
        val items: ArchivableItems =
            ItemLifecycle(
                database = database,
                queue = queue,
                clock = clock,
                usage = { database.exerciseUsageDao().observeMuscleUsage(it) },
                usedIds = { database.exerciseUsageDao().observeUsedMuscleIds() },
                used = { database.exerciseUsageDao().countMuscleUsage(it) > 0 },
                find = { database.muscleGroupDao().findByIdIncludingDeleted(it) },
                update = { database.muscleGroupDao().update(it) },
                archive = MuscleGroupEntity::withArchived,
                withMetadata = MuscleGroupEntity::withMetadata,
            )

        /** Every group that is not deleted, archived ones included. */
        fun observe(): Flow<List<MuscleGroup>> =
            database.muscleGroupDao().observeLive().map { groups ->
                groups.map {
                    MuscleGroup(it.id, it.name, recoveryHours(it.recoverySeconds), it.archived, it.defaultKey)
                }
            }

        /**
         * Renames the group [id], or adds it with [newRecoveryHours] when there is none yet. An invalid name is not
         * stored, and a deleted group stays deleted.
         */
        fun saveName(
            id: String,
            name: String,
            newRecoveryHours: Int,
        ) = write {
            val dao = database.muscleGroupDao()
            val others = dao.findLive().filter { it.id != id }.map { ExistingName(it.name, it.archived) }
            val valid = validateName(name, others) as? NameResult.Valid ?: return@write
            val group = dao.findByIdIncludingDeleted(id)
            when {
                group == null -> {
                    dao.insert(listOf(newGroup(id, valid.name, newRecoveryHours, clock.instant())))
                }

                group.deletedAt == null -> {
                    val change =
                        changeField(group.metadata(), group.name, valid.name, group.nameChangedAt, clock.instant())
                            ?: return@write
                    dao.update(
                        group.copy(
                            name = valid.name,
                            nameChangedAt = change.changedAt,
                            updatedAt = change.metadata.updatedAt,
                            localRevision = change.metadata.localRevision,
                        ),
                    )
                }
            }
        }

        /** Does nothing when there is no such group. */
        fun setRecoveryHours(
            id: String,
            hours: Int,
        ) = write {
            require(validateRecoveryHours(hours) == null)
            val dao = database.muscleGroupDao()
            val group = dao.findByIdIncludingDeleted(id)?.takeIf { it.deletedAt == null } ?: return@write
            val seconds = recoverySeconds(hours)
            val change =
                changeField(
                    group.metadata(),
                    group.recoverySeconds,
                    seconds,
                    group.recoverySecondsChangedAt,
                    clock.instant(),
                ) ?: return@write
            dao.update(
                group.copy(
                    recoverySeconds = seconds,
                    recoverySecondsChangedAt = change.changedAt,
                    updatedAt = change.metadata.updatedAt,
                    localRevision = change.metadata.localRevision,
                ),
            )
        }

        private fun write(block: suspend () -> Unit) = queue.enqueueTransaction(database, block)
    }

internal fun newGroup(
    id: String,
    name: String,
    hours: Int,
    now: Instant,
    changedAt: Instant = now,
    defaultKey: String? = null,
): MuscleGroupEntity {
    val metadata = newSyncedMetadata(id, now)
    return MuscleGroupEntity(
        id = metadata.id,
        createdAt = metadata.createdAt,
        updatedAt = metadata.updatedAt,
        deletedAt = metadata.deletedAt,
        localRevision = metadata.localRevision,
        syncedRevision = metadata.syncedRevision,
        name = name,
        nameChangedAt = changedAt,
        recoverySeconds = recoverySeconds(hours),
        recoverySecondsChangedAt = changedAt,
        archived = false,
        archivedChangedAt = changedAt,
        defaultKey = defaultKey,
        defaultKeyChangedAt = changedAt,
    )
}

internal fun MuscleGroupEntity.withArchived(
    archived: Boolean,
    now: Instant,
) = changeField(metadata(), this.archived, archived, archivedChangedAt, now)?.let {
    copy(
        archived = archived,
        archivedChangedAt = it.changedAt,
        updatedAt = it.metadata.updatedAt,
        localRevision = it.metadata.localRevision,
    )
} ?: this

internal fun MuscleGroupEntity.withMetadata(metadata: SyncedMetadata) =
    copy(deletedAt = metadata.deletedAt, updatedAt = metadata.updatedAt, localRevision = metadata.localRevision)
