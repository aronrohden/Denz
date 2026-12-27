package dk.rohden.denz.data.masterdata

import androidx.room.withTransaction
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.sync.SyncedMetadata
import dk.rohden.denz.data.sync.deleteRecord
import dk.rohden.denz.data.sync.restoreRecord
import dk.rohden.denz.data.user.LocalUserWriteQueue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant

/** Archive, delete and undo of an exercise; one that is referred to can only be archived. */
internal class ExerciseArchive(
    private val database: DenzDatabase,
    private val queue: LocalUserWriteQueue,
    private val clock: Clock,
    private val referenceChecks: Set<ExerciseReferenceCheck>,
) : ExerciseArchiving {
    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeReferences(id: String): Flow<ExerciseReferences> =
        database
            .exerciseOptionDao()
            .observeIds(id)
            .distinctUntilChanged()
            .flatMapLatest { optionIds ->
                val options =
                    optionIds.map { optionId ->
                        referenceChecks
                            .observeOptionReferenced(optionId)
                            .map { optionId.takeIf { _ -> it } }
                    }
                val referredOptions =
                    if (options.isEmpty()) flowOf(emptySet()) else combine(options) { it.filterNotNull().toSet() }
                combine(referenceChecks.observeExerciseReferenced(id), referredOptions) { exercise, referred ->
                    // An option that is referred to makes its exercise so too.
                    ExerciseReferences(exercise || referred.isNotEmpty(), referred)
                }
            }.distinctUntilChanged()

    override fun setArchived(
        id: String,
        archived: Boolean,
    ) = queue.enqueueTransaction(database) {
        database.changeExercise(id, clock) { row, now -> row.withArchived(archived, now) }
    }

    // Deciding and deleting in one transaction, so that an exercise that came into use meanwhile stays.
    override suspend fun delete(id: String): DeletedExercise? =
        queue.submit {
            database.withTransaction {
                if (observeReferences(id).first().exercise) {
                    null
                } else {
                    val optionDao = database.exerciseOptionDao()
                    val now = clock.instant()
                    val options = optionDao.findLive().filter { it.exerciseId == id }
                    options.forEach { optionDao.update(it.withMetadata(deleteRecord(it.metadata(), now))) }
                    database.exerciseDao().findByIdIncludingDeleted(id)?.let {
                        database.exerciseDao().update(it.withMetadata(deleteRecord(it.metadata(), now)))
                    }
                    DeletedExercise(id, options.map { it.id })
                }
            }
        }

    override fun restore(deleted: DeletedExercise) =
        queue.enqueueTransaction(database) {
            val now = clock.instant()
            database.exerciseDao().findByIdIncludingDeleted(deleted.id)?.let {
                database.exerciseDao().update(it.withMetadata(restoreRecord(it.metadata(), now)))
            }
            deleted.optionIds.forEach { optionId ->
                val optionDao = database.exerciseOptionDao()
                optionDao.findByIdIncludingDeleted(optionId)?.let {
                    optionDao.update(it.withMetadata(restoreRecord(it.metadata(), now)))
                }
            }
        }
}

/** Does nothing when there is no such exercise or nothing changes. */
internal suspend fun DenzDatabase.changeExercise(
    id: String,
    clock: Clock,
    change: (ExerciseEntity, Instant) -> ExerciseEntity,
) {
    val row = exerciseDao().findByIdIncludingDeleted(id)?.takeIf { it.deletedAt == null } ?: return
    val changed = change(row, clock.instant())
    if (changed != row) exerciseDao().update(changed)
}

internal fun ExerciseEntity.withMetadata(metadata: SyncedMetadata) =
    copy(deletedAt = metadata.deletedAt, updatedAt = metadata.updatedAt, localRevision = metadata.localRevision)

internal fun ExerciseEquipmentOptionEntity.withMetadata(metadata: SyncedMetadata) =
    copy(deletedAt = metadata.deletedAt, updatedAt = metadata.updatedAt, localRevision = metadata.localRevision)
