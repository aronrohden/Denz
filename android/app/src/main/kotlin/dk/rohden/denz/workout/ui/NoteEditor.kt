package dk.rohden.denz.workout.ui

import dk.rohden.denz.data.workout.MachineNoteRepository
import dk.rohden.denz.domain.workout.EditNote
import dk.rohden.denz.domain.workout.NoteTarget
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutEdit

/** Stores the notes of a workout while they are typed. A text that is not a valid note is not stored. */
class NoteEditor internal constructor(
    private val apply: (WorkoutEdit) -> Unit,
    private val machineNotes: MachineNoteRepository,
    private val active: () -> Workout?,
    private val reference: () -> WorkoutReference,
) {
    fun write(
        note: EditedNote,
        text: String,
    ) {
        val target =
            when (note.kind) {
                NoteKind.WORKOUT -> NoteTarget.WholeWorkout
                NoteKind.EXERCISE -> NoteTarget.Exercise(note.id)
                NoteKind.SET -> NoteTarget.OfSet(note.id)
                NoteKind.MACHINE -> return writeMachineNote(note.id, text)
            }
        if (active() != null) apply(EditNote(target, text.ifEmpty { null }))
    }

    private fun writeMachineNote(
        entryId: String,
        text: String,
    ) {
        val gymId = reference().machineNotes?.gymId ?: return
        val exerciseId = active()?.exercise(entryId)?.exerciseId ?: return
        machineNotes.write(exerciseId, gymId, text)
    }
}
