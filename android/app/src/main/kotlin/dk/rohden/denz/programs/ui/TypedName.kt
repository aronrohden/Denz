package dk.rohden.denz.programs.ui

import androidx.lifecycle.SavedStateHandle
import dk.rohden.denz.domain.program.PlanEdit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** A name field, which keeps what is typed also while it cannot be stored. */
internal data class NameField(
    /** Null shows the stored name. */
    val text: String? = null,
    /** Counts the times the field was taken back to the stored name. */
    val resets: Int = 0,
)

/** What is typed in one name field, kept over process death until it is stored. */
internal class TypedName(
    private val savedState: SavedStateHandle,
    private val key: String,
    /** Null when the text cannot be stored. */
    private val edit: (String) -> PlanEdit?,
) {
    private val unstoredKey = "${key}Unstored"
    val field = MutableStateFlow(NameField(savedState[key]))

    private val unstored: Boolean
        get() = savedState.get<Boolean>(unstoredKey) == true

    fun type(input: String): PlanEdit? {
        savedState[key] = input
        savedState[unstoredKey] = true
        field.update { it.copy(text = input) }
        return edit(input)
    }

    /** What was typed and not stored, as after process death. */
    fun unstoredEdit(): PlanEdit? =
        field.value.text
            ?.takeIf { unstored }
            ?.let(edit)

    fun written(written: PlanEdit) {
        if (holds(written)) savedState[unstoredKey] = false
    }

    fun rejected(rejected: PlanEdit) {
        if (holds(rejected)) reset()
    }

    /** Shows a stored name that was changed elsewhere, as by sync, unless something typed is still waiting. */
    fun follow(stored: PlanEdit) {
        if (!unstored && !holds(stored)) reset()
    }

    fun clear() {
        forget()
        field.update { NameField(resets = it.resets) }
    }

    private fun reset() {
        forget()
        field.update { NameField(resets = it.resets + 1) }
    }

    private fun forget() {
        savedState.remove<String>(key)
        savedState.remove<Boolean>(unstoredKey)
    }

    private fun holds(other: PlanEdit) = field.value.text?.let(edit) == other
}
