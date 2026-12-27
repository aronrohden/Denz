package dk.rohden.denz.domain.gym

import java.text.Collator

/** The default key of the equipment type that every gym has. */
const val BODYWEIGHT_KEY = "equipment.bodyweight"

/** A live gym, as far as support needs it. */
data class SupportGym(
    val id: String,
    val name: String,
    val isDefault: Boolean,
    val everythingAvailable: Boolean,
)

/** An equipment type that is not deleted, archived or not. */
data class SupportEquipment(
    val id: String,
    val name: String,
    val defaultKey: String?,
)

sealed interface Support {
    data object Supported : Support

    /** The missing equipment types, by name. */
    data class Missing(
        val equipmentIds: List<String>,
    ) : Support
}

/** Id and name are null for the gym with everything available that stands in when there is none. */
data class GymSupport(
    val gymId: String?,
    val name: String?,
    val support: Support,
)

/**
 * Whether each gym has the [required] equipment, the default gym first and the others by name. Required ids that are
 * not in [equipment] are ignored. [inventories] holds the available equipment ids of each configured gym.
 */
fun supportFor(
    required: Set<String>,
    gyms: List<SupportGym>,
    inventories: Map<String, Set<String>>,
    equipment: List<SupportEquipment>,
): List<GymSupport> {
    if (gyms.isEmpty()) return listOf(GymSupport(gymId = null, name = null, support = Support.Supported))
    val collator = Collator.getInstance()
    val needed =
        equipment
            .filter { it.id in required && it.defaultKey != BODYWEIGHT_KEY }
            .sortedWith(compareBy<SupportEquipment, String>(collator) { it.name }.thenBy { it.id })
            .map { it.id }
    return gyms
        .sortedWith(
            compareByDescending<SupportGym> { it.isDefault }
                .thenBy(collator) { it.name }
                .thenBy { it.id },
        ).map { gym ->
            val available = inventories[gym.id].orEmpty()
            val missing = if (gym.everythingAvailable) emptyList() else needed.filterNot { it in available }
            GymSupport(gym.id, gym.name, if (missing.isEmpty()) Support.Supported else Support.Missing(missing))
        }
}
