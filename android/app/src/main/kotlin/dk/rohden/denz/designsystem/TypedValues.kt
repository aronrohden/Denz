package dk.rohden.denz.designsystem

import androidx.lifecycle.SavedStateHandle
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.workout.EditValues
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.domain.workout.with
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

private const val DEBOUNCE_MILLIS = 300L

/** Saved state keys of what is typed but not stored: the set and the field, with the text and its locale. */
private const val TYPED_PREFIX = "typed/"

/**
 * The values typed into the fields of a workout's sets. A typed value is stored once typing pauses; until then, and
 * while it cannot be stored, its text is kept in [savedState].
 */
class TypedValues(
    private val savedState: SavedStateHandle,
    private val scope: CoroutineScope,
    /** The set as it is now, or null when it cannot be edited any more. */
    private val set: (String) -> WorkoutSet?,
    private val apply: (EditValues) -> Unit,
) {
    private val typedDrafts = MutableStateFlow<Map<DraftKey, SetDraft>>(emptyMap())
    private val debounces = mutableMapOf<DraftKey, Job>()

    val drafts: StateFlow<Map<DraftKey, SetDraft>> = typedDrafts.asStateFlow()

    /** A valid value waits for a pause, an invalid one is never stored, and an empty one removes what was entered. */
    fun type(
        setId: String,
        field: SetField,
        text: String,
        locale: Locale,
        units: UnitDefaults,
    ) {
        if (set(setId) == null) return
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

    /** Stores [value], over anything typed in that field. */
    fun enter(
        set: WorkoutSet,
        field: SetField,
        value: Double,
    ) {
        forget { it == DraftKey(set.id, field) }
        apply(EditValues(set.id, set.values.with(field, value)))
    }

    fun forget(which: (DraftKey) -> Boolean) {
        drafts.value.keys
            .filter(which)
            .forEach { savedState.remove<Array<String>>(it.saved) }
        typedDrafts.update { typed -> typed.filterKeys { !which(it) } }
    }

    /** Takes up what was typed before the process ended, once [units] has waited for the workout to be read. */
    fun restore(units: suspend () -> UnitDefaults) {
        val kept =
            savedState.keys().filter { it.startsWith(TYPED_PREFIX) }.mapNotNull { key ->
                val (setId, field) = key.removePrefix(TYPED_PREFIX).split('/')
                savedState.get<Array<String>>(key)?.let { DraftKey(setId, SetField.valueOf(field)) to it }
            }
        if (kept.isEmpty()) return
        scope.launch {
            val shown = units()
            kept.forEach { (key, typed) ->
                type(key.setId, key.field, typed[0], Locale.forLanguageTag(typed[1]), shown)
            }
        }
    }

    private fun commit(key: DraftKey) {
        val draft = drafts.value[key] ?: return
        val stored = set(key.setId) ?: return
        if (draft.value != null) {
            enter(stored, key.field, draft.value)
        } else if (stored.status != SetStatus.Known.COMPLETED) {
            // The empty field stays as it is; a completed set keeps every value it needs.
            apply(EditValues(stored.id, stored.values.with(key.field, null)))
        }
    }
}

private val DraftKey.saved: String get() = "$TYPED_PREFIX$setId/${field.name}"
