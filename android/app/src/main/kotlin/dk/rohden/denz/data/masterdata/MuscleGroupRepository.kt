package dk.rohden.denz.data.masterdata

import androidx.room.withTransaction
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
import javax.inject.Inject

data class MuscleGroup(
    val id: String,
    val name: String,
    val recoveryHours: Int,
    val archived: Boolean,
)

/** Writes are queued, so they are finished also when the screen that made them is gone. */
class MuscleGroupRepository
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val queue: LocalUserWriteQueue,
        private val clock: Clock,
    ) {
        /** Every group that is not deleted, archived ones included. */
        fun observe(): Flow<List<MuscleGroup>> =
            database.muscleGroupDao().observeLive().map { groups ->
                groups.map { MuscleGroup(it.id, it.name, recoveryHours(it.recoverySeconds), it.archived) }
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
                    dao.insert(listOf(newGroup(id, valid.name, newRecoveryHours)))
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

        private fun write(block: suspend () -> Unit) = queue.enqueue { database.withTransaction { block() } }

        private fun newGroup(
            id: String,
            name: String,
            hours: Int,
        ): MuscleGroupEntity {
            val metadata = newSyncedMetadata(id, clock.instant())
            return MuscleGroupEntity(
                id = metadata.id,
                createdAt = metadata.createdAt,
                updatedAt = metadata.updatedAt,
                deletedAt = metadata.deletedAt,
                localRevision = metadata.localRevision,
                syncedRevision = metadata.syncedRevision,
                name = name,
                nameChangedAt = metadata.createdAt,
                recoverySeconds = recoverySeconds(hours),
                recoverySecondsChangedAt = metadata.createdAt,
                archived = false,
                archivedChangedAt = metadata.createdAt,
                defaultKey = null,
                defaultKeyChangedAt = metadata.createdAt,
            )
        }
    }

private fun MuscleGroupEntity.metadata() =
    SyncedMetadata(id, createdAt, updatedAt, deletedAt, localRevision, syncedRevision)
