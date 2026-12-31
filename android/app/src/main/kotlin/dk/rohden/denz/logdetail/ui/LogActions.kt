package dk.rohden.denz.logdetail.ui

import androidx.lifecycle.SavedStateHandle
import dk.rohden.denz.R
import dk.rohden.denz.data.program.PlanWriter
import dk.rohden.denz.data.workout.ClosedWorkouts
import dk.rohden.denz.data.workout.LoggedWorkout
import dk.rohden.denz.designsystem.DraftKey
import dk.rohden.denz.designsystem.MessagePrompt
import dk.rohden.denz.designsystem.SetDraft
import dk.rohden.denz.designsystem.TypedValues
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.workout.AddSet
import dk.rohden.denz.domain.workout.ChangeStatus
import dk.rohden.denz.domain.workout.Discard
import dk.rohden.denz.domain.workout.EditNote
import dk.rohden.denz.domain.workout.NoChange
import dk.rohden.denz.domain.workout.NoteTarget
import dk.rohden.denz.domain.workout.RemoveSet
import dk.rohden.denz.domain.workout.RequiredValues
import dk.rohden.denz.domain.workout.Restore
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.Workout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.util.Locale

/** What the edits of the log add to the stored workout. */
data class LogEdits(
    val drafts: Map<DraftKey, SetDraft>,
    val savedProgramId: String?,
    val undo: UndoPrompt?,
    val message: MessagePrompt?,
)

/** Edits a logged workout. No edit ever touches a plan; saving as a session only adds a new one. */
class LogActions internal constructor(
    private val logged: LoggedWorkout,
    private val savedState: SavedStateHandle,
    private val scope: CoroutineScope,
    private val closedWorkouts: ClosedWorkouts,
    private val planWriter: PlanWriter,
    private val ids: IdGenerator,
    private val units: () -> UnitDefaults,
) {
    private val typed =
        TypedValues(savedState, scope, { logged.current?.set(it) }, logged::apply)

    val offers = LogOffers()

    val session =
        SessionSaving(savedState, scope, planWriter, ids, offers) {
            flush()
            logged.current
        }

    internal val state: Flow<LogEdits> =
        combine(
            typed.drafts,
            session.savedProgramId,
            offers.prompt,
            combine(logged.writeFailed, session.failed) { write, save -> write || save },
        ) { drafts, saved, undo, failed ->
            LogEdits(
                drafts = drafts,
                savedProgramId = saved,
                undo = undo,
                message = MessagePrompt(0, R.string.workout_write_failed).takeIf { failed },
            )
        }

    internal fun restoreTyped(units: suspend () -> UnitDefaults) = typed.restore(units)

    fun type(
        setId: String,
        field: SetField,
        text: String,
        locale: Locale,
    ) = typed.type(setId, field, text, locale, units())

    /** Stores what is typed and still waiting, as before the screen is left. */
    fun flush() = typed.flush()

    /** A completed set becomes skipped; any other becomes completed with what its fields show. */
    fun toggleCompleted(setId: String) {
        flush()
        val edit = logged.current?.let { toggled(it, setId) } ?: return
        logged.apply(edit)
        typed.forget { it.setId == setId }
    }

    private fun toggled(
        workout: Workout,
        setId: String,
    ): ChangeStatus? {
        val entry = workout.entryOfSet(setId)
        val set = workout.set(setId)
        return when {
            entry == null || set == null -> {
                null
            }

            set.status == SetStatus.Known.COMPLETED -> {
                ChangeStatus(setId, SetStatus.Known.SKIPPED, set.values)
            }

            else -> {
                val values = shownValues(entry, set, typed.drafts.value)
                ChangeStatus(setId, SetStatus.Known.COMPLETED, values)
                    .takeIf { RequiredValues.missing(entry, values).isEmpty() }
            }
        }
    }

    fun addSet(exerciseEntryId: String) {
        flush()
        val workout = logged.current ?: return
        val entry = workout.exercise(exerciseEntryId) ?: return
        logged.apply(AddSet(entry.id, AddSet.logged(workout, entry, ids.newId())))
    }

    /** [exerciseName] names the set in the offer to undo. */
    fun removeSet(
        setId: String,
        exerciseName: String,
    ) {
        flush()
        val edit = RemoveSet(setId)
        val inverse = logged.current?.let(edit::inverse)
        if (inverse == null || inverse == NoChange) return
        logged.apply(edit)
        typed.forget { it.setId == setId }
        offers.offer(R.string.workout_set_removed, exerciseName) { logged.apply(inverse) }
    }

    fun writeNote(
        target: NoteTarget,
        text: String,
    ) = logged.apply(EditNote(target, text.ifEmpty { null }))

    fun discard() {
        flush()
        val name = logged.current?.name ?: return
        logged.apply(Discard())
        closedWorkouts.discarded(name) { logged.apply(Restore) }
    }

    fun messageHandled() {
        logged.writeFailureShown()
        session.failureShown()
    }
}
