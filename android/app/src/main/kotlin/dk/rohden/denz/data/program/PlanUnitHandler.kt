package dk.rohden.denz.data.program

import android.content.Context
import androidx.annotation.StringRes
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.R
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.EquipmentEntity
import dk.rohden.denz.data.masterdata.ExerciseEquipmentOptionEntity
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.exercise.MetricSet
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.ignoringCase
import dk.rohden.denz.domain.portable.ExerciseBlockV1
import dk.rohden.denz.domain.portable.ImportedExercise
import dk.rohden.denz.domain.portable.ImportedPlan
import dk.rohden.denz.domain.portable.PortableFileV3
import dk.rohden.denz.domain.portable.UnitType
import dk.rohden.denz.domain.program.Day
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.Phase
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.Session
import dk.rohden.denz.portable.data.ImportTarget
import dk.rohden.denz.portable.data.ItemCount
import dk.rohden.denz.portable.data.PlannedRoot
import dk.rohden.denz.portable.data.PlannedRow
import dk.rohden.denz.portable.data.SectionPlan
import dk.rohden.denz.portable.data.UnitHandler
import java.time.Instant

/**
 * One of the plan sections of a file: exercise blocks, sessions, routines or programs. Only the section that holds the
 * root adds anything, which is the whole plan below the root: under the chosen target, or in a new draft program.
 */
class PlanUnitHandler(
    private val type: UnitType,
    @ApplicationContext private val context: Context,
    private val database: DenzDatabase,
    private val imports: PlanImports,
    private val ids: IdGenerator,
) : UnitHandler {
    override val order = FIRST_ORDER + type.ordinal
    override val countLabel: Int

    @StringRes
    private val typeLabel: Int

    init {
        when (type) {
            UnitType.EXERCISE_BLOCK -> {
                countLabel = R.plurals.import_count_exercise_block
                typeLabel = R.string.import_type_exercise_block
            }

            UnitType.SESSION -> {
                countLabel = R.plurals.import_count_session
                typeLabel = R.string.import_type_session
            }

            UnitType.ROUTINE -> {
                countLabel = R.plurals.import_count_phase
                typeLabel = R.string.import_type_routine
            }

            else -> {
                countLabel = R.plurals.import_count_program
                typeLabel = R.string.import_type_program
            }
        }
    }

    override suspend fun needs(file: PortableFileV3): Map<String, List<String>> =
        when (type) {
            UnitType.EXERCISE_BLOCK -> file.exerciseBlocks.associate { it.ref to listOf(it.exercise) }
            UnitType.SESSION -> file.sessions.associate { it.ref to it.blocks }
            UnitType.ROUTINE -> file.routines.associate { it.ref to it.days.flatMap { day -> day.sessions } }
            else -> file.programs.associate { it.ref to it.phases }
        }

    override suspend fun plan(
        file: PortableFileV3,
        planned: Map<String, PlannedRow>,
        needed: Set<String>,
        target: ImportTarget?,
    ): SectionPlan {
        val root = file.root?.takeIf { it.type == type.code }
        if (root == null) return SectionPlan(emptyMap(), emptySet(), emptyList(), insert = {})
        val itemName = itemName(file, root.ref)
        val id = ids.newId()
        val place = target?.let { imports.place(it) }
        val programId = if (target == null) id else place?.id.orEmpty()
        val name =
            itemName
                ?: if (target == null) {
                    context.getString(R.string.import_program_name)
                } else {
                    exerciseName(file, planned, root.ref) ?: context.getString(typeLabel)
                }
        // A phase that is followed cannot repeat forever any more, which an undo gives back.
        val followed =
            place
                ?.phases
                ?.lastOrNull()
                ?.takeIf { type == UnitType.ROUTINE && it.length == PhaseLength.Forever }
        return SectionPlan(
            rows = mapOf(root.ref to PlannedRow(id, name)),
            reused = emptySet(),
            created = listOfNotNull(id, followed?.let { PlanImports.FOREVER + it.id }),
            insert = {
                val items = ImportedPlan(file, exercises(file, planned), ids::newId)
                if (target == null) {
                    imports.addProgram(program(file, items, id, name, root.ref))
                } else {
                    add(items, root.ref, id, target)
                }
            },
            root = PlannedRoot(programId, name, typeLabel, icon = null),
            lines = counts(file),
            stillFits = { target == null || imports.place(target) != null },
        )
    }

    // A block has no name of its own.
    private fun itemName(
        file: PortableFileV3,
        ref: String,
    ): String? =
        when (type) {
            UnitType.SESSION -> file.sessions.single { it.ref == ref }.name
            UnitType.ROUTINE -> file.routines.single { it.ref == ref }.name
            UnitType.PROGRAM -> file.programs.single { it.ref == ref }.name
            else -> null
        }?.trim()?.ifEmpty { null }

    private suspend fun add(
        items: ImportedPlan,
        ref: String,
        id: String,
        target: ImportTarget,
    ) {
        when (type) {
            UnitType.ROUTINE -> imports.addPhase(target.id, items.phase(ref).copy(id = id))
            UnitType.SESSION -> imports.addSession(target.id, items.session(ref).copy(id = id))
            else -> imports.addBlock(target.id, items.block(ref).copy(id = id))
        }
    }

    // What a single phase, session or block needs around it to be a program.
    private fun program(
        file: PortableFileV3,
        items: ImportedPlan,
        id: String,
        name: String,
        ref: String,
    ): Program {
        fun day(session: Session) = Day(ids.newId(), rest = false, sessions = listOf(session))

        fun phase(session: Session) =
            Phase(ids.newId(), name = null, length = PhaseLength.Once, gapDays = 0, days = listOf(day(session)))

        val phases =
            when (type) {
                UnitType.PROGRAM -> {
                    file.programs
                        .single { it.ref == ref }
                        .phases
                        .map(items::phase)
                }

                UnitType.ROUTINE -> {
                    listOf(items.phase(ref))
                }

                UnitType.SESSION -> {
                    listOf(phase(items.session(ref)))
                }

                else -> {
                    listOf(phase(Session(ids.newId(), null, null, listOf(items.block(ref)))))
                }
            }
        val credit =
            file.credit
                ?.authorName
                ?.trim()
                ?.takeIf { type == UnitType.PROGRAM }
        return Program(id, name, Lifecycle.Known.DRAFT, credit, null, phases)
    }

    private fun counts(file: PortableFileV3): List<ItemCount> =
        listOf(
            ItemCount(R.plurals.import_count_phase, file.routines.size),
            ItemCount(R.plurals.import_count_day, file.routines.sumOf { it.days.size }),
            ItemCount(R.plurals.import_count_session, file.sessions.size),
            ItemCount(R.plurals.import_count_exercise_block, file.exerciseBlocks.size),
        ).filter { it.count > 0 }

    private fun exerciseName(
        file: PortableFileV3,
        planned: Map<String, PlannedRow>,
        ref: String,
    ): String? = file.exerciseBlocks.firstOrNull { it.ref == ref }?.let { planned[it.exercise]?.name }

    // Once the exercises of the file are stored.
    private suspend fun exercises(
        file: PortableFileV3,
        planned: Map<String, PlannedRow>,
    ): Map<String, ImportedExercise> {
        if (file.exerciseBlocks.isEmpty()) return emptyMap()
        // Read once, and each exercise and option is resolved once, however many blocks plan them.
        val equipment = database.equipmentDao().findLive().associateBy { it.id }
        val options = database.exerciseOptionDao().findLive().groupBy { it.exerciseId }
        val metrics = mutableMapOf<String, MetricSet>()
        val optionIds = mutableMapOf<Pair<String, Int?>, String?>()
        return file.exerciseBlocks.associate { block ->
            val exerciseId = planned.getValue(block.exercise).id
            val tracked =
                metrics.getOrPut(exerciseId) {
                    val stored = database.exerciseDao().findByIdIncludingDeleted(exerciseId)
                    val trackingType = stored?.let { TrackingType.fromCode(it.trackingType) } as? TrackingType.Known
                    trackingType?.metrics ?: MetricSet()
                }
            val place = block.exercise to block.option
            if (place !in optionIds) {
                optionIds[place] = optionId(file, planned, block, options[exerciseId].orEmpty(), equipment)
            }
            block.ref to ImportedExercise(exerciseId, optionIds[place], tracked)
        }
    }

    // The user's option with the equipment and convention of the planned one, or null for the first one.
    private fun optionId(
        file: PortableFileV3,
        planned: Map<String, PlannedRow>,
        block: ExerciseBlockV1,
        options: List<ExerciseEquipmentOptionEntity>,
        equipment: Map<String, EquipmentEntity>,
    ): String? {
        val option =
            block.option?.let { place ->
                file.exercises
                    .single { it.ref == block.exercise }
                    .options
                    .getOrNull(place)
            } ?: return null
        val wanted = file.equipment.single { it.ref == option.equipment }
        return options
            .firstOrNull { row ->
                val used = equipment[row.equipmentId]
                !row.archived &&
                    row.convention == option.convention &&
                    used != null &&
                    (
                        used.id == planned[option.equipment]?.id ||
                            (wanted.defaultKey != null && used.defaultKey == wanted.defaultKey) ||
                            used.name.trim().ignoringCase() == wanted.name.trim().ignoringCase()
                    )
            }?.id
    }

    override suspend fun isLive(id: String): Boolean = imports.isLive(id)

    override suspend fun delete(
        ids: List<String>,
        now: Instant,
    ) = imports.remove(ids)

    private companion object {
        // After the exercises, which blocks refer to, in the order of the unit types.
        const val FIRST_ORDER = 4
    }
}
