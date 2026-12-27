package dk.rohden.denz.data.gym

import androidx.room.withTransaction
import dk.rohden.denz.R
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.sync.DefaultIds
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.exercise.NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.ignoringCase
import dk.rohden.denz.domain.gym.BODYWEIGHT_KEY
import dk.rohden.denz.domain.portable.GymEquipmentV2
import dk.rohden.denz.domain.portable.GymV2
import dk.rohden.denz.domain.portable.PortableFileV3
import dk.rohden.denz.domain.portable.PortableValidator
import dk.rohden.denz.domain.portable.StoredGym
import dk.rohden.denz.domain.portable.StoredGymEquipment
import dk.rohden.denz.domain.portable.gymShareFile
import dk.rohden.denz.domain.portable.takeCodePoints
import dk.rohden.denz.portable.data.ExportedUnit
import dk.rohden.denz.portable.data.GymLine
import dk.rohden.denz.portable.data.ImportTarget
import dk.rohden.denz.portable.data.PlannedRoot
import dk.rohden.denz.portable.data.PlannedRow
import dk.rohden.denz.portable.data.SectionPlan
import dk.rohden.denz.portable.data.UnitHandler
import dk.rohden.denz.portable.data.toStored
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.time.Instant
import javax.inject.Inject

/** Gyms as units of a file. An imported gym is always a new one, whatever default key the file gives it. */
class GymUnitHandler
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val ids: IdGenerator,
        @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
    ) : UnitHandler {
        override val order = 4
        override val countLabel = R.plurals.import_count_gym

        override suspend fun needs(file: PortableFileV3): Map<String, List<String>> =
            file.gyms.associate { gym -> gym.ref to gym.equipment.map { it.equipment } }

        override suspend fun plan(
            file: PortableFileV3,
            planned: Map<String, PlannedRow>,
            needed: Set<String>,
            target: ImportTarget?,
        ): SectionPlan {
            // Only the root can be a needed gym, as nothing refers to one.
            val item =
                file.gyms.firstOrNull { it.ref in needed }
                    ?: return SectionPlan(emptyMap(), emptySet(), emptyList(), insert = {})
            val id = ids.newId()
            val name = unusedName(item.name.trim())
            // Two items of a file can stand for one of the user's, which then has one row, an available one first.
            val equipment =
                item.equipment
                    .sortedByDescending { it.available }
                    .map { planned.getValue(it.equipment).id to it }
                    .distinctBy { it.first }
            val bodyweight = DefaultIds.of("equipment", BODYWEIGHT_KEY)
            val availableTypes =
                equipment.count { (equipmentId, entry) ->
                    entry.available && equipmentId != bodyweight
                }
            return SectionPlan(
                rows = mapOf(item.ref to PlannedRow(id, name)),
                reused = emptySet(),
                created = listOf(id),
                insert = { now -> insert(id, name, item, equipment, now) },
                root = PlannedRoot(id, name, R.string.import_type_gym, icon = null),
                lines = listOf(GymLine(name, availableTypes.takeUnless { item.everythingAvailable })),
                stillFits = { name.ignoringCase() !in liveNames() },
            )
        }

        private suspend fun liveNames(): Set<String> =
            database.gymDao().findLive().mapTo(mutableSetOf()) { it.name.trim().ignoringCase() }

        /** [name], or else with the first number from 2 that no live gym has, cut so that it is not too long. */
        private suspend fun unusedName(name: String): String {
            val taken = liveNames()
            val numbered =
                generateSequence(2) { it + 1 }.map {
                    val suffix = " ($it)"
                    name.takeCodePoints(NAME_MAX_CODE_POINTS - suffix.length).trim() + suffix
                }
            return (sequenceOf(name) + numbered).first { it.ignoringCase() !in taken }
        }

        private suspend fun insert(
            id: String,
            name: String,
            item: GymV2,
            equipment: List<Pair<String, GymEquipmentV2>>,
            now: Instant,
        ) {
            val gym =
                newGym(
                    id = id,
                    name = name,
                    now = now,
                    everythingAvailable = item.everythingAvailable,
                    platesUnlimited = item.platesUnlimited,
                )
            database.gymDao().insert(listOf(gym))
            database.gymInventoryDao().insertEquipment(
                equipment.map { (equipmentId, entry) ->
                    newGymEquipment(id, equipmentId, entry.available, now).copy(
                        rangeFromKg = entry.rangeFromKg,
                        rangeToKg = entry.rangeToKg,
                        rangeStepKg = entry.rangeStepKg,
                        barWeightKg = entry.barWeightKg,
                    )
                },
            )
            database.gymInventoryDao().insertPlates(
                item.plates.map { newGymPlate(gymPlateId(id, it.weightKg), id, it.weightKg, it.pairs, now) },
            )
        }

        override suspend fun isLive(id: String): Boolean =
            database.gymDao().findByIdIncludingDeleted(id)?.let { it.deletedAt == null } == true

        override suspend fun delete(
            ids: List<String>,
            now: Instant,
        ) = ids.forEach { id ->
            val gym = database.gymDao().findByIdIncludingDeleted(id)?.takeIf { it.deletedAt == null }
            if (gym != null) database.tombstoneGym(gym, now)
        }

        /** Null when the gym is gone or cannot be made into a valid file. */
        suspend fun export(gymId: String): ExportedUnit? {
            val stored = database.withTransaction { stored(gymId) } ?: return null
            return withContext(dispatcher) {
                val file = gymShareFile(stored)
                ExportedUnit(file.gyms.single().name, file).takeIf { PortableValidator.validate(file) == null }
            }
        }

        private suspend fun stored(gymId: String): StoredGym? {
            val gym =
                database.gymDao().findByIdIncludingDeleted(gymId)?.takeIf { it.deletedAt == null }
                    ?: return null
            val types = database.equipmentDao().findLive().associateBy { it.id }
            val rows =
                database.gymInventoryDao().findLiveEquipment(gymId).mapNotNull { row ->
                    types[row.equipmentId]?.let {
                        StoredGymEquipment(
                            equipment = it.toStored(),
                            available = row.available,
                            rangeFromKg = row.rangeFromKg,
                            rangeToKg = row.rangeToKg,
                            rangeStepKg = row.rangeStepKg,
                            barWeightKg = row.barWeightKg,
                        )
                    }
                }
            return StoredGym(
                name = gym.name,
                everythingAvailable = gym.everythingAvailable,
                platesUnlimited = gym.platesUnlimited,
                equipment = rows,
                plates = database.gymInventoryDao().findLivePlates(gymId).map { it.toPlate() },
            )
        }

        /**
         * Adds the default gyms of the bundled [file] that have no row, deleted rows included, with change time 0 in
         * every field. For a caller that is in a transaction.
         */
        suspend fun addMissingDefaults(
            file: PortableFileV3,
            now: Instant,
        ) {
            val gyms = database.gymDao()
            val byId = file.gyms.associateBy { DefaultIds.of("gym", checkNotNull(it.defaultKey)) }
            val missing = byId - gyms.findIdsIncludingDeleted(byId.keys.toList()).toSet()
            gyms.insert(
                missing.map { (id, item) ->
                    newGym(
                        id = id,
                        name = item.name,
                        now = now,
                        changedAt = Instant.EPOCH,
                        everythingAvailable = item.everythingAvailable,
                        platesUnlimited = item.platesUnlimited,
                        defaultKey = item.defaultKey,
                    )
                },
            )
        }
    }
