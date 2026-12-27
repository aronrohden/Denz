package dk.rohden.denz.data.masterdata

import androidx.room.withTransaction
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.sync.changeField
import dk.rohden.denz.data.sync.deleteRecord
import dk.rohden.denz.data.sync.newSyncedMetadata
import dk.rohden.denz.data.sync.restoreRecord
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.domain.exercise.PB_MIN_REPS
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.isValidPbDistanceM
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.completeWith
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.Instant
import javax.inject.Inject

/**
 * The equipment options of an exercise. An exercise has each pair of equipment and convention once, archived options
 * included, and the options of an unsupported exercise are not changed. An option that a log refers to keeps its
 * convention and can only be archived. Writes are queued.
 */
class ExerciseOptionRepository
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val queue: LocalUserWriteQueue,
        private val clock: Clock,
        private val referenceChecks: Set<@JvmSuppressWildcards ExerciseReferenceCheck>,
    ) {
        /** Does nothing when there is no such exercise or it has the pair already; an archived one comes back. */
        fun add(
            exerciseId: String,
            option: NewOption,
        ) = write { insert(exerciseId, option) }

        /** Does nothing when the exercise has the pair already or a log refers to the option. */
        fun setConvention(
            id: String,
            convention: WeightConvention.Known,
        ) = write {
            val row = editable(id)?.takeIf { it.deletedAt == null } ?: return@write
            if (referenceChecks.observeOptionReferenced(id).first()) return@write
            if (database.hasOption(row.exerciseId, row.equipmentId, convention, except = id)) return@write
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

        /** No value follows the global default. */
        fun setPbMinReps(
            id: String,
            reps: Int?,
        ) {
            require(reps == null || reps in PB_MIN_REPS)
            write {
                val row = editable(id)?.takeIf { it.deletedAt == null } ?: return@write
                val change =
                    changeField(row.metadata(), row.pbMinReps, reps, row.pbMinRepsChangedAt, clock.instant())
                        ?: return@write
                database.exerciseOptionDao().update(
                    row.copy(
                        pbMinReps = reps,
                        pbMinRepsChangedAt = change.changedAt,
                        updatedAt = change.metadata.updatedAt,
                        localRevision = change.metadata.localRevision,
                    ),
                )
            }
        }

        /** In metres; no value counts any distance. */
        fun setPbMinDistance(
            id: String,
            metres: Double?,
        ) {
            require(metres == null || isValidPbDistanceM(metres))
            write {
                val row = editable(id)?.takeIf { it.deletedAt == null } ?: return@write
                val change =
                    changeField(
                        row.metadata(),
                        row.pbMinDistanceM,
                        metres,
                        row.pbMinDistanceMChangedAt,
                        clock.instant(),
                    ) ?: return@write
                database.exerciseOptionDao().update(
                    row.copy(
                        pbMinDistanceM = metres,
                        pbMinDistanceMChangedAt = change.changedAt,
                        updatedAt = change.metadata.updatedAt,
                        localRevision = change.metadata.localRevision,
                    ),
                )
            }
        }

        /** Deletes the option. The answer is false when a log refers to it, and it therefore stays. */
        fun remove(id: String): Deferred<Boolean> {
            val removed = CompletableDeferred<Boolean>()
            queue.enqueue {
                removed.completeWith(
                    runCatching {
                        database.withTransaction {
                            val kept = referenceChecks.observeOptionReferenced(id).first()
                            if (!kept) {
                                editable(id)?.let {
                                    database
                                        .exerciseOptionDao()
                                        .update(it.withMetadata(deleteRecord(it.metadata(), clock.instant())))
                                }
                            }
                            !kept
                        }
                    },
                )
            }
            return removed
        }

        fun archive(id: String) =
            write {
                val row = editable(id)?.takeIf { it.deletedAt == null } ?: return@write
                database.setOptionArchived(row, true, clock)
            }

        /** Brings an archived option back. One that was archived before it was ever stored is added. */
        fun unarchive(
            exerciseId: String,
            option: NewOption,
        ) = write {
            if (database.exerciseOptionDao().findByIdIncludingDeleted(option.id) == null) {
                insert(exerciseId, option)
            } else {
                editable(
                    option.id,
                )?.takeIf { it.deletedAt == null }?.let { database.setOptionArchived(it, false, clock) }
            }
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
            if (editable(option.id) == null ||
                database.hasOption(exerciseId, row.equipmentId, convention, except = row.id)
            ) {
                return@write
            }
            database.exerciseOptionDao().update(row.withMetadata(restoreRecord(row.metadata(), clock.instant())))
        }

        private suspend fun insert(
            exerciseId: String,
            option: NewOption,
        ) {
            val dao = database.exerciseOptionDao()
            val supported = database.hasSupportedExercise(exerciseId)
            if (!supported || dao.findByIdIncludingDeleted(option.id) != null) return
            val archived =
                dao.findLive().firstOrNull {
                    it.archived &&
                        it.exerciseId == exerciseId &&
                        it.equipmentId == option.equipmentId &&
                        it.convention == option.convention.code
                }
            when {
                archived != null -> {
                    database.setOptionArchived(archived, false, clock)
                }

                !database.hasOption(exerciseId, option.equipmentId, option.convention, except = option.id) -> {
                    dao.insert(listOf(newOption(exerciseId, option, clock.instant())))
                }
            }
        }

        private suspend fun editable(id: String): ExerciseEquipmentOptionEntity? =
            database
                .exerciseOptionDao()
                .findByIdIncludingDeleted(id)
                ?.takeIf { database.hasSupportedExercise(it.exerciseId) }

        private fun write(block: suspend () -> Unit) = queue.enqueueTransaction(database, block)
    }

private suspend fun DenzDatabase.setOptionArchived(
    row: ExerciseEquipmentOptionEntity,
    archived: Boolean,
    clock: Clock,
) {
    val change = changeField(row.metadata(), row.archived, archived, row.archivedChangedAt, clock.instant()) ?: return
    exerciseOptionDao().update(
        row.copy(
            archived = archived,
            archivedChangedAt = change.changedAt,
            updatedAt = change.metadata.updatedAt,
            localRevision = change.metadata.localRevision,
        ),
    )
}

/** Whether the exercise has the pair on an option other than [except]. */
private suspend fun DenzDatabase.hasOption(
    exerciseId: String,
    equipmentId: String,
    convention: WeightConvention,
    except: String,
): Boolean =
    exerciseOptionDao().findLive().any {
        it.id != except &&
            it.exerciseId == exerciseId &&
            it.equipmentId == equipmentId &&
            it.convention == convention.code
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
    changedAt: Instant = now,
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
        exerciseIdChangedAt = changedAt,
        equipmentId = option.equipmentId,
        equipmentIdChangedAt = changedAt,
        convention = option.convention.code,
        conventionChangedAt = changedAt,
        position = option.position,
        positionChangedAt = changedAt,
        pbMinReps = option.pbMinReps,
        pbMinRepsChangedAt = changedAt,
        pbMinDistanceM = option.pbMinDistanceM,
        pbMinDistanceMChangedAt = changedAt,
        archived = false,
        archivedChangedAt = changedAt,
        defaultKey = option.defaultKey,
        defaultKeyChangedAt = changedAt,
    )
}
