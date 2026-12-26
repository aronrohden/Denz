package dk.rohden.denz.exercises.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import dk.rohden.denz.data.masterdata.Equipment
import dk.rohden.denz.data.masterdata.ExerciseOptionRepository
import dk.rohden.denz.data.masterdata.NewOption
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.exercise.WeightConvention
import java.io.Serializable

private const val OPTIONS = "options"
private const val SHEET_OPTION = "sheetOptionId"
private const val SHEET_EQUIPMENT = "sheetEquipmentId"
private const val SHEET_DUPLICATE = "sheetDuplicate"
private const val SHEET_ARCHIVED = "sheetArchivedDuplicate"

/** An option as the editor holds it, so that it survives process death also before the exercise is stored. */
internal data class DraftOption(
    val id: String,
    val equipmentId: String,
    val convention: String,
    val position: Int,
) : Serializable {
    fun toNewOption() = NewOption(id, equipmentId, WeightConvention.fromCode(convention), position)

    private companion object {
        private const val serialVersionUID = 1L
    }
}

/** The option whose details are open. [selected] is the convention it has, or would get by default. */
@Immutable
data class OptionSheet(
    val equipment: String,
    val selected: WeightConvention,
    /** The picked convention is taken by another option, so nothing was stored. */
    val duplicate: Boolean,
    /** The picked convention belongs to an archived option, so nothing was stored either. */
    val archivedDuplicate: Boolean = false,
)

/** The exercise's equipment options, in the user's order. */
class EditorOptions internal constructor(
    private val savedState: SavedStateHandle,
    private val idGenerator: IdGenerator,
    private val exerciseId: String,
    private val repository: ExerciseOptionRepository,
    private val stored: () -> List<DraftOption>,
    private val archived: () -> List<DraftOption>,
    /** Every equipment type that is not deleted. */
    private val equipment: () -> List<Equipment>,
    private val recordsWeight: () -> Boolean,
    private val changed: () -> Unit,
) {
    /** Removing and archiving an option, and what can be undone. */
    val removals =
        OptionRemovals(
            exerciseId = exerciseId,
            repository = repository,
            current = ::current,
            set = ::set,
            typeName = { id -> equipment().firstOrNull { it.id == id }?.name.orEmpty() },
            changed = changed,
        )

    // One of a type that was deleted elsewhere is hidden.
    internal fun current(): List<DraftOption> {
        val draft = savedState.get<ArrayList<DraftOption>>(OPTIONS) ?: return stored()
        val known = equipment().mapTo(mutableSetOf()) { it.id }
        return draft.filter { it.equipmentId in known }
    }

    internal fun sheet(): OptionSheet? {
        val option = current().firstOrNull { it.id == savedState.get<String>(SHEET_OPTION) }
        val equipmentId = option?.equipmentId ?: savedState[SHEET_EQUIPMENT]
        val type = equipment().firstOrNull { it.id == equipmentId } ?: return null
        return OptionSheet(
            equipment = type.name,
            selected = option?.let { WeightConvention.fromCode(it.convention) } ?: type.defaultConvention,
            duplicate = savedState[SHEET_DUPLICATE] ?: false,
            archivedDuplicate = savedState[SHEET_ARCHIVED] ?: false,
        )
    }

    /**
     * Adds the type with its default convention, or brings the archived option with that pair back. When the exercise
     * has the pair already, the sheet asks for another convention first; without weight there is none to choose, so
     * nothing is added.
     */
    fun add(equipmentId: String) {
        val type = equipment().firstOrNull { it.id == equipmentId } ?: return
        if (!current().has(equipmentId, type.defaultConvention)) {
            append(equipmentId, type.defaultConvention)
        } else if (recordsWeight()) {
            show(equipmentId = equipmentId, duplicate = true)
        }
    }

    /** Opens the details of an option, or closes them. */
    fun showDetails(optionId: String?) = show(optionId = optionId)

    fun chooseConvention(convention: WeightConvention.Known) {
        val options = current()
        val option = options.firstOrNull { it.id == savedState.get<String>(SHEET_OPTION) }
        val equipmentId = option?.equipmentId ?: savedState.get<String>(SHEET_EQUIPMENT) ?: return
        val duplicate = options.filter { it.id != option?.id }.has(equipmentId, convention)
        // An option that is there cannot take over the pair of an archived one.
        val archivedDuplicate = !duplicate && option != null && shelved(equipmentId, convention) != null
        if (duplicate || archivedDuplicate) {
            savedState[SHEET_DUPLICATE] = duplicate
            savedState[SHEET_ARCHIVED] = archivedDuplicate
            changed()
            return
        }
        if (option == null) {
            append(equipmentId, convention)
        } else {
            set(options.map { if (it.id == option.id) it.copy(convention = convention.code) else it })
            repository.setConvention(option.id, convention)
        }
        show()
    }

    private fun shelved(
        equipmentId: String,
        convention: WeightConvention,
    ): DraftOption? =
        (archived() + removals.archivedHere.values).firstOrNull {
            it.equipmentId == equipmentId && it.convention == convention.code
        }

    private fun append(
        equipmentId: String,
        convention: WeightConvention,
    ) {
        val options = current()
        val shelved = shelved(equipmentId, convention)
        if (shelved != null) {
            removals.forget(shelved.id)
            set((options + shelved).sortedBy { it.position })
            repository.unarchive(exerciseId, shelved.toNewOption())
            return
        }
        // Also after the removed and archived ones, so that bringing one back puts it where it was.
        val last = (options + archived() + removals.held()).maxOfOrNull { it.position } ?: -1
        val option = DraftOption(idGenerator.newId(), equipmentId, convention.code, last + 1)
        set(options + option)
        repository.add(exerciseId, option.toNewOption())
    }

    private fun show(
        optionId: String? = null,
        equipmentId: String? = null,
        duplicate: Boolean = false,
    ) {
        savedState[SHEET_OPTION] = optionId
        savedState[SHEET_EQUIPMENT] = equipmentId
        savedState[SHEET_DUPLICATE] = duplicate
        savedState[SHEET_ARCHIVED] = false
        changed()
    }

    private fun set(options: List<DraftOption>) {
        savedState[OPTIONS] = ArrayList(options)
        changed()
    }
}

internal fun List<DraftOption>.has(
    equipmentId: String,
    convention: WeightConvention,
) = any { it.equipmentId == equipmentId && it.convention == convention.code }
