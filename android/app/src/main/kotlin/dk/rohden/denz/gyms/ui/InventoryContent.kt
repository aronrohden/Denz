package dk.rohden.denz.gyms.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.data.gym.GymEquipment
import dk.rohden.denz.data.gym.GymInventory
import dk.rohden.denz.domain.exercise.NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.cutForDisplay
import dk.rohden.denz.domain.exercise.isValidIncrementKg
import dk.rohden.denz.domain.gym.DetailKind
import dk.rohden.denz.domain.gym.Plate
import dk.rohden.denz.domain.gym.WeightRange
import dk.rohden.denz.domain.gym.defaultBarWeightKg
import dk.rohden.denz.domain.gym.detailKindOf
import dk.rohden.denz.domain.units.WeightUnit
import java.text.Collator

/** What an equipment row says about the weights of an available type. */
sealed interface EquipmentSummary {
    data class Range(
        val range: WeightRange,
    ) : EquipmentSummary

    data class Bar(
        val kilograms: Double,
    ) : EquipmentSummary

    data class DefaultStep(
        val kilograms: Double,
    ) : EquipmentSummary

    data object Available : EquipmentSummary
}

@Immutable
data class GymEquipmentUiRow(
    val id: String,
    val name: String,
    /** Null when the type is not available. */
    val summary: EquipmentSummary?,
    /** Whether the type has weights of its own that can be set. */
    val opensDetail: Boolean,
) {
    val available: Boolean get() = summary != null
}

/** The sheet with the weights of one type; the stored values are null where the default applies. */
@Immutable
data class GymDetailSheet(
    val equipmentId: String,
    val name: String,
    val kind: DetailKind,
    val range: WeightRange?,
    val barWeightKg: Double?,
    val defaultBarWeightKg: Double,
)

@Immutable
data class GymInventoryUiState(
    val everythingAvailable: Boolean = true,
    val platesUnlimited: Boolean = true,
    val weightUnit: WeightUnit = WeightUnit.KG,
    /** The available types first, each group by name. */
    val equipment: List<GymEquipmentUiRow> = emptyList(),
    /** Heaviest first. */
    val plates: List<Plate> = emptyList(),
    val detail: GymDetailSheet? = null,
    val addingPlate: Boolean = false,
)

/** A gym's inventory as the editor lists it, prepared once for each change of it. */
internal class InventoryContent(
    inventory: GymInventory,
) {
    val everythingAvailable = inventory.everythingAvailable
    val platesUnlimited = inventory.platesUnlimited
    val plates = inventory.plates
    private val types = inventory.equipment.associateBy { it.equipmentId }
    val rows = inventory.equipment.toRows()

    fun detail(equipmentId: String?): GymDetailSheet? {
        val type = types[equipmentId]?.takeIf { it.opensDetail() } ?: return null
        return GymDetailSheet(
            equipmentId = type.equipmentId,
            name = type.name.cutForDisplay(NAME_MAX_CODE_POINTS),
            kind = detailKindOf(type.convention),
            range = type.range,
            barWeightKg = type.barWeightKg,
            defaultBarWeightKg = defaultBarWeightKg(type.defaultKey),
        )
    }
}

private fun GymEquipment.opensDetail() = available && detailKindOf(convention) != DetailKind.AVAILABILITY_ONLY

private fun List<GymEquipment>.toRows(): List<GymEquipmentUiRow> {
    val collator = Collator.getInstance()
    return sortedWith(
        compareByDescending<GymEquipment> { it.available }
            .thenBy(collator) { it.name }
            .thenBy { it.equipmentId },
    ).map {
        GymEquipmentUiRow(
            id = it.equipmentId,
            name = it.name.cutForDisplay(NAME_MAX_CODE_POINTS),
            summary = if (it.available) it.summary() else null,
            opensDetail = it.opensDetail(),
        )
    }
}

private fun GymEquipment.summary(): EquipmentSummary =
    when (detailKindOf(convention)) {
        DetailKind.BAR -> {
            EquipmentSummary.Bar(barWeightKg ?: defaultBarWeightKg(defaultKey))
        }

        DetailKind.RANGE -> {
            range?.let(EquipmentSummary::Range)
                ?: defaultIncrementKg?.takeIf(::isValidIncrementKg)?.let(EquipmentSummary::DefaultStep)
                ?: EquipmentSummary.Available
        }

        DetailKind.AVAILABILITY_ONLY -> {
            EquipmentSummary.Available
        }
    }
