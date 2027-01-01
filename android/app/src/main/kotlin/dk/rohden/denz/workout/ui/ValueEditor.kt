package dk.rohden.denz.workout.ui

import androidx.lifecycle.SavedStateHandle
import dk.rohden.denz.data.program.ProgramRepository
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.designsystem.DraftKey
import dk.rohden.denz.designsystem.SetDraft
import dk.rohden.denz.designsystem.TypedValues
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.workout.IncreaseSuggestion
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.ValueSteps
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutEdit
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.domain.workout.get
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import java.util.Locale

/** Types, steps and picks the values of the active workout's sets. */
class ValueEditor internal constructor(
    savedState: SavedStateHandle,
    scope: CoroutineScope,
    private val store: ActiveWorkoutStore,
    private val apply: (WorkoutEdit) -> Unit,
    programs: ProgramRepository,
    private val active: () -> Workout?,
    private val reference: () -> WorkoutReference,
) {
    private val typed = TypedValues(savedState, scope, { active()?.set(it) }, apply)

    internal val drafts: StateFlow<Map<DraftKey, SetDraft>> = typed.drafts

    init {
        typed.restore {
            programs.observeUnits().first().also { store.ensureLoaded() }
        }
    }

    fun type(
        setId: String,
        field: SetField,
        text: String,
        locale: Locale,
    ) = typed.type(setId, field, text, locale, reference().units)

    /** Stores what is typed and still waiting, as before the screen is left. */
    fun flush() = typed.flush()

    /** Moves a value one step, from what is stored or prefilled. */
    fun step(
        setId: String,
        field: SetField,
        up: Boolean,
    ) {
        flush()
        val current = active() ?: return
        val entry = current.entryOfSet(setId)
        val set = current.set(setId)
        if (entry == null || set == null) return
        nextValue(entry, set, field, up)?.let { typed.enter(set, field, it) }
    }

    fun useWeight(
        setId: String,
        kilograms: Double,
    ) {
        flush()
        active()?.set(setId)?.let { typed.enter(it, SetField.WEIGHT, kilograms) }
    }

    /** Forgets what was typed but not stored, so that the fields show the stored values again. */
    fun clearDrafts(setId: String) {
        flush()
        typed.forget { it.setId == setId }
    }

    /** Puts the suggested weight on the pending working sets, over anything typed there. */
    fun useSuggestion(exerciseEntryId: String) {
        flush()
        val entry = active()?.exercise(exerciseEntryId) ?: return
        val edit = reference().suggestion(entry)?.let { IncreaseSuggestion.apply(entry, it) } ?: return
        typed.forget { it.setId in edit.values.keys && it.field == SetField.WEIGHT }
        apply(edit)
    }

    private fun nextValue(
        entry: WorkoutExercise,
        set: WorkoutSet,
        field: SetField,
        up: Boolean,
    ): Double? {
        val shown = shownValues(entry, set, reference().prefill(entry), emptyMap())
        val profile = reference().equipmentOf(entry)?.profile
        val steps = ValueSteps.of(field, shown[field], profile, reference().units)
        return if (up) steps?.up else steps?.down
    }
}
