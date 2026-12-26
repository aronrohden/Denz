package dk.rohden.denz.data.masterdata

import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.sync.changeField
import dk.rohden.denz.data.sync.deleteRecord
import dk.rohden.denz.data.sync.newSyncedMetadata
import dk.rohden.denz.data.sync.restoreRecord
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import java.time.Clock
import java.time.Instant
import javax.inject.Inject

/**
 * The equipment options of an exercise. An exercise has each pair of equipment and convention once, and the options of
 * an unsupported exercise are not changed. Writes are queued.
 */
class ExerciseOptionRepository
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val queue: LocalUserWriteQueue,
        private val clock: Clock,
    ) {
        /** Does nothing when there is no such exercise or it has the pair already. */
        fun add(
            exerciseId: String,
            option: NewOption,
        ) = write { insert(exerciseId, option) }

        /** Does nothing when the exercise has the pair already. */
        fun setConvention(
            id: String,
            convention: WeightConvention.Known,
        ) = write {
            val row = editable(id)?.takeIf { it.deletedAt == null } ?: return@write
            if (exists(row.exerciseId, row.equipmentId, convention, except = id)) return@write
            val change =
                changeField(
                    row.metadata(),
                    row.convention,
                    convention.code,
                    row.conventionChangedAt,
                    clock.instant(),
                ) ?: return@write
            database.exerciseOptionDao().update(
                row.copy(
                    convention = convention.code,
                    conventionChangedAt = change.changedAt,
                    updatedAt = change.metadata.updatedAt,
                    localRevision = change.metadata.localRevision,
                ),
            )
        }

        fun remove(id: String) =
            write {
                val row = editable(id) ?: return@write
                val deleted = deleteRecord(row.metadata(), clock.instant())
                database.exerciseOptionDao().update(
                    row.copy(
                        deletedAt = deleted.deletedAt,
                        updatedAt = deleted.updatedAt,
                        localRevision = deleted.localRevision,
                    ),
                )
            }

        /**
         * Undoes [remove]: the option comes back with its convention, threshold and place. One that was removed before
         * it was ever stored is added.
         */
        fun restore(
            exerciseId: String,
            option: NewOption,
        ) = write {
            val row = database.exerciseOptionDao().findByIdIncludingDeleted(option.id)
            if (row == null) {
                insert(exerciseId, option)
                return@write
            }
            val convention = WeightConvention.fromCode(row.convention)
            if (editable(option.id) == null || exists(exerciseId, row.equipmentId, convention, except = row.id)) {
                return@write
            }
            val restored = restoreRecord(row.metadata(), clock.instant())
            database.exerciseOptionDao().update(
                row.copy(
                    deletedAt = restored.deletedAt,
                    updatedAt = restored.updatedAt,
                    localRevision = restored.localRevision,
                ),
            )
        }

        private suspend fun insert(
            exerciseId: String,
            option: NewOption,
        ) {
            val refused =
                !database.hasSupportedExercise(exerciseId) ||
                    database.exerciseOptionDao().findByIdIncludingDeleted(option.id) != null ||
                    exists(exerciseId, option.equipmentId, option.convention, except = option.id)
            if (!refused) database.exerciseOptionDao().insert(listOf(newOption(exerciseId, option, clock.instant())))
        }

        private suspend fun editable(id: String): ExerciseEquipmentOptionEntity? =
            database
                .exerciseOptionDao()
                .findByIdIncludingDeleted(id)
                ?.takeIf { database.hasSupportedExercise(it.exerciseId) }

        private suspend fun exists(
            exerciseId: String,
            equipmentId: String,
            convention: WeightConvention,
            except: String,
        ): Boolean =
            database.exerciseOptionDao().findLive().any {
                it.id != except &&
                    it.exerciseId == exerciseId &&
                    it.equipmentId == equipmentId &&
                    it.convention == convention.code
            }

        private fun write(block: suspend () -> Unit) = queue.enqueueTransaction(database, block)
    }

/** Whether the exercise is there, and stored in a way that this version can read and therefore change. */
internal suspend fun DenzDatabase.hasSupportedExercise(id: String): Boolean {
    val exercise = exerciseDao().findByIdIncludingDeleted(id)?.takeIf { it.deletedAt == null } ?: return false
    return TrackingType.fromCode(exercise.trackingType) is TrackingType.Known &&
        exerciseOptionDao().findLive().none {
            it.exerciseId == id && WeightConvention.fromCode(it.convention) is WeightConvention.Unknown
        }
}

internal fun newOption(
    exerciseId: String,
    option: NewOption,
    now: Instant,
): ExerciseEquipmentOptionEntity {
    val metadata = newSyncedMetadata(option.id, now)
    return ExerciseEquipmentOptionEntity(
        id = metadata.id,
        createdAt = metadata.createdAt,
        updatedAt = metadata.updatedAt,
        deletedAt = metadata.deletedAt,
        localRevision = metadata.localRevision,
        syncedRevision = metadata.syncedRevision,
        exerciseId = exerciseId,
        exerciseIdChangedAt = now,
        equipmentId = option.equipmentId,
        equipmentIdChangedAt = now,
        convention = option.convention.code,
        conventionChangedAt = now,
        position = option.position,
        positionChangedAt = now,
        pbMinReps = null,
        pbMinRepsChangedAt = now,
        pbMinDistanceM = null,
        pbMinDistanceMChangedAt = now,
        archived = false,
        archivedChangedAt = now,
        defaultKey = null,
        defaultKeyChangedAt = now,
    )
}
