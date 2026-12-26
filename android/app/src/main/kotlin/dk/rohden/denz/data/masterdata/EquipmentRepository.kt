package dk.rohden.denz.data.masterdata

import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.sync.FieldChange
import dk.rohden.denz.data.sync.changeField
import dk.rohden.denz.data.sync.newSyncedMetadata
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.domain.exercise.ExistingName
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.isValidIncrementKg
import dk.rohden.denz.domain.exercise.validateName
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import javax.inject.Inject

data class Equipment(
    val id: String,
    val name: String,
    val defaultConvention: WeightConvention,
    /** Null for no increment. */
    val defaultIncrementKg: Double?,
    val showInName: Boolean,
    val archived: Boolean,
)

/** What a new equipment type has besides its name. */
data class NewEquipment(
    val defaultConvention: WeightConvention = WeightConvention.Known.TOTAL_INCL_BAR,
    val defaultIncrementKg: Double? = null,
    val showInName: Boolean = true,
)

/** Writes are queued, so they are finished also when the screen that made them is gone. */
class EquipmentRepository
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
                usage = { database.exerciseOptionDao().observeEquipmentUsage(it) },
                usedIds = { database.exerciseOptionDao().observeUsedEquipmentIds() },
                used = { database.exerciseOptionDao().countEquipmentUsage(it) > 0 },
                find = { database.equipmentDao().findByIdIncludingDeleted(it) },
                update = { database.equipmentDao().update(it) },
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
                withMetadata = {
                    copy(deletedAt = it.deletedAt, updatedAt = it.updatedAt, localRevision = it.localRevision)
                },
            )

        /** Every equipment type that is not deleted, archived ones included. */
        fun observe(): Flow<List<Equipment>> =
            database.equipmentDao().observeLive().map { equipment ->
                equipment.map {
                    Equipment(
                        id = it.id,
                        name = it.name,
                        defaultConvention = WeightConvention.fromCode(it.defaultConvention),
                        defaultIncrementKg = it.defaultIncrementKg,
                        showInName = it.showInName,
                        archived = it.archived,
                    )
                }
            }

        /**
         * Renames the type [id], or adds it with [newValues] when there is none yet. An invalid name is not stored,
         * and a deleted type stays deleted.
         */
        fun saveName(
            id: String,
            name: String,
            newValues: NewEquipment,
        ) = write {
            val dao = database.equipmentDao()
            val others = dao.findLive().filter { it.id != id }.map { ExistingName(it.name, it.archived) }
            val valid = validateName(name, others) as? NameResult.Valid ?: return@write
            val stored = dao.findByIdIncludingDeleted(id)
            when {
                stored == null -> {
                    dao.insert(listOf(newEquipment(id, valid.name, newValues)))
                }

                stored.deletedAt == null -> {
                    val change = stored.change(stored.name, valid.name, stored.nameChangedAt) ?: return@write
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

        /** Does nothing when there is no such type, as do the other changes of one value. */
        fun setDefaultConvention(
            id: String,
            convention: WeightConvention,
        ) = edit(id) { stored ->
            stored.change(stored.defaultConvention, convention.code, stored.defaultConventionChangedAt)?.let {
                stored.copy(
                    defaultConvention = convention.code,
                    defaultConventionChangedAt = it.changedAt,
                    updatedAt = it.metadata.updatedAt,
                    localRevision = it.metadata.localRevision,
                )
            }
        }

        fun setDefaultIncrement(
            id: String,
            kilograms: Double?,
        ) = edit(id) { stored ->
            require(kilograms == null || isValidIncrementKg(kilograms))
            stored.change(stored.defaultIncrementKg, kilograms, stored.defaultIncrementKgChangedAt)?.let {
                stored.copy(
                    defaultIncrementKg = kilograms,
                    defaultIncrementKgChangedAt = it.changedAt,
                    updatedAt = it.metadata.updatedAt,
                    localRevision = it.metadata.localRevision,
                )
            }
        }

        fun setShowInName(
            id: String,
            showInName: Boolean,
        ) = edit(id) { stored ->
            stored.change(stored.showInName, showInName, stored.showInNameChangedAt)?.let {
                stored.copy(
                    showInName = showInName,
                    showInNameChangedAt = it.changedAt,
                    updatedAt = it.metadata.updatedAt,
                    localRevision = it.metadata.localRevision,
                )
            }
        }

        private fun <T> EquipmentEntity.change(
            previous: T,
            new: T,
            changedAt: Instant,
        ): FieldChange? = changeField(metadata(), previous, new, changedAt, clock.instant())

        private fun edit(
            id: String,
            changed: (EquipmentEntity) -> EquipmentEntity?,
        ) = write {
            val dao = database.equipmentDao()
            val stored = dao.findByIdIncludingDeleted(id)?.takeIf { it.deletedAt == null } ?: return@write
            changed(stored)?.let { dao.update(it) }
        }

        private fun write(block: suspend () -> Unit) = queue.enqueueTransaction(database, block)

        private fun newEquipment(
            id: String,
            name: String,
            values: NewEquipment,
        ): EquipmentEntity {
            val metadata = newSyncedMetadata(id, clock.instant())
            return EquipmentEntity(
                id = metadata.id,
                createdAt = metadata.createdAt,
                updatedAt = metadata.updatedAt,
                deletedAt = metadata.deletedAt,
                localRevision = metadata.localRevision,
                syncedRevision = metadata.syncedRevision,
                name = name,
                nameChangedAt = metadata.createdAt,
                defaultConvention = values.defaultConvention.code,
                defaultConventionChangedAt = metadata.createdAt,
                defaultIncrementKg = values.defaultIncrementKg,
                defaultIncrementKgChangedAt = metadata.createdAt,
                showInName = values.showInName,
                showInNameChangedAt = metadata.createdAt,
                archived = false,
                archivedChangedAt = metadata.createdAt,
                defaultKey = null,
                defaultKeyChangedAt = metadata.createdAt,
            )
        }
    }
