package dk.rohden.denz.data.masterdata

import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.sync.SyncedMetadata
import dk.rohden.denz.data.sync.changeField
import dk.rohden.denz.data.sync.newSyncedMetadata
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.domain.exercise.ExistingName
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.exercise.validateName
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import javax.inject.Inject

data class Variation(
    val id: String,
    val name: String,
    val archived: Boolean,
)

/** Writes are queued, so they are finished also when the screen that made them is gone. */
class VariationRepository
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
                usage = { database.exerciseUsageDao().observeVariationUsage(it) },
                usedIds = { database.exerciseUsageDao().observeUsedVariationIds() },
                used = { database.exerciseUsageDao().countVariationUsage(it) > 0 },
                find = { database.variationDao().findByIdIncludingDeleted(it) },
                update = { database.variationDao().update(it) },
                archive = { archived, now ->
                    changeField(metadata(), this.archived, archived, archivedChangedAt, now)?.let {
                        copy(
                            archived = archived,
                            archivedChangedAt = it.changedAt,
                            updatedAt = it.metadata.updatedAt,
                            localRevision = it.metadata.localRevision,
                        )
                    } ?: this
                },
                withMetadata = VariationEntity::withMetadata,
            )

        /** Every variation that is not deleted, archived ones included. */
        fun observe(): Flow<List<Variation>> =
            database.variationDao().observeLive().map { variations ->
                variations.map { Variation(it.id, it.name, it.archived) }
            }

        /**
         * Renames the variation [id], or adds it when there is none yet. An invalid name is not stored, and a deleted
         * variation stays deleted.
         */
        fun saveName(
            id: String,
            name: String,
        ) = queue.enqueueTransaction(database) {
            val dao = database.variationDao()
            val others = dao.findLive().filter { it.id != id }.map { ExistingName(it.name, it.archived) }
            val valid = validateName(name, others) as? NameResult.Valid ?: return@enqueueTransaction
            val stored = dao.findByIdIncludingDeleted(id)
            when {
                stored == null -> {
                    dao.insert(listOf(newVariation(id, valid.name, clock.instant())))
                }

                stored.deletedAt == null -> {
                    val change =
                        changeField(stored.metadata(), stored.name, valid.name, stored.nameChangedAt, clock.instant())
                            ?: return@enqueueTransaction
                    dao.update(
                        stored.copy(
                            name = valid.name,
                            nameChangedAt = change.changedAt,
                            updatedAt = change.metadata.updatedAt,
                            localRevision = change.metadata.localRevision,
                        ),
                    )
                }
            }
        }
    }

internal fun newVariation(
    id: String,
    name: String,
    now: Instant,
    changedAt: Instant = now,
    defaultKey: String? = null,
): VariationEntity {
    val metadata = newSyncedMetadata(id, now)
    return VariationEntity(
        id = metadata.id,
        createdAt = metadata.createdAt,
        updatedAt = metadata.updatedAt,
        deletedAt = metadata.deletedAt,
        localRevision = metadata.localRevision,
        syncedRevision = metadata.syncedRevision,
        name = name,
        nameChangedAt = changedAt,
        archived = false,
        archivedChangedAt = changedAt,
        defaultKey = defaultKey,
        defaultKeyChangedAt = changedAt,
    )
}

internal fun VariationEntity.withMetadata(metadata: SyncedMetadata) =
    copy(deletedAt = metadata.deletedAt, updatedAt = metadata.updatedAt, localRevision = metadata.localRevision)
