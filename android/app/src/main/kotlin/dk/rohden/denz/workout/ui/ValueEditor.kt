package dk.rohden.denz.workout.ui

import androidx.lifecycle.SavedStateHandle
import dk.rohden.denz.data.program.ProgramRepository
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.workout.EditValues
import dk.rohden.denz.domain.workout.IncreaseSuggestion
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.ValueSteps
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.domain.workout.get
import dk.rohden.denz.domain.workout.with
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

private const val DEBOUNCE_MILLIS = 300L

/** Saved state keys of what is typed but not stored: the set and the field, with the text and its locale. */
private const val TYPED_PREFIX = "typed/"

/**
 * Types, steps and picks the values of a workout's sets. A typed value is stored once typing pauses; until then, and
 * while it cannot be stored, its text is kept in [savedState].
 */
class ValueEditor internal constructor(
    private val savedState: SavedStateHandle,
    private val scope: CoroutineScope,
    private val store: ActiveWorkoutStore,
    private val programs: ProgramRepository,
    private val active: () -> Workout?,
    private val reference: () -> WorkoutReference,
) {
    private val typedDrafts = MutableStateFlow<Map<DraftKey, SetDraft>>(emptyMap())
    private val debounces = mutableMapOf<DraftKey, Job>()

    internal val drafts: StateFlow<Map<DraftKey, SetDraft>> = typedDrafts.asStateFlow()

    init {
        restore()
    }

    /** A valid value waits for a pause, an invalid one is never stored, and an empty one removes what was entered. */
    fun type(
        setId: String,
        field: SetField,
        text: String,
        locale: Locale,
        units: UnitDefaults = reference().units,
    ) {
        if (active()?.set(setId) == null) return
        val key = DraftKey(setId, field)
        debounces.remove(key)?.cancel()
        savedState[key.saved] = arrayOf(text, locale.toLanguageTag())
        when (val input = parseSetInput(field, text, units, locale)) {
            is SetInput.Invalid -> {
                typedDrafts.update { it + (key to SetDraft(text, input.error)) }
            }

            is SetInput.Valid -> {
                typedDrafts.update { it + (key to SetDraft(text, value = input.value)) }
                debounces[key] =
                    scope.launch {
                        delay(DEBOUNCE_MILLIS)
                        debounces.remove(key)
                        commit(key)
                    }
            }
        }
    }

    /** Stores what is typed and still waiting, as before the screen is left. */
    fun flush() {
        debounces.keys.toList().forEach { key ->
            debounces.remove(key)?.cancel()
            commit(key)
        }
    }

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
        nextValue(entry, set, field, up)?.let { enter(set, field, it) }
    }

    fun useWeight(
        setId: String,
        kilograms: Double,
    ) {
        flush()
        active()?.set(setId)?.let { enter(it, SetField.WEIGHT, kilograms) }
    }

    /** Forgets what was typed but not stored, so that the fields show the stored values again. */
    fun clearDrafts(setId: String) {
        flush()
        forget { it.setId == setId }
    }

    /** Puts the suggested weight on the pending working sets, over anything typed there. */
    fun useSuggestion(exerciseEntryId: String) {
        flush()
        val entry = active()?.exercise(exerciseEntryId) ?: return
        val edit = reference().suggestion(entry)?.let { IncreaseSuggestion.apply(entry, it) } ?: return
        forget { it.setId in edit.values.keys && it.field == SetField.WEIGHT }
        store.apply(edit)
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

    private fun commit(key: DraftKey) {
        val draft = drafts.value[key] ?: return
        val set = active()?.set(key.setId) ?: return
        if (draft.value != null) {
            enter(set, key.field, draft.value)
        } else if (set.status == SetStatus.Known.PENDING) {
            // The empty field stays as it is; a completed set keeps every value it needs.
            store.apply(EditValues(set.id, set.values.with(key.field, null)))
        }
    }

    private fun enter(
        set: WorkoutSet,
        field: SetField,
        value: Double,
    ) {
        forget { it == DraftKey(set.id, field) }
        store.apply(EditValues(set.id, set.values.with(field, value)))
    }

    private fun forget(which: (DraftKey) -> Boolean) {
        drafts.value.keys
            .filter(which)
            .forEach { savedState.remove<Array<String>>(it.saved) }
        typedDrafts.update { typed -> typed.filterKeys { !which(it) } }
    }

    private fun restore() {
        val kept =
            savedState.keys().filter { it.startsWith(TYPED_PREFIX) }.mapNotNull { key ->
                val (setId, field) = key.removePrefix(TYPED_PREFIX).split('/')
                savedState.get<Array<String>>(key)?.let { DraftKey(setId, SetField.valueOf(field)) to it }
            }
        if (kept.isEmpty()) return
        scope.launch {
            val units = programs.observeUnits().first()
            store.ensureLoaded()
            kept.forEach { (key, typed) ->
                type(key.setId, key.field, typed[0], Locale.forLanguageTag(typed[1]), units)
            }
        }
    }
}

private val DraftKey.saved: String get() = "$TYPED_PREFIX$setId/${field.name}"
