package dk.rohden.denz.exercises.ui

import dk.rohden.denz.R
import dk.rohden.denz.data.masterdata.ExerciseOptionRepository
import dk.rohden.denz.data.masterdata.NewOption
import dk.rohden.denz.domain.exercise.WeightConvention
import kotlinx.coroutines.Deferred

/** Takes options out of the editor's list, and puts the last one back on undo. */
class OptionRemovals internal constructor(
    private val exerciseId: String,
    private val repository: ExerciseOptionRepository,
    private val current: () -> List<DraftOption>,
    private val set: (List<DraftOption>) -> Unit,
    private val typeName: (equipmentId: String) -> String,
    private val changed: () -> Unit,
) {
    /** The one that was last removed or archived, with the place it had. */
    private var taken: Pair<DraftOption, Int>? = null

    /** Archived here, and maybe not read back yet. */
    internal val archivedHere = mutableMapOf<String, DraftOption>()

    private val removal = RemovalPrompts()

    internal val prompts: Prompts get() = removal.state.value

    /** Deletes the option. The answer is false when it has to stay, which [stays] then undoes here. */
    fun remove(id: String): Deferred<Boolean>? {
        val name = take(id) ?: return null
        removal.offerUndo(R.string.exercise_option_removed, name) { bringBack { repository.restore(exerciseId, it) } }
        changed()
        return repository.remove(id)
    }

    /**
     * Puts back an option that was not deleted. When the delete was [refused], that is said and archiving offered;
     * one that could not be stored says nothing.
     */
    internal fun stays(
        id: String,
        refused: Boolean,
    ) {
        bringBack {}
        if (refused) {
            removal.refuse { archive(id) }
        } else {
            prompts.undo?.let { removal.undoHandled(it.id) }
        }
        changed()
    }

    fun archive(id: String) {
        val name = take(id) ?: return
        taken?.let { archivedHere[id] = it.first }
        repository.archive(id)
        removal.offerUndo(R.string.item_archived, name) { bringBack { repository.unarchive(exerciseId, it) } }
        changed()
    }

    fun undo(promptId: Long) {
        removal.undo(promptId)
        changed()
    }

    fun promptHandled(promptId: Long) {
        removal.undoHandled(promptId)
        changed()
    }

    fun archiveInstead(promptId: Long) {
        removal.archiveInstead(promptId)
        changed()
    }

    fun refusalHandled(promptId: Long) {
        removal.refusalHandled(promptId)
        changed()
    }

    /** Those that are out of the list and can still come back. */
    internal fun held(): List<DraftOption> = listOfNotNull(taken?.first) + archivedHere.values

    /** The option [id] is back in the list by other means. */
    internal fun forget(id: String) {
        if (taken?.first?.id == id) taken = null
        archivedHere.remove(id)
    }

    /** Takes the option out of the list and returns the name of its type. */
    private fun take(id: String): String? {
        val options = current()
        val index = options.indexOfFirst { it.id == id }
        if (index < 0) return null
        val option = options[index]
        taken = option to index
        set(options - option)
        return typeName(option.equipmentId)
    }

    private fun bringBack(store: (NewOption) -> Unit) {
        val (option, index) = taken ?: return
        forget(option.id)
        val options = current()
        if (options.has(option.equipmentId, WeightConvention.fromCode(option.convention))) return
        set(options.toMutableList().apply { add(index.coerceAtMost(size), option) })
        store(option.toNewOption())
    }
}
