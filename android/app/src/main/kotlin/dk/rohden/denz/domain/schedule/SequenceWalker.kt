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
        val aheadSlots =
            ordered
                .filterIsInstance<Decision.StartAhead>()
                .groupBy(Decision.StartAhead::targetSlot)
                .values
                .mapNotNull { moves ->
                    val decision =
                        moves.maxWithOrNull(compareBy(Decision.StartAhead::createdAt, Decision.StartAhead::id))
                            ?: return@mapNotNull null
                    val target = skeleton.daySlot(decision.targetSlot, skipped, extraRepeats) ?: return@mapNotNull null
                    val before = skeleton.daySlot(decision.beforeSlot, skipped, extraRepeats) ?: return@mapNotNull null
                    if (target.key == before.key) return@mapNotNull null
                    StartAheadSlot(target, before.key, decision)
                }
        val movedSlots = aheadSlots.mapTo(mutableSetOf()) { it.target.key }
        val slotsBefore =
            aheadSlots
                .groupBy(StartAheadSlot::before)
                .mapValues { (_, moves) ->
                    moves
                        .sortedWith(compareBy({ it.decision.createdAt }, { it.decision.id }))
                        .map(StartAheadSlot::target)
                }

        return sequence {
            for (slot in skeleton.baseWalk(skipped, extraRepeats)) {
                if (slot is ScheduleSlot.Day) {
                    slotsBefore[slot.key].orEmpty().forEach { yield(it) }
                    if (slot.key !in movedSlots) yield(slot)
                } else {
                    yield(slot)
                }
            }
        }
    }

    private fun ScheduleSkeleton.baseWalk(
        skipped: Set<String>,
        extraRepeats: Map<String, Int>,
    ): Sequence<ScheduleSlot> =
        sequence {
            phases.forEach { phase ->
                if (phase.id in skipped) return@forEach
                val repeats = phase.repeatCount()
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

    private fun ScheduleSkeleton.daySlot(
        key: SlotKey,
        skipped: Set<String>,
        extraRepeats: Map<String, Int>,
    ): ScheduleSlot.Day? =
        phases
            .firstOrNull { it.id == key.phaseId }
            ?.takeIf { it.id !in skipped }
            ?.let { phase ->
                val dayIndex = phase.days.indexOfFirst { it.id == key.dayId }
                val iterations = phase.repeatCount()?.plus(extraRepeats[phase.id].orZero()) ?: Int.MAX_VALUE
                if (dayIndex < 0 || key.iteration < 0 || key.iteration >= iterations) {
                    null
                } else {
                    ScheduleSlot.Day(phase.id, key.iteration, phase.days[dayIndex], dayIndex + 1, phase.days.size)
                }
            }

    private fun SchedulePhase.repeatCount(): Int? =
        when (val length = length) {
            PhaseLength.Once -> 1
            is PhaseLength.Repeat -> (length.count ?: 1).coerceIn(1, MAX_REPEATS)
            PhaseLength.Forever -> null
            is PhaseLength.Unknown -> 1
        }

    private data class StartAheadSlot(
        val target: ScheduleSlot.Day,
        val before: SlotKey,
        val decision: Decision.StartAhead,
    )

    private fun Int?.orZero() = this ?: 0

    private const val MAX_REPEATS = 10_000
    private const val MAX_GAP_DAYS = 90
}
