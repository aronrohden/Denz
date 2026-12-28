package dk.rohden.denz.domain.portable

import dk.rohden.denz.domain.exercise.COOLDOWN_SECONDS
import dk.rohden.denz.domain.exercise.COOLDOWN_STEP_SECONDS
import dk.rohden.denz.domain.exercise.MetricSet
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.isInvalidNameCodePoint
import dk.rohden.denz.domain.exercise.isValidPbDistanceM
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.Day
import dk.rohden.denz.domain.program.GAP_DAYS
import dk.rohden.denz.domain.program.MAX_BLOCKS_PER_SESSION
import dk.rohden.denz.domain.program.MAX_DAYS_PER_PHASE
import dk.rohden.denz.domain.program.MAX_PHASES
import dk.rohden.denz.domain.program.MAX_SESSIONS_PER_DAY
import dk.rohden.denz.domain.program.MAX_SETS_PER_BLOCK
import dk.rohden.denz.domain.program.PLAN_NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.program.PROGRAM_NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.program.Phase
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.PlanSet
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.REPEAT_COUNT
import dk.rohden.denz.domain.program.Session
import dk.rohden.denz.domain.program.TIME_OF_DAY_MINUTES
import kotlin.math.roundToInt
import dk.rohden.denz.domain.program.SetKind as PlanSetKind

/** The part of a plan that is shared. */
sealed interface SharedPlan {
    /** [credit] is the author the file names, if any. */
    data class WholeProgram(
        val program: Program,
        val credit: String?,
    ) : SharedPlan

    data class OnePhase(
        val phase: Phase,
    ) : SharedPlan

    data class OneSession(
        val session: Session,
    ) : SharedPlan

    data class OneBlock(
        val block: Block,
    ) : SharedPlan
}

/** The blocks of the shared part, in order. */
val SharedPlan.blocks: List<Block>
    get() =
        when (this) {
            is SharedPlan.WholeProgram -> program.phases.flatMap { it.blocks }
            is SharedPlan.OnePhase -> phase.blocks
            is SharedPlan.OneSession -> session.blocks
            is SharedPlan.OneBlock -> listOf(block)
        }

private val Phase.blocks: List<Block>
    get() = days.flatMap { day -> day.sessions.flatMap { it.blocks } }

/**
 * The file that shares [plan], with [exercises] by id. Values that break the rules are shortened, rounded or left out,
 * and so is a block whose exercise is not among [exercises]. Null when nothing shareable is left.
 */
fun planShareFile(
    plan: SharedPlan,
    exercises: Map<String, StoredExercise>,
): PortableFileV3? = PlanFile(exercises, plan.blocks).file(plan)

/** Collects the items of one file, referring to each from its one parent. */
private class PlanFile(
    stored: Map<String, StoredExercise>,
    planned: List<Block>,
) {
    private val usable =
        stored.mapValues { (_, exercise) ->
            exercise.copy(
                options =
                    exercise.options.filter { WeightConvention.fromCode(it.convention) is WeightConvention.Known },
            )
        }
    private val sets: Map<String, List<SetV1>> =
        planned
            .associate { block -> block.id to block.shareableSets() }
            .filterValues { sets -> sets.any { it.kind == SetKind.WORKING.code } }
    private val sections =
        exerciseSections(
            planned.filter { it.id in sets }.associate { it.exerciseId to usable.getValue(it.exerciseId) },
        )

    private val blocks = mutableListOf<ExerciseBlockV1>()
    private val sessions = mutableListOf<SessionV3>()
    private val routines = mutableListOf<RoutineV3>()

    fun file(plan: SharedPlan): PortableFileV3? {
        var credit: CreditV1? = null
        var programs = emptyList<ProgramV3>()
        val root =
            when (plan) {
                is SharedPlan.WholeProgram -> {
                    val program = plan.program
                    val phases = program.phases.take(MAX_PHASES)
                    val refs = phases.mapIndexed { index, phase -> routine(phase, index == phases.lastIndex) }
                    val name = cleanedName(program.name, PROGRAM_NAME_MAX_CODE_POINTS)
                    programs = listOf(ProgramV3("p1", name, refs))
                    credit =
                        plan.credit
                            ?.let { cleanedName(it, Limits.AUTHOR_NAME_CODE_POINTS) }
                            ?.takeIf { it.isNotEmpty() }
                            ?.let(::CreditV1)
                    RootV1(UnitType.PROGRAM.code, "p1")
                }

                is SharedPlan.OnePhase -> {
                    RootV1(UnitType.ROUTINE.code, routine(plan.phase, last = true))
                }

                is SharedPlan.OneSession -> {
                    RootV1(UnitType.SESSION.code, session(plan.session))
                }

                is SharedPlan.OneBlock -> {
                    RootV1(UnitType.EXERCISE_BLOCK.code, block(plan.block) ?: return null)
                }
            }
        return PortableFileV3(
            format = SHARE_FORMAT,
            schemaVersion = SCHEMA_VERSION,
            root = root,
            credit = credit,
            muscleGroups = sections.muscleGroups,
            equipment = sections.equipment,
            variations = sections.variations,
            exercises = sections.exercises,
            exerciseBlocks = blocks,
            programs = programs,
            routines = routines,
            sessions = sessions,
        )
    }

    private fun routine(
        phase: Phase,
        last: Boolean,
    ): String {
        val days = phase.days.take(MAX_DAYS_PER_PHASE).map(::day)
        val count = (phase.length as? PhaseLength.Repeat)?.count?.takeIf { it in REPEAT_COUNT }
        val length =
            when {
                count != null -> PhaseLength.Repeat.CODE
                phase.length == PhaseLength.Forever && last -> PhaseLength.Forever.code
                else -> PhaseLength.Once.code
            }
        val gap = if (length == PhaseLength.Forever.code) 0 else phase.gapDays.coerceIn(GAP_DAYS)
        val ref = "r${routines.size + 1}"
        routines +=
            RoutineV3(
                ref = ref,
                name = planName(phase.name),
                length = length,
                repeatCount = count,
                gapDays = gap,
                days = days.ifEmpty { listOf(RoutineDayV3(rest = true)) },
            )
        return ref
    }

    private fun day(day: Day): RoutineDayV3 {
        if (day.rest) return RoutineDayV3(rest = true)
        val refs = day.sessions.take(MAX_SESSIONS_PER_DAY).map(::session)
        // A training day holds a session, also when none of it has arrived.
        return RoutineDayV3(
            rest = false,
            sessions = refs.ifEmpty { listOf(session(Session("", null, null, emptyList()))) },
        )
    }

    private fun session(session: Session): String {
        val refs = session.blocks.mapNotNull(::block).take(MAX_BLOCKS_PER_SESSION)
        val ref = "s${sessions.size + 1}"
        sessions +=
            SessionV3(
                ref = ref,
                name = planName(session.name),
                timeOfDayMinutes = session.timeOfDayMinutes?.takeIf { it in TIME_OF_DAY_MINUTES },
                blocks = refs,
            )
        return ref
    }

    private fun block(block: Block): String? {
        val blockSets = sets[block.id] ?: return null
        val ref = "b${blocks.size + 1}"
        blocks +=
            ExerciseBlockV1(
                ref = ref,
                exercise = sections.refs.getValue(block.exerciseId),
                option = sections.optionPlaces[block.effectiveOptionId],
                notes = block.notes?.let(::shareableNotes),
                sets = blockSets,
            )
        return ref
    }

    // Empty when the exercise is not shareable.
    private fun Block.shareableSets(): List<SetV1> {
        val metrics =
            usable[exerciseId]?.let { TrackingType.fromCode(it.trackingType) as? TrackingType.Known }?.metrics
                ?: return emptyList()
        val known = sets.filter { it.kind is PlanSetKind.Known }
        val (working, warmups) = known.partition { it.kind == PlanSetKind.Known.WORKING }
        return (warmups.take(MAX_SETS_PER_BLOCK - 1) + working).take(MAX_SETS_PER_BLOCK).map { it.shared(metrics) }
    }
}

private fun PlanSet.shared(metrics: MetricSet) =
    SetV1(
        kind = kind.code,
        reps = reps?.takeIf { metrics.reps && it in Limits.SET_REPS },
        weightKg = weightKg?.takeIf { metrics.weight && it in 0.0..Limits.SET_MAX_WEIGHT_KG },
        durationSeconds =
            durationSeconds?.takeIf { metrics.time }?.roundToInt()?.takeIf { it in Limits.SET_DURATION_SECONDS },
        distanceM = distanceM?.takeIf { metrics.distance && isValidPbDistanceM(it) },
        cooldownSeconds =
            cooldownSeconds
                ?.takeIf { it >= COOLDOWN_SECONDS.first && it <= COOLDOWN_SECONDS.last }
                ?.let { (it / COOLDOWN_STEP_SECONDS).roundToInt() * COOLDOWN_STEP_SECONDS },
    )

private fun planName(name: String?): String? =
    name?.let { cleanedName(it, PLAN_NAME_MAX_CODE_POINTS) }?.takeIf { it.isNotEmpty() }

private fun shareableNotes(notes: String): String? =
    buildString {
        notes.codePoints().forEach {
            if (it == '\n'.code || it == '\r'.code || !isInvalidNameCodePoint(it)) appendCodePoint(it)
        }
    }.takeCodePoints(Limits.NOTES_CODE_POINTS)
        .takeIf { it.isNotBlank() }
