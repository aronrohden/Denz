package dk.rohden.denz.data.gym

import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.gym.DefaultGym
import dk.rohden.denz.domain.gym.GymSupport
import dk.rohden.denz.domain.gym.SupportEquipment
import dk.rohden.denz.domain.gym.SupportGym
import dk.rohden.denz.domain.gym.supportFor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import javax.inject.Inject

/** Which gyms have the equipment a program or other feature plans to use. */
class GymSupportReader
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val preferences: UserPreferencesRepository,
        @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
    ) {
        fun observe(required: Set<String>): Flow<List<GymSupport>> =
            combine(
                database.gymDao().observeLive(),
                database.gymInventoryDao().observeAvailableEquipment(),
                database.equipmentDao().observeLive(),
                preferences.observe(),
            ) { gyms, rows, types, stored ->
                val default = defaultOf(gyms, stored?.defaultGymId)
                supportFor(
                    required = required,
                    gyms =
                        gyms.map {
                            SupportGym(it.id, it.name, default == DefaultGym.Stored(it.id), it.everythingAvailable)
                        },
                    inventories =
                        rows.groupBy({ it.gymId }, { it.equipmentId }).mapValues { (_, ids) -> ids.toSet() },
                    equipment = types.map { SupportEquipment(it.id, it.name, it.defaultKey) },
                )
            }.distinctUntilChanged()
                .flowOn(dispatcher)
    }
