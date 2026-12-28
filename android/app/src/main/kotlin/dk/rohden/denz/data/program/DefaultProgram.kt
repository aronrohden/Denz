package dk.rohden.denz.data.program

import dk.rohden.denz.data.sync.DefaultIds
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.portable.ImportedExercise
import dk.rohden.denz.domain.portable.ImportedPlan
import dk.rohden.denz.domain.portable.PortableFileV3
import dk.rohden.denz.domain.portable.ProgramV3
import dk.rohden.denz.domain.program.Phase
import java.time.Instant

/** A default program of the bundle as rows. */
internal class DefaultProgram(
    val program: ProgramEntity,
    val below: PlanEntities,
)

/**
 * The programs of the bundled [file], which has passed every check. A row's default key is the program's followed by
 * its path, such as `program.demo/p1/d3/s1/b2/x4`, its id follows from that key, and every field has change time 0.
 */
internal fun defaultPrograms(
    file: PortableFileV3,
    now: Instant,
): List<DefaultProgram> {
    val exercises = file.exercises.associateBy { it.ref }
    val planned =
        file.exerciseBlocks.associate { block ->
            val exercise = exercises.getValue(block.exercise)
            val option = block.option?.let(exercise.options::getOrNull)
            block.ref to
                ImportedExercise(
                    exerciseId = DefaultIds.of("exercise", checkNotNull(exercise.defaultKey)),
                    optionId = option?.defaultKey?.let { DefaultIds.of("exercise_equipment_option", it) },
                    metrics = (TrackingType.fromCode(exercise.trackingType) as TrackingType.Known).metrics,
                )
        }
    // The ids of the items follow from their places, which are known only once they are in their tree.
    val plan = ImportedPlan(file, planned) { "" }
    return file.programs.map { defaultProgram(it, plan, file.credit?.authorName?.trim(), now) }
}

private fun defaultProgram(
    item: ProgramV3,
    plan: ImportedPlan,
    credit: String?,
    now: Instant,
): DefaultProgram {
    val key = checkNotNull(item.defaultKey)
    val keys = mutableMapOf<String, String>()

    fun id(
        table: String,
        path: String,
    ) = DefaultIds.of(table, path).also { keys[it] = path }

    val programId = id("program", key)
    val phases = item.phases.mapIndexed { index, ref -> plan.phase(ref).keyed("$key/p${index + 1}", ::id) }
    val rows =
        phases.foldIndexed(PlanEntities()) { index, rows, phase ->
            rows + newPhaseRows(programId, phase, index, now, Instant.EPOCH)
        }
    return DefaultProgram(
        newProgram(programId, item.name.trim(), now, Instant.EPOCH).copy(creditName = credit, defaultKey = key),
        PlanEntities(
            phases = rows.phases.map { it.copy(defaultKey = keys.getValue(it.id)) },
            days = rows.days.map { it.copy(defaultKey = keys.getValue(it.id)) },
            sessions = rows.sessions.map { it.copy(defaultKey = keys.getValue(it.id)) },
            blocks = rows.blocks.map { it.copy(defaultKey = keys.getValue(it.id)) },
            sets = rows.sets.map { it.copy(defaultKey = keys.getValue(it.id)) },
        ),
    )
}

private fun Phase.keyed(
    key: String,
    id: (table: String, path: String) -> String,
): Phase =
    copy(
        id = id("program_phase", key),
        days =
            days.mapIndexed { d, day ->
                val dayKey = "$key/d${d + 1}"
                day.copy(
                    id = id("program_day", dayKey),
                    sessions =
                        day.sessions.mapIndexed { s, session ->
                            val sessionKey = "$dayKey/s${s + 1}"
                            session.copy(
                                id = id("program_session", sessionKey),
                                blocks =
                                    session.blocks.mapIndexed { b, block ->
                                        val blockKey = "$sessionKey/b${b + 1}"
                                        block.copy(
                                            id = id("program_block", blockKey),
                                            sets =
                                                block.sets.mapIndexed { x, set ->
                                                    set.copy(id = id("program_set", "$blockKey/x${x + 1}"))
                                                },
                                        )
                                    },
                            )
                        },
                )
            },
    )
