package dk.rohden.denz.exercises.ui

import androidx.lifecycle.SavedStateHandle
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.exercise.ExistingName
import dk.rohden.denz.domain.exercise.NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.exercise.validateName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val NEW_ID = "newId"
private const val NAME = "name"
private const val NAME_UNSTORED = "nameUnstored"

/** How long typing has to stop before a value is stored. */
internal const val EDIT_DEBOUNCE_MILLIS = 300L

/** More than any valid name needs, so that a huge paste is not kept. */
internal const val MAX_RETAINED_NAME_LENGTH = 4 * NAME_MAX_CODE_POINTS

/**
 * The id of the edited item. A new item's id is taken when its editor opens and kept with the draft, so that a restored
 * process never adds a second item.
 */
internal fun SavedStateHandle.editorId(
    openedId: String?,
    idGenerator: IdGenerator,
): String = openedId ?: get<String>(NEW_ID) ?: idGenerator.newId().also { set(NEW_ID, it) }

/** The typed name of an item, kept with the screen and passed to [save] once it is valid. */
internal class NameDraft(
    private val savedState: SavedStateHandle,
    private val save: (String) -> Unit,
) {
    /** The names of the other items of the same kind. */
    var others = emptyList<ExistingName>()
    private var write: Job? = null

    val text: String? get() = savedState[NAME]

    val error: NameError? get() = text?.let { (validateName(it, others) as? NameResult.Invalid)?.error }

    fun change(
        input: String,
        scope: CoroutineScope,
    ) {
        savedState[NAME] = input.take(MAX_RETAINED_NAME_LENGTH)
        savedState[NAME_UNSTORED] = true
        write?.cancel()
        write =
            scope.launch {
                delay(EDIT_DEBOUNCE_MILLIS)
                store()
            }
    }

    /** Stores a valid name that is still waiting. */
    fun store() {
        if (savedState.get<Boolean>(NAME_UNSTORED) != true) return
        val name = text?.let { (validateName(it, others) as? NameResult.Valid)?.name } ?: return
        save(name)
        savedState[NAME_UNSTORED] = false
    }
}
