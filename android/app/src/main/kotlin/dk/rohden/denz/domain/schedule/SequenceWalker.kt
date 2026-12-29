package dk.rohden.denz.domain.schedule

import dk.rohden.denz.domain.program.PhaseLength

sealed interface ScheduleSlot {
    val phaseId: String
    val iteration: Int

    data class Day(
        override val phaseId: String,
        override val iteration: Int,
        val day: ScheduleDay,
        val dayNumber: Int,
        val dayCount: Int,
    ) : ScheduleSlot {
        val key = SlotKey(phaseId, iteration, day.id)
    }

    data class Gap(
        override val phaseId: String,
        override val iteration: Int,
        val index: Int,
    ) : ScheduleSlot {
        val key = GapKey(phaseId, iteration, index)
    }
}

/** Lazily expands ordered phases into their planned day and gap slots. */
object SequenceWalker {
    fun walk(
        skeleton: ScheduleSkeleton,
        decisions: List<Decision> = emptyList(),
    ): Sequence<ScheduleSlot> {
        val ordered = decisions.sortedWith(compareBy(Decision::createdAt, Decision::id))
        val skipped = ordered.filterIsInstance<Decision.SkipPhase>().mapTo(mutableSetOf()) { it.phaseId }
        val extraRepeats = ordered.filterIsInstance<Decision.RepeatPhase>().groupingBy { it.phaseId }.eachCount()

        return sequence {
            skeleton.phases.forEach { phase ->
                if (phase.id in skipped) return@forEach
                val repeats =
                    when (val length = phase.length) {
                        PhaseLength.Once -> 1
                        is PhaseLength.Repeat -> (length.count ?: 1).coerceIn(1, MAX_REPEATS)
                        PhaseLength.Forever -> null
                        is PhaseLength.Unknown -> 1
                    }
                val iterations = repeats?.plus(extraRepeats[phase.id].orZero()) ?: Int.MAX_VALUE
                var iteration = 0
                while (iteration < iterations) {
                    phase.days.forEachIndexed { index, day ->
                        yield(ScheduleSlot.Day(phase.id, iteration, day, index + 1, phase.days.size))
                    }
                    if (repeats != null && iteration == iterations - 1) {
                        repeat(phase.gapDays.coerceIn(0, MAX_GAP_DAYS)) { index ->
                            yield(ScheduleSlot.Gap(phase.id, iteration, index))
                        }
                    }
                    iteration++
                }
            }
        }
    }

    private fun Int?.orZero() = this ?: 0

    private const val MAX_REPEATS = 10_000
    private const val MAX_GAP_DAYS = 90
}
