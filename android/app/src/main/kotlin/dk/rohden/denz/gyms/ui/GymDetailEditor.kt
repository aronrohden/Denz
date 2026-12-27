package dk.rohden.denz.gyms.ui

import androidx.lifecycle.SavedStateHandle
import dk.rohden.denz.data.gym.GymInventoryEditing
import dk.rohden.denz.domain.format.MAX_DECIMAL_INPUT_LENGTH
import dk.rohden.denz.domain.gym.DetailKind
import dk.rohden.denz.domain.gym.RangeInput
import dk.rohden.denz.domain.gym.WeightRange
import dk.rohden.denz.domain.gym.parseBarWeight
import dk.rohden.denz.domain.gym.parseRange
import dk.rohden.denz.domain.units.UnitInputResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private const val OPEN_ID = "detailEquipmentId"

// A typed detail that is still to be stored: its type, and the kilograms, where none stands for the default.
private const val PENDING_ID = "pendingDetailEquipmentId"
private const val PENDING_BAR = "pendingDetailIsBar"
private const val PENDING_KILOGRAMS = "pendingDetailKilograms"

/** The sheet with one type's weights. A usable value is stored a short while after typing stops. */
class GymDetailEditor internal constructor(
    private val gymId: String,
    private val savedState: SavedStateHandle,
    private val editing: GymInventoryEditing,
    private val scope: CoroutineScope,
    private val inventory: () -> GymInventoryUiState,
    private val changed: () -> Unit,
) {
    private var write: Job? = null

    internal val openId: String? get() = savedState[OPEN_ID]

    fun open(equipmentId: String) {
        store()
        savedState[OPEN_ID] = equipmentId
        changed()
    }

    fun close() {
        store()
        savedState[OPEN_ID] = null
        changed()
    }

    /** The fields as typed, in the shown unit and the number format of [locale]. */
    fun changeRange(
        from: String,
        to: String,
        step: String,
        locale: Locale,
    ) {
        val sheet = inventory().detail ?: return
        val unit = inventory().weightUnit
        when (val input = parseRange(from.bounded(), to.bounded(), step.bounded(), locale, unit, sheet.range)) {
            is RangeInput.Valid -> hold(sheet.equipmentId, bar = false, input.range.toValues())
            RangeInput.Empty -> hold(sheet.equipmentId, bar = false, doubleArrayOf())
            is RangeInput.Invalid -> drop()
        }
    }

    /** An empty input is the default bar weight. */
    fun changeBarWeight(
        input: String,
        locale: Locale,
    ) {
        val sheet = inventory().detail ?: return
        val parsed = parseBarWeight(input.bounded(), locale, inventory().weightUnit)
        when {
            input.isBlank() -> hold(sheet.equipmentId, bar = true, doubleArrayOf())
            parsed is UnitInputResult.Valid -> hold(sheet.equipmentId, true, doubleArrayOf(parsed.canonicalValue))
            else -> drop()
        }
    }

    fun useDefault() {
        val sheet = inventory().detail ?: return
        hold(sheet.equipmentId, bar = sheet.kind == DetailKind.BAR, doubleArrayOf())
        store()
    }

    /** Stores what was typed without waiting for typing to stop. */
    fun store() {
        write?.cancel()
        val equipmentId = savedState.get<String>(PENDING_ID) ?: return
        val kilograms = savedState.get<DoubleArray>(PENDING_KILOGRAMS) ?: return
        savedState[PENDING_ID] = null
        if (savedState.get<Boolean>(PENDING_BAR) == true) {
            editing.setBarWeight(gymId, equipmentId, kilograms.firstOrNull())
        } else {
            editing.setRange(gymId, equipmentId, kilograms.toRange())
        }
    }

    private fun hold(
        equipmentId: String,
        bar: Boolean,
        kilograms: DoubleArray,
    ) {
        savedState[PENDING_ID] = equipmentId
        savedState[PENDING_BAR] = bar
        savedState[PENDING_KILOGRAMS] = kilograms
        write?.cancel()
        write =
            scope.launch {
                delay(EDIT_DEBOUNCE_MILLIS)
                store()
            }
    }

    private fun drop() {
        write?.cancel()
        savedState[PENDING_ID] = null
    }

    private fun String.bounded() = take(MAX_DECIMAL_INPUT_LENGTH + 1)

    private fun WeightRange.toValues() = doubleArrayOf(fromKg, toKg, stepKg)

    private fun DoubleArray.toRange() = if (isEmpty()) null else WeightRange(this[0], this[1], this[2])
}
