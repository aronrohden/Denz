package dk.rohden.denz.domain.program

/** A program with everything it plans, every list in the order it is shown. */
data class Program(
    val id: String,
    val name: String,
    val lifecycle: Lifecycle,
    val creditName: String?,
    val defaultKey: String?,
    val phases: List<Phase>,
)

data class Phase(
    val id: String,
    val name: String?,
    val length: PhaseLength,
    val gapDays: Int,
    val days: List<Day>,
)

data class Day(
    val id: String,
    val rest: Boolean,
    val sessions: List<Session>,
)

data class Session(
    val id: String,
    val name: String?,
    val timeOfDayMinutes: Int?,
    val blocks: List<Block>,
)

data class Block(
    val id: String,
    val exerciseId: String,
    /** Null while the exercise is missing. */
    val exercise: PlanExercise?,
    val optionId: String?,
    /** The planned option, or the exercise's first one when the planned one is gone. */
    val effectiveOptionId: String?,
    val notes: String?,
    val customised: Boolean,
    val sets: List<PlanSet>,
)

/** The targets are as stored, which may be outside the rules when they come from another app version. */
data class PlanSet(
    val id: String,
    val kind: SetKind,
    val reps: Int?,
    val weightKg: Double?,
    val durationSeconds: Double?,
    val distanceM: Double?,
    /** Null follows the exercise. */
    val cooldownSeconds: Double?,
    val effectiveCooldownSeconds: Double?,
)

/** What a plan needs to know of an exercise. [optionIds] are its live options in order. */
data class PlanExercise(
    val id: String,
    val cooldownSeconds: Double,
    val optionIds: List<String>,
)

sealed interface Lifecycle {
    val code: String

    enum class Known(
        override val code: String,
    ) : Lifecycle {
        DRAFT("draft"),
        ACTIVE("active"),
        COMPLETED("completed"),
    }

    data class Unknown(
        override val code: String,
    ) : Lifecycle

    companion object {
        fun fromCode(code: String): Lifecycle = Known.entries.firstOrNull { it.code == code } ?: Unknown(code)
    }
}

sealed interface SetKind {
    val code: String

    enum class Known(
        override val code: String,
    ) : SetKind {
        WARMUP("warmup"),
        WORKING("working"),
    }

    data class Unknown(
        override val code: String,
    ) : SetKind

    companion object {
        fun fromCode(code: String): SetKind = Known.entries.firstOrNull { it.code == code } ?: Unknown(code)
    }
}

sealed interface PhaseLength {
    val code: String

    data object Once : PhaseLength {
        override val code = "once"
    }

    data class Repeat(
        val count: Int?,
    ) : PhaseLength {
        override val code = CODE

        companion object {
            const val CODE = "repeat"
        }
    }

    data object Forever : PhaseLength {
        override val code = "forever"
    }

    data class Unknown(
        override val code: String,
    ) : PhaseLength

    companion object {
        fun fromStored(
            code: String,
            repeatCount: Int?,
        ): PhaseLength =
            when (code) {
                Once.code -> Once
                Repeat.CODE -> Repeat(repeatCount)
                Forever.code -> Forever
                else -> Unknown(code)
            }
    }
}

/** The phase the user is in, which is the first one until programs are scheduled. */
fun currentPhase(program: Program): Phase? = program.phases.firstOrNull()

/** The id of the phase and of everything in it. */
fun Phase.ids(): Set<String> = days.flatMapTo(mutableSetOf(id)) { it.ids() }

fun Day.ids(): Set<String> = sessions.flatMapTo(mutableSetOf(id)) { it.ids() }

fun Session.ids(): Set<String> =
    buildSet {
        add(id)
        blocks.forEach { block ->
            add(block.id)
            block.sets.forEach { add(it.id) }
        }
    }

fun Program.phaseOfDay(dayId: String): Phase? = phases.firstOrNull { phase -> phase.days.any { it.id == dayId } }

fun Program.day(dayId: String): Day? = phaseOfDay(dayId)?.days?.first { it.id == dayId }

fun Program.dayOfSession(sessionId: String): Day? =
    phases.firstNotNullOfOrNull { phase -> phase.days.firstOrNull { day -> day.sessions.any { it.id == sessionId } } }

fun Program.session(sessionId: String): Session? = dayOfSession(sessionId)?.sessions?.first { it.id == sessionId }
