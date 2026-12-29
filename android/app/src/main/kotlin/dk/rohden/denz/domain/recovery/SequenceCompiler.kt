package dk.rohden.denz.domain.recovery

import dk.rohden.denz.domain.program.Phase
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.Session

internal const val MINUTES_PER_DAY = 24 * 60
internal val VALID_SESSION_MINUTES = 0 until MINUTES_PER_DAY
internal val VALID_GAP_DAYS = 0..90
private val VALID_REPEAT_COUNT = 2..99

internal fun sanitizedRepeatCount(length: PhaseLength): Int? =
    (length as? PhaseLength.Repeat)?.let { repeat ->
        (repeat.count ?: VALID_REPEAT_COUNT.first).coerceIn(VALID_REPEAT_COUNT)
    }

data class SessionSlot(
    val phaseId: String,
    val dayIndex: Int,
    val timeMinutes: Int?,
    val order: Int,
    val sessionId: String,
    val muscles: MuscleSet,
)

data class CompiledPhase(
    val phaseId: String,
    val cycleDays: Int,
    val repetitions: Int?,
    val forever: Boolean,
    val gapDays: Int,
    val slots: List<SessionSlot>,
)

object SequenceCompiler {
    fun compile(
        program: Program,
        inputs: RecoveryInputs,
    ): List<CompiledPhase> =
        program.phases.map { phase ->
            compile(phase) { session ->
                sessionMuscles(session, inputs)
            }
        }

    internal fun compile(
        phase: Phase,
        musclesForSession: (Session) -> MuscleSet,
    ): CompiledPhase {
        val slots =
            phase.days.flatMapIndexed { dayIndex, day ->
                var previousSortKey = -1
                val ordered =
                    day.sessions
                        .mapIndexed { originalOrder, session ->
                            val time = session.timeOfDayMinutes?.takeIf { it in VALID_SESSION_MINUTES }
                            val sortKey = time ?: previousSortKey
                            previousSortKey = sortKey
                            OrderedSession(session, originalOrder, sortKey, time)
                        }.sortedWith(compareBy(OrderedSession::sortKey, OrderedSession::originalOrder))

                ordered.mapIndexedNotNull { order, item ->
                    val muscles = musclesForSession(item.session)
                    if (muscles.isEmpty) {
                        null
                    } else {
                        SessionSlot(
                            phaseId = phase.id,
                            dayIndex = dayIndex,
                            timeMinutes = item.timeMinutes,
                            order = order,
                            sessionId = item.session.id,
                            muscles = muscles,
                        )
                    }
                }
            }
        val repetitions =
            when (val length = phase.length) {
                PhaseLength.Once, is PhaseLength.Unknown -> {
                    1
                }

                is PhaseLength.Repeat -> {
                    sanitizedRepeatCount(length)!!
                }

                PhaseLength.Forever -> {
                    null
                }
            }
        return CompiledPhase(
            phaseId = phase.id,
            cycleDays = phase.days.size,
            repetitions = repetitions,
            forever = phase.length == PhaseLength.Forever,
            gapDays = phase.gapDays.coerceIn(VALID_GAP_DAYS),
            slots = slots,
        )
    }

    private fun sessionMuscles(
        session: Session,
        inputs: RecoveryInputs,
    ): MuscleSet =
        session.blocks.fold(MuscleSet.EMPTY) { result, block ->
            if (block.exercise == null) result else result.union(inputs.musclesForExercise(block.exerciseId))
        }

    private data class OrderedSession(
        val session: Session,
        val originalOrder: Int,
        val sortKey: Int,
        val timeMinutes: Int?,
    )
}

internal fun elapsedMinutes(
    earlier: SessionSlot,
    later: SessionSlot,
): Int {
    val days = (later.dayIndex - earlier.dayIndex).coerceAtLeast(0)
    val timedDifference =
        if (earlier.timeMinutes != null && later.timeMinutes != null) {
            later.timeMinutes - earlier.timeMinutes
        } else {
            0
        }
    return (days * MINUTES_PER_DAY + timedDifference).coerceAtLeast(0)
}
