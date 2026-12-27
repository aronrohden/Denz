package dk.rohden.denz.data.gym

import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.domain.gym.DefaultGym
import dk.rohden.denz.domain.gym.DefaultGymResolver
import dk.rohden.denz.domain.gym.GymCandidate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import javax.inject.Inject

/** A live gym with what a list says about it. */
data class GymOverview(
    val id: String,
    val name: String,
    val isDefault: Boolean,
    val everythingAvailable: Boolean,
    /** The available equipment types besides Bodyweight. Says nothing when everything is available. */
    val availableTypes: Int,
)

fun interface GymOverviewSource {
    /** Every gym that is not deleted, in no particular order. */
    fun observe(): Flow<List<GymOverview>>
}

class GymRepository
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val preferences: UserPreferencesRepository,
    ) : GymOverviewSource {
        override fun observe(): Flow<List<GymOverview>> =
            combine(
                database.gymDao().observeLive(),
                database.gymEquipmentDao().observeAvailableCounts(),
                preferences.observe(),
            ) { gyms, counts, stored ->
                val default =
                    DefaultGymResolver.resolve(
                        gyms.map { GymCandidate(it.id, it.createdAt) },
                        stored?.defaultGymId,
                    )
                val typesByGym = counts.associate { it.gymId to it.types }
                gyms.map {
                    GymOverview(
                        id = it.id,
                        name = it.name,
                        isDefault = default == DefaultGym.Stored(it.id),
                        everythingAvailable = it.everythingAvailable,
                        availableTypes = typesByGym[it.id] ?: 0,
                    )
                }
            }
    }
