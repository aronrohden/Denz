package dk.rohden.denz.workout.ui

import dk.rohden.denz.data.gym.EquipmentAtGym
import dk.rohden.denz.data.gym.GymOverview
import dk.rohden.denz.data.gym.GymOverviewSource
import dk.rohden.denz.data.gym.GymWeights
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.text.Collator
import javax.inject.Inject

/** What a workout reads about gyms. */
class WorkoutGymReader
    @Inject
    constructor(
        private val overviews: GymOverviewSource,
        private val weights: GymWeights,
    ) {
        /** The default gym first and the others by name. */
        fun observeGyms(): Flow<List<GymOverview>> =
            overviews.observe().map { gyms ->
                val collator = Collator.getInstance()
                gyms.sortedWith(
                    compareByDescending<GymOverview> { it.isDefault }
                        .thenBy(collator) { it.name }
                        .thenBy { it.id },
                )
            }

        /** By equipment id. A null gym id means the default gym. */
        fun observeEquipment(
            gymId: String?,
            equipmentIds: Set<String>,
        ): Flow<Map<String, EquipmentAtGym>> {
            if (equipmentIds.isEmpty()) return flowOf(emptyMap())
            val each = equipmentIds.map { id -> weights.observe(gymId, id).map { id to it } }
            return combine(each) { it.toMap() }
        }
    }
