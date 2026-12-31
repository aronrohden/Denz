package dk.rohden.denz.data.workout

import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.enqueueTransaction
import dk.rohden.denz.data.masterdata.metadata
import dk.rohden.denz.data.sync.DefaultIds
import dk.rohden.denz.data.sync.changeField
import dk.rohden.denz.data.sync.newSyncedMetadata
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.domain.workout.WorkoutRules
import dk.rohden.denz.domain.workout.ellipsized
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import javax.inject.Inject

/** The machine settings of each exercise at each gym. The id comes from the two, so that devices share the note. */
class MachineNoteRepository
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val queue: LocalUserWriteQueue,
        private val clock: Clock,
    ) {
        /** By exercise id; an exercise without a note at the gym has no entry. */
        fun observe(
            gymId: String,
            exerciseIds: Set<String>,
        ): Flow<Map<String, String>> =
            database
                .machineNoteDao()
                .observe(exerciseIds.map { noteId(it, gymId) })
                .map { rows ->
                    rows.filter { it.text.isNotEmpty() }.associate {
                        it.exerciseId to
                            it.text.ellipsized(WorkoutRules.MACHINE_NOTE_MAX_CODE_POINTS)
                    }
                }.distinctUntilChanged()

        /** Stores [text] as typed; a text that is not a valid note changes nothing. */
        fun write(
            exerciseId: String,
            gymId: String,
            text: String,
        ) {
            if (!WorkoutRules.isValidMachineNote(text)) return
            queue.enqueueTransaction(database) {
                val dao = database.machineNoteDao()
                val id = noteId(exerciseId, gymId)
                val stored = dao.findIncludingDeleted(id)
                if (stored != null) {
                    stored.withText(text, clock.instant())?.let { dao.update(it) }
                } else if (text.isNotEmpty()) {
                    dao.insert(newNote(id, exerciseId, gymId, text, clock.instant()))
                }
            }
        }

        private fun noteId(
            exerciseId: String,
            gymId: String,
        ) = DefaultIds.derived("machine_setting_note", exerciseId, gymId)
    }

private fun newNote(
    id: String,
    exerciseId: String,
    gymId: String,
    text: String,
    now: Instant,
): MachineSettingNoteEntity {
    val metadata = newSyncedMetadata(id, now)
    return MachineSettingNoteEntity(
        id = metadata.id,
        createdAt = metadata.createdAt,
        updatedAt = metadata.updatedAt,
        deletedAt = metadata.deletedAt,
        localRevision = metadata.localRevision,
        syncedRevision = metadata.syncedRevision,
        exerciseId = exerciseId,
        exerciseIdChangedAt = now,
        gymId = gymId,
        gymIdChangedAt = now,
        text = text,
        textChangedAt = now,
    )
}

/** Null when the text is already stored. */
private fun MachineSettingNoteEntity.withText(
    new: String,
    now: Instant,
): MachineSettingNoteEntity? {
    val change = changeField(metadata(), text, new, textChangedAt, now) ?: return null
    return copy(
        text = new,
        textChangedAt = change.changedAt,
        updatedAt = change.metadata.updatedAt,
        localRevision = change.metadata.localRevision,
    )
}
