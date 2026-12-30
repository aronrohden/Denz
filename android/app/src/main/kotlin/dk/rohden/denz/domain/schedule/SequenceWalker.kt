package dk.rohden.denz.domain.schedule

import dk.rohden.denz.domain.program.PhaseLength
import java.time.LocalDate

sealed interface ScheduleSlot {
    val phaseId: String
    val iteration: Int

    data class Resume(
        override val phaseId: String,
        override val iteration: Int,
        val decidedDay: LocalDate,
    ) : ScheduleSlot

    data class Day(
        override val phaseId: String,
        override val iteration: Int,
        val day: ScheduleDay,
        val dayNumber: Int,
        val dayCount: Int,
        /** Started ahead of with "Skip them": once skipped, the slot takes no calendar day. */
        val passedOver: Boolean = false,
    ) : ScheduleSlot {
        val key = SlotKey(phaseId, iteration, day.id)
    }

    data class Gap(
        override val phaseId: String,
        override val iteration: Int,
        val index: Int,
        val passedOver: Boolean = false,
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
        val operations = skeleton.phaseOperations(ordered)
        val aheadSlots =
            ordered
                .filterIsInstance<Decision.StartAhead>()
                .groupBy(Decision.StartAhead::targetSlot)
                .values
                .mapNotNull { moves ->
                    val decision =
                        moves.maxWithOrNull(compareBy(Decision.StartAhead::createdAt, Decision.StartAhead::id))
                            ?: return@mapNotNull null
                    val target = skeleton.daySlot(decision.targetSlot, operations) ?: return@mapNotNull null
                    val before = skeleton.daySlot(decision.beforeSlot, operations) ?: return@mapNotNull null
                    if (target.key == before.key) return@mapNotNull null
                    StartAheadSlot(target, before.key, decision, skeleton.restDaysAfter(target.key, operations))
                }
        return reordered(skeleton.baseWalk(operations), aheadSlots, ordered)
    }

    /**
     * Places each started-ahead day, with the rest days that follow it, before the slot it was started ahead of. The
     * slots it passed keep their order. "Skip them" writes its skips together with the start, at the same instant.
     */
    private fun reordered(
        slots: Sequence<ScheduleSlot>,
        aheadSlots: List<StartAheadSlot>,
        decisions: List<Decision>,
    ): Sequence<ScheduleSlot> {
        val skippedAt = decisions.filterIsInstance<Decision.SkipSession>().mapTo(mutableSetOf()) { it.createdAt }
        val movedKeys = aheadSlots.flatMapTo(mutableSetOf()) { move -> move.block.map(ScheduleSlot.Day::key) }
        val targetKeys = aheadSlots.mapTo(mutableSetOf()) { it.target.key }
        val movesBefore =
            aheadSlots
                .groupBy(StartAheadSlot::before)
                .mapValues { (_, moves) -> moves.sortedWith(compareBy({ it.decision.createdAt }, { it.decision.id })) }
        val skipping = aheadSlots.filter { it.decision.createdAt in skippedAt }

        return sequence {
            val passed = mutableSetOf<SlotKey>()
            val open = mutableSetOf<SlotKey>()
            for (slot in slots) {
                if (slot is ScheduleSlot.Day) {
                    movesBefore[slot.key].orEmpty().forEach { yieldAll(it.block) }
                    skipping.forEach { move ->
                        if (move.before == slot.key && move.target.key !in passed) open += move.target.key
                    }
                    // Only the targets are looked up, so a schedule without end does not collect every slot.
                    if (slot.key in targetKeys) passed += slot.key
                    open -= slot.key
                    if (slot.key !in movedKeys) yield(slot.copy(passedOver = open.isNotEmpty()))
                } else if (slot is ScheduleSlot.Gap) {
                    yield(slot.copy(passedOver = open.isNotEmpty()))
                } else {
                    yield(slot)
                }
            }
        }
    }

    private fun ScheduleSkeleton.restDaysAfter(
        key: SlotKey,
        operations: PhaseOperations,
    ): List<ScheduleSlot.Day> {
        val days = phases.first { it.id == key.phaseId }.days
        return days
            .drop(days.indexOfFirst { it.id == key.dayId } + 1)
            .takeWhile { it.sessions.isEmpty() }
            .mapNotNull { daySlot(SlotKey(key.phaseId, key.iteration, it.id), operations) }
    }

    private fun ScheduleSkeleton.baseWalk(operations: PhaseOperations): Sequence<ScheduleSlot> =
        sequence {
            phases.forEach { phase -> yieldAll(phase.walkSlots(operations)) }
        }

    private fun SchedulePhase.walkSlots(operations: PhaseOperations): Sequence<ScheduleSlot> =
        sequence {
            val skip = operations.skipped[id]
            if (skip != null) {
                yield(ScheduleSlot.Resume(id, 0, skip.decidedDay))
                return@sequence
            }
            val end = operations.ended[id]
            val iterations = iterationCount(operations.extraRepeats[id].orZero()) ?: Int.MAX_VALUE
            // Devices can each delete another day. Iterating such a phase would yield nothing, without end if forever.
            if (days.isEmpty()) {
                yieldAll(dayLessSlots(end, iterations))
                return@sequence
            }
            for (iteration in 0 until iterations) {
                if (end != null && iteration >= end.firstDroppedSlot.iteration) {
                    if (iteration == end.firstDroppedSlot.iteration) {
                        val cutoff = days.indexOfFirst { it.id == end.firstDroppedSlot.dayId }
                        days.take(cutoff).forEachIndexed { index, day ->
                            yield(ScheduleSlot.Day(id, iteration, day, index + 1, days.size))
                        }
                    }
                    yield(ScheduleSlot.Resume(id, iteration, end.decidedDay))
                    gapSlots(end.firstDroppedSlot.iteration).forEach { yield(it) }
                    break
                }
                days.forEachIndexed { index, day ->
                    yield(ScheduleSlot.Day(id, iteration, day, index + 1, days.size))
                }
                if (length != PhaseLength.Forever && iteration == iterations - 1) {
                    gapSlots(iteration).forEach { yield(it) }
                }
            }
        }

    /** All that is left of a phase without days: where an ended one resumes, and the gap after it. */
    private fun SchedulePhase.dayLessSlots(
        end: Decision.EndPhase?,
        iterations: Int,
    ): Sequence<ScheduleSlot> =
        sequence {
            val dropped = end?.firstDroppedSlot?.iteration?.takeIf { it < iterations }
            if (dropped != null) {
                yield(ScheduleSlot.Resume(id, dropped, end.decidedDay))
                yieldAll(gapSlots(dropped))
            } else if (length != PhaseLength.Forever) {
                yieldAll(gapSlots(iterations - 1))
            }
        }

    private fun SchedulePhase.gapSlots(iteration: Int): Sequence<ScheduleSlot.Gap> =
        (0 until gapDays.coerceIn(0, MAX_GAP_DAYS)).asSequence().map { index ->
            ScheduleSlot.Gap(id, iteration, index)
        }

    private fun ScheduleSkeleton.daySlot(
        key: SlotKey,
        operations: PhaseOperations,
    ): ScheduleSlot.Day? =
        phases
            .firstOrNull { it.id == key.phaseId }
            ?.takeIf { it.id !in operations.skipped }
            ?.let { phase ->
                val dayIndex = phase.days.indexOfFirst { it.id == key.dayId }
                val iterations = phase.iterationCount(operations.extraRepeats[phase.id].orZero()) ?: Int.MAX_VALUE
                val end = operations.ended[phase.id]
                if (!phase.accepts(key, dayIndex, iterations, end)) {
                    null
                } else {
                    ScheduleSlot.Day(phase.id, key.iteration, phase.days[dayIndex], dayIndex + 1, phase.days.size)
                }
            }

    private fun SchedulePhase.accepts(
        key: SlotKey,
        dayIndex: Int,
        iterations: Int,
        end: Decision.EndPhase?,
    ): Boolean =
        when {
            dayIndex < 0 -> false
            key.iteration < 0 -> false
            key.iteration >= iterations -> false
            end == null -> true
            key.iteration < end.firstDroppedSlot.iteration -> true
            key.iteration > end.firstDroppedSlot.iteration -> false
            else -> dayIndex < days.indexOfFirst { it.id == end.firstDroppedSlot.dayId }
        }

    internal fun ScheduleSkeleton.phaseOperations(decisions: List<Decision>): PhaseOperations {
        val latestSkips =
            decisions
                .filterIsInstance<Decision.SkipPhase>()
                .filter { decision -> phases.any { it.id == decision.phaseId } }
                .groupBy(Decision.SkipPhase::phaseId)
                .mapNotNull { (phaseId, values) -> values.maxWithOrNull(decisionOrder)?.let { phaseId to it } }
                .toMap()
        val repeats =
            decisions
                .filterIsInstance<Decision.RepeatPhase>()
                .filter { decision -> phases.any { it.id == decision.phaseId } }
                .groupingBy(Decision.RepeatPhase::phaseId)
                .eachCount()
                .mapValues { (_, count) -> count.coerceAtMost(MAX_REPEATS) }
        val latestEnds =
            decisions
                .filterIsInstance<Decision.EndPhase>()
                .filter { it.firstDroppedSlot.phaseId !in latestSkips }
                .filter { decision ->
                    val phase = phases.firstOrNull { it.id == decision.firstDroppedSlot.phaseId } ?: return@filter false
                    val dayExists = phase.days.any { it.id == decision.firstDroppedSlot.dayId }
                    val iterations = phase.iterationCount(repeats[phase.id].orZero())
                    dayExists && decision.firstDroppedSlot.iteration >= 0 &&
                        (iterations == null || decision.firstDroppedSlot.iteration < iterations)
                }.groupBy { it.firstDroppedSlot.phaseId }
                .mapNotNull { (phaseId, values) ->
                    val end = values.maxWithOrNull(decisionOrder) ?: return@mapNotNull null
                    phaseId to end
                }.toMap()
        return PhaseOperations(latestSkips, repeats, latestEnds)
    }

    internal data class PhaseOperations(
        val skipped: Map<String, Decision.SkipPhase>,
        val extraRepeats: Map<String, Int>,
        val ended: Map<String, Decision.EndPhase>,
    )

    private data class StartAheadSlot(
        val target: ScheduleSlot.Day,
        val before: SlotKey,
        val decision: Decision.StartAhead,
        val restAfter: List<ScheduleSlot.Day>,
    ) {
        val block = listOf(target) + restAfter
    }

    private fun Int?.orZero() = this ?: 0

    private const val MAX_GAP_DAYS = 90
}

internal fun SchedulePhase.iterationCount(extraRepeats: Int): Int? =
    when (val length = length) {
        PhaseLength.Once -> 1
        is PhaseLength.Repeat -> (length.count ?: 1).coerceIn(1, MAX_REPEATS)
        PhaseLength.Forever -> null
        is PhaseLength.Unknown -> 1
    }?.let { (it + extraRepeats).coerceAtMost(MAX_REPEATS) }

private const val MAX_REPEATS = 10_000

internal const val MAX_SCHEDULE_ITERATION_INDEX = 9_999
