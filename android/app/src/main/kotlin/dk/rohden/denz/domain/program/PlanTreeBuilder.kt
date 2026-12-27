package dk.rohden.denz.domain.program

data class ProgramRow(
    val id: String,
    val name: String,
    val lifecycle: String,
    val creditName: String?,
    val defaultKey: String?,
)

data class PhaseRow(
    val id: String,
    val position: Int,
    val name: String?,
    val lengthKind: String,
    val repeatCount: Int?,
    val gapDays: Int,
)

data class DayRow(
    val id: String,
    val phaseId: String,
    val position: Int,
    val rest: Boolean,
)

data class SessionRow(
    val id: String,
    val dayId: String,
    val position: Int,
    val name: String?,
    val timeOfDayMinutes: Int?,
)

data class BlockRow(
    val id: String,
    val sessionId: String,
    val position: Int,
    val exerciseId: String,
    val optionId: String?,
    val notes: String?,
    val customised: Boolean,
)

data class SetRow(
    val id: String,
    val blockId: String,
    val position: Int,
    val kind: String,
    val reps: Int?,
    val weightKg: Double?,
    val durationSeconds: Double?,
    val distanceM: Double?,
    val cooldownSeconds: Double?,
)

/** The stored rows of one program that are not deleted, in no particular order. */
data class PlanRows(
    val program: ProgramRow?,
    val phases: List<PhaseRow> = emptyList(),
    val days: List<DayRow> = emptyList(),
    val sessions: List<SessionRow> = emptyList(),
    val blocks: List<BlockRow> = emptyList(),
    val sets: List<SetRow> = emptyList(),
    val exercises: List<PlanExercise> = emptyList(),
)

/**
 * Siblings are ordered by position and then id, so that every device shows the same order, with warm-ups before the
 * other sets. A row whose parent is not there is left out.
 */
object PlanTreeBuilder {
    fun build(rows: PlanRows): Program? {
        val program = rows.program ?: return null
        val exercises = rows.exercises.associateBy { it.id }
        val sets =
            rows.sets
                .sortedWith(
                    compareBy<SetRow> { it.kind != SetKind.Known.WARMUP.code }
                        .thenBy { it.position }
                        .thenBy { it.id },
                ).groupBy { it.blockId }
        val blocks =
            rows.blocks.sortedWith(compareBy(BlockRow::position, BlockRow::id)).groupBy(BlockRow::sessionId) {
                block(it, exercises[it.exerciseId], sets[it.id].orEmpty())
            }
        val sessions =
            rows.sessions.sortedWith(compareBy(SessionRow::position, SessionRow::id)).groupBy(SessionRow::dayId) {
                Session(it.id, it.name, it.timeOfDayMinutes, blocks[it.id].orEmpty())
            }
        val days =
            rows.days.sortedWith(compareBy(DayRow::position, DayRow::id)).groupBy(DayRow::phaseId) {
                Day(it.id, it.rest, sessions[it.id].orEmpty())
            }
        val phases =
            rows.phases.sortedWith(compareBy(PhaseRow::position, PhaseRow::id)).map {
                Phase(
                    id = it.id,
                    name = it.name,
                    length = PhaseLength.fromStored(it.lengthKind, it.repeatCount),
                    gapDays = it.gapDays,
                    days = days[it.id].orEmpty(),
                )
            }
        return Program(
            id = program.id,
            name = program.name,
            lifecycle = Lifecycle.fromCode(program.lifecycle),
            creditName = program.creditName,
            defaultKey = program.defaultKey,
            phases = phases,
        )
    }

    private fun block(
        row: BlockRow,
        exercise: PlanExercise?,
        sets: List<SetRow>,
    ) = Block(
        id = row.id,
        exerciseId = row.exerciseId,
        exercise = exercise,
        optionId = row.optionId,
        effectiveOptionId =
            row.optionId?.takeIf { exercise != null && it in exercise.optionIds }
                ?: exercise?.optionIds?.firstOrNull(),
        notes = row.notes,
        customised = row.customised,
        sets =
            sets.map {
                PlanSet(
                    id = it.id,
                    kind = SetKind.fromCode(it.kind),
                    reps = it.reps,
                    weightKg = it.weightKg,
                    durationSeconds = it.durationSeconds,
                    distanceM = it.distanceM,
                    cooldownSeconds = it.cooldownSeconds,
                    effectiveCooldownSeconds = it.cooldownSeconds ?: exercise?.cooldownSeconds,
                )
            },
    )
}
