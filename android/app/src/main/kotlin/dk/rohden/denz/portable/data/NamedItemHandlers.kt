package dk.rohden.denz.portable.data

import dk.rohden.denz.R
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.DefaultContent
import dk.rohden.denz.data.masterdata.EquipmentEntity
import dk.rohden.denz.data.masterdata.MuscleGroupEntity
import dk.rohden.denz.data.masterdata.NewEquipment
import dk.rohden.denz.data.masterdata.VariationEntity
import dk.rohden.denz.data.masterdata.metadata
import dk.rohden.denz.data.masterdata.newEquipment
import dk.rohden.denz.data.masterdata.newGroup
import dk.rohden.denz.data.masterdata.newVariation
import dk.rohden.denz.data.masterdata.withMetadata
import dk.rohden.denz.data.sync.SyncedRecord
import dk.rohden.denz.data.sync.deleteRecord
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.ignoringCase
import dk.rohden.denz.domain.exercise.recoveryHours
import dk.rohden.denz.domain.portable.EquipmentV1
import dk.rohden.denz.domain.portable.MuscleGroupV1
import dk.rohden.denz.domain.portable.NamedItemV1
import dk.rohden.denz.domain.portable.PortableFileV3
import dk.rohden.denz.domain.portable.VariationV1
import java.time.Instant
import javax.inject.Inject

/**
 * Muscle groups, equipment types and variations: the user's default item with the same key is used, otherwise the
 * oldest item with the same name, and otherwise a new one is added, once for all items of the file with that name.
 */
abstract class NamedItemHandler<T : NamedItemV1, E : SyncedRecord>(
    private val table: String,
    private val defaults: DefaultContent,
    private val ids: IdGenerator,
) : UnitHandler {
    protected abstract fun items(file: PortableFileV3): List<T>

    protected abstract suspend fun live(): List<E>

    protected abstract suspend fun find(id: String): E?

    protected abstract fun nameOf(row: E): String

    protected abstract fun newRow(
        id: String,
        item: T,
        now: Instant,
    ): E

    protected abstract suspend fun insert(rows: List<E>)

    protected abstract suspend fun markDeleted(
        row: E,
        now: Instant,
    )

    override suspend fun plan(
        file: PortableFileV3,
        planned: Map<String, PlannedRow>,
        needed: Set<String>,
        target: ImportTarget?,
    ): SectionPlan {
        val stored = live().sortedWith(compareBy({ it.createdAt }, { it.id }))
        val rows = mutableMapOf<String, PlannedRow>()
        val reused = mutableSetOf<String>()
        val new = mutableListOf<Pair<String, T>>()
        for (item in items(file).filter { it.ref in needed }) {
            val name = item.name.trim()
            val match =
                defaults.liveDefault(table, item.defaultKey, ::find)
                    ?: stored.firstOrNull { nameOf(it).trim().ignoringCase() == name.ignoringCase() }
            val twin =
                new.firstOrNull { (_, other) -> other.name.trim().ignoringCase() == name.ignoringCase() }
            rows[item.ref] =
                if (match != null) {
                    reused += match.id
                    PlannedRow(match.id, nameOf(match))
                } else if (twin != null) {
                    PlannedRow(twin.first, twin.second.name.trim())
                } else {
                    val id = ids.newId()
                    new += id to item
                    PlannedRow(id, name)
                }
        }
        return SectionPlan(
            rows = rows,
            reused = reused,
            created = new.map { it.first },
            insert = { now -> insert(new.map { (id, item) -> newRow(id, item, now) }) },
        )
    }

    override suspend fun isLive(id: String): Boolean = find(id)?.let { it.deletedAt == null } == true

    override suspend fun delete(
        ids: List<String>,
        now: Instant,
    ) = ids.forEach { id -> find(id)?.let { markDeleted(it, now) } }
}

class MuscleGroupUnitHandler
    @Inject
    constructor(
        private val database: DenzDatabase,
        defaults: DefaultContent,
        ids: IdGenerator,
    ) : NamedItemHandler<MuscleGroupV1, MuscleGroupEntity>("muscle_group", defaults, ids) {
        override val order = 0
        override val countLabel = R.plurals.import_count_muscle_group

        override fun items(file: PortableFileV3) = file.muscleGroups

        override suspend fun live() = database.muscleGroupDao().findLive()

        override suspend fun find(id: String) = database.muscleGroupDao().findByIdIncludingDeleted(id)

        override fun nameOf(row: MuscleGroupEntity) = row.name

        override fun newRow(
            id: String,
            item: MuscleGroupV1,
            now: Instant,
        ) = newGroup(id, item.name.trim(), recoveryHours(item.recoverySeconds.toDouble()), now)

        override suspend fun insert(rows: List<MuscleGroupEntity>) = database.muscleGroupDao().insert(rows)

        override suspend fun markDeleted(
            row: MuscleGroupEntity,
            now: Instant,
        ) = database.muscleGroupDao().update(row.withMetadata(deleteRecord(row.metadata(), now)))
    }

class EquipmentUnitHandler
    @Inject
    constructor(
        private val database: DenzDatabase,
        defaults: DefaultContent,
        ids: IdGenerator,
    ) : NamedItemHandler<EquipmentV1, EquipmentEntity>("equipment", defaults, ids) {
        override val order = 1
        override val countLabel = R.plurals.import_count_equipment

        override fun items(file: PortableFileV3) = file.equipment

        override suspend fun live() = database.equipmentDao().findLive()

        override suspend fun find(id: String) = database.equipmentDao().findByIdIncludingDeleted(id)

        override fun nameOf(row: EquipmentEntity) = row.name

        override fun newRow(
            id: String,
            item: EquipmentV1,
            now: Instant,
        ) = newEquipment(
            id,
            item.name.trim(),
            NewEquipment(
                defaultConvention = WeightConvention.fromCode(item.defaultConvention),
                defaultIncrementKg = item.defaultIncrementKg,
                showInName = item.showInName,
            ),
            now,
        )

        override suspend fun insert(rows: List<EquipmentEntity>) = database.equipmentDao().insert(rows)

        override suspend fun markDeleted(
            row: EquipmentEntity,
            now: Instant,
        ) = database.equipmentDao().update(row.withMetadata(deleteRecord(row.metadata(), now)))
    }

class VariationUnitHandler
    @Inject
    constructor(
        private val database: DenzDatabase,
        defaults: DefaultContent,
        ids: IdGenerator,
    ) : NamedItemHandler<VariationV1, VariationEntity>("variation", defaults, ids) {
        override val order = 2
        override val countLabel = R.plurals.import_count_variation

        override fun items(file: PortableFileV3) = file.variations

        override suspend fun live() = database.variationDao().findLive()

        override suspend fun find(id: String) = database.variationDao().findByIdIncludingDeleted(id)

        override fun nameOf(row: VariationEntity) = row.name

        override fun newRow(
            id: String,
            item: VariationV1,
            now: Instant,
        ) = newVariation(id, item.name.trim(), now)

        override suspend fun insert(rows: List<VariationEntity>) = database.variationDao().insert(rows)

        override suspend fun markDeleted(
            row: VariationEntity,
            now: Instant,
        ) = database.variationDao().update(row.withMetadata(deleteRecord(row.metadata(), now)))
    }
