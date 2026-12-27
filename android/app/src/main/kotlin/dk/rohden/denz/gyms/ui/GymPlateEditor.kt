package dk.rohden.denz.gyms.ui

import androidx.lifecycle.SavedStateHandle
import dk.rohden.denz.R
import dk.rohden.denz.data.gym.GymInventoryEditing
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.domain.gym.Plate
import dk.rohden.denz.domain.gym.PlateInput
import dk.rohden.denz.domain.gym.parsePlateWeight
import java.util.Locale

private const val ADDING = "addingPlate"

/** The plate set of a gym. Every change is stored at once. */
class GymPlateEditor internal constructor(
    private val gymId: String,
    private val savedState: SavedStateHandle,
    private val editing: GymInventoryEditing,
    private val inventory: () -> GymInventoryUiState,
    private val changed: () -> Unit,
) {
    private var removed: Plate? = null
    private var lastPromptId = 0L

    internal var undo: UndoPrompt? = null
        private set

    internal val adding: Boolean get() = savedState[ADDING] ?: false

    fun setUnlimited(unlimited: Boolean) = editing.setPlatesUnlimited(gymId, unlimited)

    fun openSheet() = showSheet(true)

    fun closeSheet() = showSheet(false)

    /** [input] is read in the shown unit and the number format of [locale]. An unusable plate is not added. */
    fun add(
        input: String,
        pairs: Int,
        locale: Locale,
    ) {
        val plate = parsePlateWeight(input, locale, inventory().weightUnit, inventory().plates)
        if (plate !is PlateInput.Valid) return
        editing.setPlatePairs(gymId, plate.weightKg, pairs)
        closeSheet()
    }

    fun setPairs(
        plate: Plate,
        pairs: Int,
    ) = editing.setPlatePairs(gymId, plate.weightKg, pairs)

    /** [label] names the plate in the undo prompt. */
    fun remove(
        plate: Plate,
        label: String,
    ) {
        editing.setPlatePairs(gymId, plate.weightKg, 0)
        removed = plate
        undo = UndoPrompt(++lastPromptId, R.string.gym_plate_removed, label)
        changed()
    }

    fun undoRemove(promptId: Long) {
        if (undo?.id != promptId) return
        removed?.let { setPairs(it, it.pairs) }
        dismissUndo(promptId)
    }

    fun dismissUndo(promptId: Long) {
        if (undo?.id != promptId) return
        undo = null
        changed()
    }

    private fun showSheet(show: Boolean) {
        savedState[ADDING] = show
        changed()
    }
}
